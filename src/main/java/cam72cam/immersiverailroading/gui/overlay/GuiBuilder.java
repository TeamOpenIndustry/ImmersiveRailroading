package cam72cam.immersiverailroading.gui.overlay;

import cam72cam.immersiverailroading.ConfigGraphics;
import cam72cam.immersiverailroading.ImmersiveRailroading;
import cam72cam.immersiverailroading.entity.EntityCoupleableRollingStock;
import cam72cam.immersiverailroading.entity.EntityRollingStock;
import cam72cam.immersiverailroading.entity.EntityScriptableRollingStock;
import cam72cam.immersiverailroading.entity.LocomotiveDiesel;
import cam72cam.immersiverailroading.library.GuiText;
import cam72cam.immersiverailroading.registry.EntityRollingStockDefinition;
import cam72cam.immersiverailroading.util.DataBlock;
import cam72cam.immersiverailroading.util.MathUtil;
import cam72cam.immersiverailroading.util.MergedBlocks;
import cam72cam.mod.MinecraftClient;
import cam72cam.mod.config.ConfigFile;
import cam72cam.mod.entity.Entity;
import cam72cam.mod.event.ClientEvents;
import cam72cam.mod.gui.helpers.GUIHelpers;
import cam72cam.mod.math.Vec3d;
import cam72cam.mod.net.Packet;
import cam72cam.mod.render.opengl.BlendMode;
import cam72cam.mod.render.opengl.DirectDraw;
import cam72cam.mod.render.opengl.RenderState;
import cam72cam.mod.render.opengl.Texture;
import cam72cam.mod.resource.Identifier;
import cam72cam.mod.serialization.TagField;
import util.Matrix4;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.*;
import java.util.List;

public class GuiBuilder {
    private final float x;
    private final float y;
    private final Horizontal screen_x;
    private final Vertical screen_y;

    protected final Identifier image;
    protected final int width;
    protected final int height;

    protected final String text;
    protected final float textHeight;
    
    private final String luaTextID;
    private final float luaTextHeight;

    protected final Readouts readout;
    private final String control;
    private final String setting;
    private final String texture_variant;
    protected final Float setting_default;
    private final boolean global;
    protected final boolean invert;
    protected final boolean translucent;
    protected final boolean toggle;
    protected final ClampMode clamp;
    protected final float tlx;
    protected final float tly;
    protected final float rotx;
    protected final float roty;
    protected final float rotdeg;
    protected final float rotoff;
    protected final Float scalex;
    protected final Float scaley;

    protected final Map<Float, Integer> colors = new HashMap<>();
    private final EntityRollingStockDefinition.ControlSoundsDefinition sound;

    private final List<GuiBuilder> elements;

    private float temporary_value = 0.5f;

    private enum Horizontal {
        LEFT,
        RIGHT,
        MIDDLE,
        ;

        public static Horizontal from(String pos_x) {
            if (pos_x == null) {
                return LEFT;
            }
            pos_x = pos_x.toUpperCase(Locale.ROOT);
            if (pos_x.equals("CENTER")) {
                return MIDDLE;
            }
            return valueOf(pos_x);
        }
    }
    private enum Vertical {
        TOP,
        MIDDLE,
        BOTTOM,
        ;
        public static Vertical from(String pos_y) {
            if (pos_y == null) {
                return TOP;
            }
            pos_y = pos_y.toUpperCase(Locale.ROOT);
            if (pos_y.equals("CENTER")) {
                return MIDDLE;
            }

            return valueOf(pos_y);
        }
    }

    protected enum ClampMode {
        NONE, FLOOR, CEIL;
        public static ClampMode from(String value) {
            if (value != null) {
                return valueOf(value.toUpperCase(Locale.ROOT));
            }
            return NONE;
        }
    }

    private static DataBlock processImports(DataBlock data) throws IOException {
        // This is kinda weird as it appends the import to the current block instead of inserting it in the current
        // element list.  It's definitely a bit of a footgun.  The "correct" way to do this would be to make import part
        // of parsing in CAML, which is it's own sort of weirdness due to JSON interop.
        List<DataBlock.Value> direct = data.getValues("import");
        if (direct != null) {
            for (DataBlock.Value imp : direct) {
                data = new MergedBlocks(data, processImports(DataBlock.load(imp.asIdentifier())));
            }
        }
        List<DataBlock> imports = data.getBlocks("import");
        if (imports != null) {
            for (DataBlock imp : imports) {
                data = new MergedBlocks(data, processImports(DataBlock.load(imp.getValue("source").asIdentifier(), imp.getBlock("replace"))));
            }
        }
        return data;
    }

    protected GuiBuilder(DataBlock data) throws IOException {
        data = processImports(data);

        // common stuff
        this.x = data.getValue("x").asFloat(0f);
        this.y = data.getValue("y").asFloat(0f);
        this.screen_x = Horizontal.from(data.getValue("screen_x").asString());
        this.screen_y = Vertical.from(data.getValue("screen_y").asString());

        // Text stuff
        DataBlock txt = data.getBlock("text");
        if (txt != null) {
            text = txt.getValue("value").asString();
            textHeight = txt.getValue("height").asFloat(0f);
        } else {
            text = null;
            textHeight = 0;
        }
        
        // Lua Text stuff
        DataBlock luaTxt = data.getBlock("lua_text");
        if (luaTxt != null) {
            luaTextID = luaTxt.getValue("key").asString();
            luaTextHeight = luaTxt.getValue("height").asFloat(0f);
        } else {
            luaTextID = null;
            luaTextHeight = 0;
        }

        // Image stuff
        this.image = data.getValue("image").asIdentifier(null);
        if (image != null) {
            try (InputStream resourceStream = this.image.getResourceStream()) {
                BufferedImage tmp = ImageIO.read(resourceStream);
                width = tmp.getWidth();
                height = tmp.getHeight();
            }
        } else if (text != null) {
            width = (int) (textHeight/4 * text.length()); // Guesstimate
            height = (int) textHeight;
        } else if (luaTextID != null) {
            width = (int) (luaTextHeight/4 * luaTextID.length()); // TODO Get real text
            height = (int) luaTextHeight;
        } else {
            width = 0;
            height = 0;
        }
        


        // Controls
        String readout = data.getValue("readout").asString();
        if (readout != null) {
            Readouts readouts1 = null;
            try {
                readouts1 = Readouts.valueOf(readout.toUpperCase(Locale.ROOT));
            } catch (Exception e) {
                ImmersiveRailroading.warn("The readout %s is not a valid readout, skipped.", readout.toUpperCase(Locale.ROOT));
            } finally {
                this.readout = readouts1;
            }
        } else {
            this.readout = null;
        }
        this.control = data.getValue("control").asString();
        this.setting = data.getValue("setting").asString();
        this.setting_default = data.getValue("setting_default").asFloat();
        this.texture_variant = data.getValue("texture_variant").asString();
        DataBlock soundBlock = data.getBlock("sound");
        this.sound = soundBlock != null ? new EntityRollingStockDefinition.ControlSoundsDefinition(soundBlock) : null;
        this.global = data.getValue("global").asBoolean(false);
        this.invert = data.getValue("invert").asBoolean(false);
        this.translucent = data.getValue("translucent").asBoolean(data.getValue("hide").asBoolean(false));
        this.toggle = data.getValue("toggle").asBoolean(false);
        this.clamp = ClampMode.from(data.getValue("clamp").asString());

        DataBlock tl = data.getBlock("translate");
        if (tl != null) {
            this.tlx = tl.getValue("x").asFloat(0);
            this.tly = tl.getValue("y").asFloat(0);
        } else {
            tlx = tly = 0;
        }

        DataBlock rot = data.getBlock("rotate");
        if (rot != null) {
            this.rotx = rot.getValue("x").asFloat(0);
            this.roty = rot.getValue("y").asFloat(0);
            this.rotdeg = rot.getValue("degrees").asFloat(360);
            this.rotoff = rot.getValue("offset").asFloat(0);
        } else {
            this.rotx = 0;
            this.roty = 0;
            this.rotdeg = 0;
            this.rotoff = 0;
        }

        DataBlock scale = data.getBlock("scale");
        if (scale != null) {
            this.scalex = scale.getValue("x").asFloat();
            this.scaley = scale.getValue("y").asFloat();
        } else {
            this.scalex = null;
            this.scaley = null;
        }

        DataBlock color = data.getBlock("color");
        if (color != null) {
            color.getValueMap().forEach((key, value) -> {
                String hex = value.asString();
                if (hex.length() == 8) {
                    hex = hex.replace("0x", "0xFF");
                    hex = hex.replace("0X", "0XFF");
                }
                colors.put(Float.parseFloat(key), (int)(long)Long.decode(hex));
            });
        }

        elements = new ArrayList<>();

        // Children
        List<DataBlock> elem = data.getBlocks("elements");
        if (elem == null) {
            elem = data.getBlocks("element");
        }
        if (elem != null) {
            for (DataBlock element : elem) {
                elements.add(new GuiBuilder(element));
            }
        }
    }

    public static GuiBuilder parse(Identifier overlay) throws IOException {
        return new GuiBuilder(DataBlock.load(overlay));
    }

    protected void applyPosition(Matrix4 matrix, int maxx, int maxy) {
        matrix.translate(this.x, this.y, 0);

        switch (screen_x) {
            case LEFT:
                // NOP
                break;
            case MIDDLE:
                matrix.translate(maxx/2f, 0, 0);
                break;
            case RIGHT:
                matrix.translate(maxx, 0, 0);
                break;
        }
        switch (screen_y) {
            case TOP:
                // NOP
                break;
            case MIDDLE:
                matrix.translate(0, maxy/2f, 0);
                break;
            case BOTTOM:
                matrix.translate(0, maxy, 0);
                break;
        }
    }

    private float getValue(EntityRollingStock stock) {
        float value = 0;
        if (readout != null) {
            value = readout.getValue(stock, temporary_value);
        } else if (control != null) {
            value = stock.getControlPosition(control);
        } else if (setting != null) {
            if (!ConfigGraphics.settings.containsKey(setting) && setting_default != null) {
                ConfigGraphics.settings.put(setting, setting_default);
            }

            value = ConfigGraphics.settings.getOrDefault(setting, 0f);
        } else if (texture_variant != null) {
            value = texture_variant.equals(stock.getTexture()) ? 1 : 0;
        }

        switch (clamp) {
            case FLOOR:
                value = value < 0.95 ? 0 : 1;
            case CEIL:
                value = value < 0.05 ? 0 : 1;
        }

        if (invert) {
            value = 1 - value;
        }

        return value;
    }

    protected void applyValue(Matrix4 matrix, float value) {
        if (tlx != 0 || tly != 0) {
            matrix.translate(tlx * value, tly * value, 0);
        }
        if (rotdeg != 0) {
            matrix.translate(rotx, roty, 0);
            matrix.rotate(Math.toRadians(rotdeg * value + rotoff), 0, 0, 1);
            matrix.translate(-rotx, -roty, 0);
        }
        if (scalex != null || scaley != null) {
            matrix.scale(scalex != null ? scalex * value : 1, scaley != null ? scaley * value : 1, 1);
        }
    }

    public void render(RenderState state, EntityRollingStock stock) {
        render(stock, state.clone().color(1, 1, 1, 1), GUIHelpers.getScreenWidth(), GUIHelpers.getScreenHeight(), 0xFFFFFFFF);
    }

    private void render(EntityRollingStock stock, RenderState state, int maxx, int maxy, int baseColor) {
        float value = getValue(stock);
        if (translucent) {
            if (value == 0) {
                return;
            }
            float alpha = (baseColor >> 24 & 255) / 255f * value;
            baseColor = baseColor & 0x00FFFFFF | ((int)(alpha * 255f) << 24);
        }

        state = state.clone(); // TODO mem opt?
        applyPosition(state.model_view(), maxx, maxy);
        applyValue(state.model_view(), value);

        Float colorKey = null;
        for (float key : colors.keySet()) {
            if (key <= value && (colorKey == null || key > colorKey)) {
                colorKey = key;
            }
        }

        if (colorKey != null && colors.containsKey(colorKey)) {
            float oldAlpha = (baseColor >> 24 & 255) / 255f;

            int newColor = colors.get(colorKey);
            float newAlpha = (newColor >> 24 & 255) / 255f;
            baseColor = newColor & 0x00FFFFFF | ((int)(newAlpha * oldAlpha * 255f) << 24);
        }

        if (colorKey != null || translucent) {
            state.color((baseColor >> 16 & 255) / 255.0f, (baseColor >> 8 & 255) / 255.0f, (baseColor & 255) / 255.0f, (baseColor >> 24 & 255) / 255.0f);
        }

        if (image != null) {
            DirectDraw draw = new DirectDraw();
            draw.vertex(0, 0, 0).uv(0, 0);
            draw.vertex(0, height, 0).uv(0, 1);
            draw.vertex(width, height, 0).uv(1, 1);
            draw.vertex(width, 0, 0).uv(1, 0);
            draw.draw(state.clone()
                    .texture(Texture.wrap(image))
                    .alpha_test(false)
                    .blend(new BlendMode(BlendMode.GL_SRC_ALPHA, BlendMode.GL_ONE_MINUS_SRC_ALPHA))
            );
        }
        if (text != null) {
            String out = text;
            for (Stat stat : Stat.values()) {
                String statStr = stat.toString();
                int index = out.indexOf(statStr);
                if (index == -1 /* !contain() */ ) continue;

                if (stat.hasDecimalSetting()) {
                    int decimalIndex = index + statStr.length();

                    if (decimalIndex + 1 < out.length() // Check if we have both dot and number
                        && out.charAt(decimalIndex) == '.'
                        && Character.isDigit(out.charAt(decimalIndex + 1))) {
                        // [stat].[digit(0~5)]
                        int dig = Character.getNumericValue(out.charAt(decimalIndex + 1));
                        dig = MathUtil.clamp(dig, 0, 5);

                        out = out.replace(out.substring(index, decimalIndex + 2), stat.getValue(stock, dig));
                    } else {
                        out = out.replace(statStr, stat.getValue(stock));
                    }
                } else {
                    out = out.replace(statStr, stat.getValue(stock));
                }
            }
            for (GuiText label : new GuiText[]{GuiText.LABEL_THROTTLE, GuiText.LABEL_REVERSER, GuiText.LABEL_BRAKE}) {
                out = out.replace(label.getValue(), label.toString());
            }
            // Text is 8px tall
            float scale = textHeight / 8f;
            Matrix4 mat = state.model_view().copy();
            mat.scale(scale, scale, scale);
            GUIHelpers.drawCenteredString(out, 0, 0, baseColor, mat);
        }
        if (luaTextID != null && stock instanceof EntityScriptableRollingStock) {        
            Map<String, String> texts = ((EntityScriptableRollingStock) stock).getLuaGuiText();
            String out = texts.get(luaTextID);
            if (out != null) {
             // Text is 8px tall
                float scale = luaTextHeight / 8f;
                Matrix4 mat = state.model_view().copy();
                mat.scale(scale, scale, scale);
                //GUIHelpers.drawString(out, 0, 0, baseColor, mat);
                GUIHelpers.drawCenteredString(out, 0, 0, baseColor, mat);
            }
        }
        for (GuiBuilder element : elements) {
            element.render(stock, state, maxx, maxy, baseColor);
        }
    }

    private GuiBuilder find(EntityRollingStock stock, Matrix4 matrix, int maxx, int maxy, int x, int y) {
        float value = getValue(stock);
        if (translucent && value == 0) {
            return null;
        }
        matrix = matrix.copy(); // TODO mem opt?
        applyPosition(matrix, maxx, maxy);
        applyValue(matrix, value);
        for (GuiBuilder element : elements) {
            GuiBuilder found = element.find(stock, matrix, maxx, maxy, x, y);
            if (found != null) {
                return found;
            }
        }

        if (interactable() && (image != null || text != null || luaTextID != null)) {
            if (control == null && setting == null && texture_variant == null) {
                if (readout == null) {
                    return null;
                }
                switch (readout) {
                    case THROTTLE:
                    case REVERSER:
                    case TRAIN_BRAKE:
                    case TRAIN_BRAKE_LEVER:
                    case INDEPENDENT_BRAKE:
                    case COUPLER_FRONT:
                    case COUPLER_REAR:
                    case BELL:
                    case WHISTLE:
                    case HORN:
                    case HORN_LOW:
                    case ENGINE:
                    case EMERGENCY:
                        break;
                    default:
                        return null;
                }
            }
            int border = 2;
            Vec3d cornerA = matrix.apply(new Vec3d((image == null ? -width : 0)-border, -border, 0));
            Vec3d cornerB = matrix.apply(new Vec3d((image == null ? -width : 0)-border, height + border, 0));
            Vec3d cornerC = matrix.apply(new Vec3d(width + border, -border, 0));
            Vec3d cornerD = matrix.apply(new Vec3d(width + border, height + border, 0));

            Polygon poly = new Polygon(
                    new int[]{(int) cornerA.x, (int) cornerB.x, (int) cornerC.x, (int) cornerD.x},
                    new int[]{(int) cornerA.y, (int) cornerB.y, (int) cornerC.y, (int) cornerD.y},
                    4
            );
            if (poly.getBounds2D().contains(x, y)) {
                return this;
            }
        }
        return null;
    }

    private boolean interactable() {
        return tlx != 0 || tly != 0 || rotdeg != 0 || scalex != null || scaley != null || toggle;
    }

    protected void onMouseClick(EntityRollingStock stock) {
        if (sound != null) {
            sound.effects(stock, true, getValue(stock), MinecraftClient.getPlayer().getPosition());
        }
        if (readout == Readouts.HORN || readout == Readouts.HORN_LOW) {
            new ControlChangePacket(stock, readout, control, global, texture_variant, 1).sendToServer();
        }
    }

    private void onMouseMove(EntityRollingStock stock, Matrix4 matrix, GuiBuilder target, int maxx, int maxy, int x, int y) {
        float value = getValue(stock);
        matrix = matrix.copy(); // TODO mem opt?
        applyPosition(matrix, maxx, maxy);
        Matrix4 preApply = matrix.copy();
        applyValue(matrix, value);

        if (target == this) {
            // 0 0 imageHeight imageWidth

            if (toggle) {
                return;
            }

            float closestValue = value;
            double closestDelta = 999999;

            for (float checkValue = 0; checkValue <= 1; checkValue += 0.01) {
                Matrix4 temp = preApply.copy();
                if (tlx != 0 || tly != 0) {
                    temp.translate(tlx * checkValue, tly * checkValue, 0);
                }
                if (rotdeg != 0) {
                    temp.translate(rotx, roty, 0);
                    temp.rotate(Math.toRadians(rotdeg * checkValue + rotoff), 0, 0, 1);
                    temp.translate(-rotx, -roty, 0);
                }
                if (scalex != null || scaley != null) {
                    temp.scale(scalex != null ? scalex * checkValue : 1, scaley != null ? scaley * checkValue : 1, 1);
                }

                Vec3d checkMiddle = temp.apply(new Vec3d(width /2f, height /2f, 0));
                double delta = checkMiddle.distanceTo(new Vec3d(x, y, 0));
                if (delta < closestDelta) {
                    closestDelta = delta;
                    closestValue = checkValue;
                }
            }

            if (closestValue != value) {
                float val = invert ? 1 - closestValue : closestValue;
                temporary_value = val;
                if (setting != null) {
                    ConfigGraphics.settings.put(setting, val);
                    ConfigFile.write(ConfigGraphics.class);
                } else {
                    if (readout != Readouts.TRAIN_BRAKE_LEVER) {
                        new ControlChangePacket(stock, readout, control, global, texture_variant, val).sendToServer();
                    }
                }
            }

            if (target.sound != null) {
                target.sound.effects(stock, true, target.getValue(stock), MinecraftClient.getPlayer().getPosition());
            }
        } else {
            for (GuiBuilder element : elements) {
                element.onMouseMove(stock, matrix, target, maxx, maxy, x, y);
            }
        }
    }

    private static GuiBuilder scrollTarget = null;
    private static int lastScrolled = 0;
    public boolean onMouseScroll(double scroll, EntityRollingStock stock, int maxx, int maxy, int x, int y) {
        if (!MinecraftClient.isReady()) {
            return true;
        }
        int ticks = MinecraftClient.getPlayer().getTickCount();

        GuiBuilder target = find(stock, new Matrix4(), maxx, maxy, x, y);
        if (target == null && lastScrolled + 20 > ticks) {
            target = scrollTarget;
        }

        if (target != null && !target.toggle) {
            target.onMouseClick(stock);

            float value = target.getValue(stock);

            // Same as ClientPartDragging
            if (stock instanceof LocomotiveDiesel && target.readout == Readouts.REVERSER) {
                value += scroll > 0 ? 0.5 : -0.5;
            } else {
                value += scroll / -50 * ConfigGraphics.ScrollSpeed;
            }

            if (target.setting != null) {
                ConfigGraphics.settings.put(target.setting, value);
                ConfigFile.write(ConfigGraphics.class);
            } else {
                if (target.readout != Readouts.TRAIN_BRAKE_LEVER) {
                    new ControlChangePacket(stock, target.readout, target.control, target.global, target.texture_variant, value).sendToServer();
                }
            }

            scrollTarget = target;
            lastScrolled = ticks;

            return false;
        }
        return true;
    }

    public void onMouseRelease(EntityRollingStock stock) {
        float value = getValue(stock);

        if (sound != null) {
            sound.effects(stock, false, value, MinecraftClient.getPlayer().getPosition());
        }

        if (toggle) {
            value = 1 - value;
            if (invert) {
                value = 1 - value;
            }
        }

        if (readout == Readouts.HORN || readout == Readouts.HORN_LOW || readout == Readouts.WHISTLE) {
            value = 0;
        }

        if (setting != null) {
            ConfigGraphics.settings.put(setting, value);
            ConfigFile.write(ConfigGraphics.class);
        } else {
            new ControlChangePacket(stock, readout, control, global, texture_variant, value).sendToServer();
        }

        temporary_value = 0.5f;
    }


    private static GuiBuilder target = null;

    public boolean click(ClientEvents.MouseGuiEvent event, EntityRollingStock stock) {
        switch (event.action) {
            case CLICK:
                if (target != null) {
                    // Weird hack for when mouse goes out of the window
                    target.onMouseRelease(stock);
                }
                target = find(stock, new Matrix4(), GUIHelpers.getScreenWidth(), GUIHelpers.getScreenHeight(), event.x, event.y);
                if (target != null) {
                    target.onMouseClick(stock);
                }
                return target == null;
            case RELEASE:
                if (target != null) {
                    target.onMouseRelease(stock);
                    target = null;
                    return false;
                }
                break;
            case MOVE:
                if (target != null) {
                    this.onMouseMove(stock, new Matrix4(), target, GUIHelpers.getScreenWidth(), GUIHelpers.getScreenHeight(), event.x, event.y);
                    return false;
                }
                break;
            case SCROLL:
                return this.onMouseScroll(event.scroll, stock, GUIHelpers.getScreenWidth(), GUIHelpers.getScreenHeight(), event.x, event.y);
        }
        return true;
    }

    public static void onClientTick() {
        if (target != null && (target.readout == Readouts.TRAIN_BRAKE_LEVER)) {
            if (!MinecraftClient.isReady()) {
                return ;
            }
            Entity riding = MinecraftClient.getPlayer().getRiding();
            if (!(riding instanceof EntityRollingStock)) {
                return ;
            }
            EntityRollingStock stock = (EntityRollingStock) riding;
            float value = target.invert ? target.getValue(stock) : 1 - target.getValue(stock);
            new ControlChangePacket(stock, target.readout, target.control, target.global, target.texture_variant, value).sendToServer();
        }
    }

    public static class ControlChangePacket extends Packet {
        @TagField
        private UUID stockUUID;
        @TagField(typeHint = Readouts.class)
        private Readouts readout;
        @TagField
        private String controlGroup;
        @TagField
        private boolean global;
        @TagField
        private float value;

        @TagField
        private String texture_variant;
        public ControlChangePacket() {
            super(); // Reflection
        }

        public ControlChangePacket(EntityRollingStock stock, Readouts readout, String controlGroup, boolean global, String texture_variant, float value) {
            this.stockUUID = stock.getUUID();
            this.readout = readout;
            this.controlGroup = controlGroup;
            this.global = global;
            this.texture_variant = texture_variant;
            this.value = value;
            // Update the UI, server will resync once the update actually happens
            update(stock);
        }

        @Override
        protected void handle() {
            EntityRollingStock stock = getWorld().getEntity(stockUUID, EntityRollingStock.class);
            if (stock != null) {
                update(stock);
            }
        }
        public void update(EntityRollingStock stock) {
            // TODO permissions!
            if (controlGroup != null) {
                switch (controlGroup) {
                    case "REVERSERFORWARD":
                        readout = Readouts.REVERSER;
                        value = 1;
                        break;
                    case "REVERSERNEUTRAL":
                        readout = Readouts.REVERSER;
                        value = 0.5f;
                        break;
                    case "REVERSERBACKWARD":
                        readout = Readouts.REVERSER;
                        value = 0;
                        break;
                    default:
                        if (global) {
                            ((EntityCoupleableRollingStock)stock).mapTrain((EntityCoupleableRollingStock) stock, false, target -> {
                                target.setControlPosition(controlGroup, value);
                            });
                        } else {
                            stock.setControlPosition(controlGroup, value);
                        }
                        return;
                }
            }
            if (readout != null) {
                if (global) {
                    ((EntityCoupleableRollingStock)stock).mapTrain((EntityCoupleableRollingStock) stock, false, target -> {
                        readout.setValue(target, value);
                    });
                } else {
                    readout.setValue(stock, value);
                }
            }
            if (texture_variant != null && value == 1) {
                stock.setTexture(texture_variant);
            }
        }
    }
}
