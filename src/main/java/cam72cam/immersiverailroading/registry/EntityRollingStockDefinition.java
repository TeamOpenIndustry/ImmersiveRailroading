package cam72cam.immersiverailroading.registry;

import cam72cam.immersiverailroading.Config;
import cam72cam.immersiverailroading.ConfigSound;
import cam72cam.immersiverailroading.ImmersiveRailroading;
import cam72cam.immersiverailroading.entity.*;
import cam72cam.immersiverailroading.entity.EntityCoupleableRollingStock.CouplerType;
import cam72cam.immersiverailroading.sound.*;
import cam72cam.immersiverailroading.util.floor.NavMesh;
import cam72cam.immersiverailroading.model.part.Door;
import cam72cam.immersiverailroading.registry.EntityRollingStockDefinition.ControlSoundsDefinition;
import cam72cam.immersiverailroading.registry.EntityRollingStockDefinition.LightDefinition;
import cam72cam.immersiverailroading.registry.EntityRollingStockDefinition.ScriptDefinition;
import cam72cam.immersiverailroading.registry.EntityRollingStockDefinition.ScriptType;
import cam72cam.immersiverailroading.util.*;
import cam72cam.immersiverailroading.gui.overlay.GuiBuilder;
import cam72cam.immersiverailroading.gui.overlay.Readouts;
import cam72cam.immersiverailroading.library.*;
import cam72cam.immersiverailroading.model.StockModel;
import cam72cam.immersiverailroading.model.components.ModelComponent;
import cam72cam.mod.entity.EntityRegistry;
import cam72cam.mod.entity.boundingbox.IBoundingBox;
import cam72cam.mod.math.Vec3d;
import cam72cam.mod.model.mesh.Face;
import cam72cam.mod.model.mesh.Model;
import cam72cam.mod.model.util.FaceAccessor;
import cam72cam.mod.resource.Identifier;
import cam72cam.mod.serialization.*;
import cam72cam.mod.serialization.ResourceCache.GenericByteBuffer;
import cam72cam.mod.serialization.TagCompound;
import cam72cam.mod.serialization.TagField;
import cam72cam.mod.serialization.TagMapped;
import cam72cam.mod.sound.ISound;
import cam72cam.mod.text.TextUtil;
import cam72cam.mod.world.World;
import de.poizzy.luaj.Prototype;
import de.poizzy.luaj.compiler.LuaC;

import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;

import java.io.*;
import java.util.*;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@TagMapped(EntityRollingStockDefinition.TagMapper.class)
public abstract class EntityRollingStockDefinition {
    private static final Identifier DEFAULT_PARTICLE_TEXTURE = new Identifier(ImmersiveRailroading.MODID, "textures/light.png");

    public final String defID;
    private final Class<? extends EntityRollingStock> type;

    public final List<String> itemGroups;
    public Map<String, String> textureNames;
    public float dampeningAmount;
    public Gauge recommended_gauge;
    public Boolean shouldSit;
    public Identifier wheel_sound;
    public Identifier clackFront;
    public Identifier clackRear;
    public double internal_model_scale;
    public Identifier couple_sound;
    public Identifier sliding_sound;
    public Identifier flange_sound;
    public Identifier collision_sound;
    public double flange_min_yaw;
    double internal_inv_scale;
    public String name;
    public String modelerName;
    public String packName;
    protected Set<String> tags;
    private ValveGearConfig valveGear;
    public float darken;
    public Identifier modelLoc;
    protected StockModel<?, ?> stockModel;
    private float bogeyFront;
    private float bogeyRear;
    private float couplerOffsetFront;
    private float couplerOffsetRear;
    private float couplerSlackFront;
    private float couplerSlackRear;
    private boolean scalePitch;
    private double frontBounds;
    private double rearBounds;
    private double heightBounds;
    private double widthBounds;
    public Vec3d passengerCenter;
    public Double passengerCompartmentLength;
    public Double passengerCompartmentWidth;
    private double weight;
    private int maxPassengers;
    private int snowLayers;
    private float interiorLightLevel;
    private boolean hasIndependentBrake;
    private boolean hasHandBrake;
    private float handBrakeCoefficient;
    private boolean hasPressureBrake;
    private boolean hasEpBrake;
    private boolean hasSingleReleaseBrake;
    private final EnumMap<ModelComponentType, List<ModelComponent>> renderComponents;
    private final List<ItemComponentType> itemComponents;
    private final Function<EntityBuildableRollingStock, float[][]> heightmap;
    private final Map<String, LightDefinition> lights = new HashMap<>();
    protected final Map<String, ControlSoundsDefinition> controlSounds = new HashMap<>();
    private List<Identifier> smokeParticleTextures;
    private List<Identifier> steamParticleTextures;
    private boolean isLinearBrakeControl;
    private GuiBuilder overlay;
    private List<String> extraTooltipInfo;
    private double swayMultiplier;
    private double tiltMultiplier;
    private float brakeCoefficient;
    private PhysicalMaterials brakeMaterials;
    public double rollingResistanceCoefficient;
    public double directFrictionCoefficient;
    private int magneticTrackBrake;
    private int speedBrakeSqueal;
    private float curveResistanceCoefficient;
    public float dragCoefficient;
    
    public SoundDefinition brakeHighSpeedSound;
    public SoundDefinition brakeLowSpeedSound;
    public SoundDefinition brakeShoeSound;
    public SoundDefinition brakePressureSound;

    public Identifier script;
    public List<String> addScripts;
    public List<ScriptDefinition> scripts;

    public List<AnimationDefinition> animations;
    public Map<String, Float> cgDefaults;
    public Map<String, DataBlock> widgetConfig;

    public List<StockSound> customSounds;

    public NavMesh navMesh;

    public static class SoundDefinition {
        public final Identifier start;
        public final Identifier main;
        public final boolean looping;
        public final Identifier stop;
        public final Float distance;
        public final float volume;

        public SoundDefinition(Identifier fallback) {
            // Simple
            start = null;
            main = fallback;
            looping = true;
            stop = null;
            distance = null;
            volume = 1;
        }

        public SoundDefinition(DataBlock obj) {
            start = obj.getValue("start").asIdentifier();
            main = obj.getValue("main").asIdentifier();
            looping = obj.getValue("looping").asBoolean(true);
            stop = obj.getValue("stop").asIdentifier();
            distance = obj.getValue("distance").asFloat();
            volume = obj.getValue("volume").asFloat(1.0f);
        }

        public static SoundDefinition getOrDefault(DataBlock block, String key) {
            DataBlock found = block.getBlock(key);
            if (found != null) {
                return new SoundDefinition(found);
            }
            Identifier ident = block.getValue(key).asIdentifier();
            if (ident != null && ident.canLoad()) {
                return new SoundDefinition(ident);
            }
            return null;
        }
    }

    public static class AnimationDefinition {
        public enum AnimationMode {
            VALUE,
            PLAY_FORWARD,
            PLAY_REVERSE,
            PLAY_BOTH,
            LOOP,
            LOOP_SPEED
        }
        public final String control_group;
        public final AnimationMode mode;
        public final Readouts readout;
        public final Identifier animatrix;
        public final float offset;
        public final boolean invert;
        public final float rangeMin;
        public final float rangeMax;
        public final float frames_per_tick;
        public final SoundDefinition sound;

        public AnimationDefinition(DataBlock obj) {
            control_group = obj.getValue("control_group").asString();
            String readout = obj.getValue("readout").asString();
            this.readout = readout != null ? Readouts.valueOf(readout.toUpperCase(Locale.ROOT)) : null;
            if (control_group == null && readout == null) {
                throw new IllegalArgumentException("Must specify either a control group or a readout for an animation");
            }
            animatrix = obj.getValue("animatrix").asIdentifier();
            mode = AnimationMode.valueOf(obj.getValue("mode").asString().toUpperCase(Locale.ROOT));
            offset = obj.getValue("offset").asFloat(0f);
            invert = obj.getValue("invert").asBoolean(false);
            rangeMin = obj.getValue("range_min").asFloat(0f);
            rangeMax = obj.getValue("range_max").asFloat(1f);
            frames_per_tick = obj.getValue("frames_per_tick").asFloat(1f);
            sound = SoundDefinition.getOrDefault(obj, "sound");
        }

        public boolean valid() {
            return animatrix != null && (control_group != null || readout != null);
        }
    }

    public static class LightDefinition {
        public static final Identifier default_light_tex = new Identifier(ImmersiveRailroading.MODID, "textures/light.png");

        public final float blinkIntervalSeconds;
        public final float blinkOffsetSeconds;
        public final boolean blinkFullBright;
        public final boolean revertDirection;
        public final String reverseColor;
        public final Identifier lightTex;
        public final boolean castsLight;

        private LightDefinition(DataBlock data) {
            blinkIntervalSeconds = data.getValue("blinkIntervalSeconds").asFloat(0f);
            blinkOffsetSeconds = data.getValue("blinkOffsetSeconds").asFloat(0f);
            blinkFullBright = data.getValue("blinkFullBright").asBoolean(true);
            revertDirection = data.getValue("revertDirection").asBoolean(false);
            reverseColor = data.getValue("reverseColor").asString();
            lightTex = data.getValue("texture").asIdentifier(default_light_tex);
            castsLight = data.getValue("castsLight").asBoolean(true);
        }
    }

    public static class ControlSoundsDefinition {
        public final Identifier engage;
        public final Identifier move;
        public final Float movePercent;
        public final Identifier disengage;

        private final Map<UUID, List<ISound>> sounds = new HashMap<>();
        private final Map<UUID, Float> lastMoveSoundValue = new HashMap<>();
        private final Map<UUID, Boolean> wasSoundPressed = new HashMap<>();
        private static final List<ISound> toStop = new ArrayList<>();

        public ControlSoundsDefinition(Identifier engage, Identifier move, Float movePercent, Identifier disengage) {
            this.engage = engage;
            this.move = move;
            this.movePercent = movePercent;
            this.disengage = disengage;
        }

        public ControlSoundsDefinition(DataBlock data) {
            engage = data.getValue("engage").asIdentifier();
            move = data.getValue("move").asIdentifier();
            movePercent = data.getValue("movePercent").asFloat();
            disengage = data.getValue("disengage").asIdentifier();
        }

        public static void cleanupStoppedSounds() {
            if (toStop.isEmpty()) {
                return;
            }
            for (ISound sound : toStop) {
                sound.stop();
            }
            toStop.clear();
        }

        private void createSound(EntityRollingStock stock, Identifier sound, Vec3d pos, boolean repeats) {
            if (sound == null) {
                return;
            }
            ISound snd = stock.createSound(sound, repeats, 10, ConfigSound.SoundCategories::controls);
            snd.setVelocity(stock.getVelocity());
            snd.setVolume(1);
            snd.setPitch(1f);
            snd.play(pos);
            sounds.computeIfAbsent(stock.getUUID(), k -> new ArrayList<>()).add(snd);
        }

        public void effects(EntityRollingStock stock, boolean isPressed, float value, Vec3d pos) {
            if (this.sounds.containsKey(stock.getUUID())) {
                for (ISound snd : new ArrayList<>(this.sounds.get(stock.getUUID()))) {
                    if (snd.isPlaying()) {
                        snd.setVelocity(stock.getVelocity());
                        snd.setPosition(pos);
                    }
                }
            }

            Boolean wasPressed = wasSoundPressed.getOrDefault(stock.getUUID(), false);
            wasSoundPressed.put(stock.getUUID(), isPressed);

            float lastValue = lastMoveSoundValue.computeIfAbsent(stock.getUUID(), k -> value);

            if (!wasPressed && isPressed) {
                // Start
                createSound(stock, engage, pos, false);
                if (move != null && movePercent == null) {
                    // Start move repeat
                    createSound(stock, move, pos, true);
                }
            } else if (wasPressed && !isPressed) {
                // Release
                if (this.sounds.containsKey(stock.getUUID())) {
                    // Start and Stop may have happend between ticks, we want to wait till the next tick to stop the sound
                    toStop.addAll(this.sounds.remove(stock.getUUID()));
                }
                createSound(stock, disengage, pos, false);
            } else if (move != null && movePercent != null){
                // Move
                if (Math.abs(lastValue - value) > movePercent) {
                    createSound(stock, move, pos, false);
                    lastMoveSoundValue.put(stock.getUUID(), value);
                }
            }
        }

        public <T extends EntityMoveableRollingStock> void removed(T stock) {
            List<ISound> removed = this.sounds.remove(stock.getUUID());
            if (removed != null) {
                for (ISound sound : removed) {
                    sound.stop();
                }
            }
        }
    }

    public class ScriptDefinition {
        public final String name;
        public final Prototype compiledScript;
        public final ScriptType type;


        public ScriptDefinition(Identifier location, ScriptType type) {
            this.type = type;
            this.name = new File(location.getPath()).getName();

            try (InputStream input = location.getResourceStream()) {
                this.compiledScript = LuaC.instance.compile(input, name);
            } catch (Exception e) {
                throw new RuntimeException(String.format("An error occurred while compiling script %s of stock %s", name, defID), e);
            }
        }
    }

    public enum ScriptType {
        MAIN,
        MODULE
    }

    public EntityRollingStockDefinition(Class<? extends EntityRollingStock> type, String defID, DataBlock data) throws Exception {
        this.type = type;
        this.defID = defID;


        loadData(transformData(data));

        this.stockModel = createModel();
        Model model = stockModel.model;
        this.itemGroups = model.getGroups().keySet().stream()
                               .filter(x -> !ModelComponentType.shouldRender(x))
                               .collect(Collectors.toList());

        this.navMesh = new NavMesh(this);

        this.renderComponents = new EnumMap<>(ModelComponentType.class);
        for (ModelComponent component : model.allComponents) {
            renderComponents.computeIfAbsent(component.type, v -> new ArrayList<>()).add(0, component);
        }

        itemComponents = stockModel.allComponents.stream()
                                                 .map(component -> component.type)
                                                 .map(ItemComponentType::from)
                                                 .filter(Objects::nonNull)
                                                 .collect(Collectors.toList());

        frontBounds = -model.minOfGroups(model.groups()).x;
        rearBounds = model.maxOfGroups(model.groups()).x;
        widthBounds = model.widthOfGroups(model.groups());

        // Bad hack for height bounds
        ArrayList<String> heightGroups = new ArrayList<>();
        for (String group : model.groups()) {
            boolean ignore = false;
            for (ModelComponentType rct : ModelComponentType.values()) {
                if (rct.collisionsEnabled) {
                    continue;
                }
                for (int i = 0; i < 10; i++) {
                    if (Pattern.matches(rct.regex.replace("#ID#", "" + i), group)) {
                        ignore = true;
                        break;
                    }
                }
                if (ignore) {
                    break;
                }
            }
            if (!ignore) {
                heightGroups.add(group);
            }
        }
        heightBounds = model.heightOfGroups(heightGroups);

        this.heightmap = initHeightmap();
    }

    public final EntityRollingStock spawn(World world, Vec3d pos, float yaw, Gauge gauge, String texture) {
        EntityRollingStock stock = (EntityRollingStock) EntityRegistry.create(world, type);
        stock.setPosition(pos);
        stock.setRotationYaw(yaw);
        // Override prev
        stock.setRotationYaw(yaw);
        stock.setup(this, gauge, texture);

        return stock;
    }

    public boolean shouldScalePitch() {
        return ConfigSound.scaleSoundToGauge && scalePitch;
    }

    protected Identifier defaultDataLocation() {
        return new Identifier(ImmersiveRailroading.MODID, "rolling_stock/default/base.caml");
    }

    private DataBlock withImports(DataBlock data) throws IOException {
        List<DataBlock.Value> imports = data.getValues("import");
        if (imports != null) {
            for (DataBlock.Value toImport : imports) {
                DataBlock loaded = DataBlock.load(toImport.asIdentifier());
                loaded = withImports(loaded);
                // Graft data on TOP of loaded
                data = new MergedBlocks(loaded, data);
            }
        }
        return data;
    }

    private DataBlock transformData(DataBlock data) throws IOException {
        DataBlock base = DataBlock.load(defaultDataLocation());
        return new MergedBlocks(withImports(base), withImports(data));
    }

    public void loadData(DataBlock data) throws Exception {
        name = data.getValue("name").asString();
        modelerName = data.getValue("modeler").asString();
        packName = data.getValue("pack").asString();
        tags = new HashSet<>();
        List<DataBlock.Value> tagValues = data.getValues("tags");
        if (tagValues != null) {
            tagValues.forEach(v -> tags.add(v.asString()));
        }

        darken = data.getValue("darken_model").asFloat();
        internal_model_scale = 1;
        internal_inv_scale = 1;
        // TODO Gauge.from(Gauge.STANDARD).value() what happens when != Gauge.STANDARD
        this.recommended_gauge = Gauge.from(Gauge.STANDARD);
        Double model_gauge_m = data.getValue("model_gauge_m").asDouble();
        if (model_gauge_m != null) {
            this.recommended_gauge = Gauge.from(model_gauge_m);
            internal_model_scale = Gauge.STANDARD / model_gauge_m;
        }
        Double recommended_gauge_m = data.getValue("recommended_gauge_m").asDouble();
        if (recommended_gauge_m != null) {
            this.recommended_gauge = Gauge.from(recommended_gauge_m);
        }
        if (this.recommended_gauge != Gauge.from(Gauge.STANDARD)) {
            internal_inv_scale = Gauge.STANDARD / recommended_gauge.value();
        }

        textureNames = new LinkedHashMap<>();
        //textureNames.put("", "Default");
        DataBlock tex_variants = data.getBlock("tex_variants");
        if (tex_variants != null) {
            tex_variants.getValueMap().forEach((key, value) -> textureNames.put(value.asString(), key));
        }

        Identifier mainScript = data.getValue("script").asIdentifier();
        if (mainScript != null && mainScript.canLoad()) {
            scripts = new ArrayList<>();
            scripts.add(new ScriptDefinition(mainScript, ScriptType.MAIN));
        }


        if (scripts != null) {
            List<DataBlock.Value> modules = data.getValues("add_scripts");
            if (modules != null) {
                modules.forEach(l -> {
                    String relative = l.asString();
                    Identifier location = mainScript.getRelative(relative);
                    scripts.add(new ScriptDefinition(location, ScriptType.MODULE));
                });
            }
        }

        try {
            List<DataBlock> alternates = new ArrayList<>();

            Identifier alt_textures = new Identifier(ImmersiveRailroading.MODID, defID.replace(".caml", ".json").replace(".json", "_variants.json"));
            List<InputStream> alts = alt_textures.getResourceStreamAll();
            for (InputStream input : alts) {
                alternates.add(JSON.parse(input));
            }

            alt_textures = new Identifier(alt_textures.getDomain(), alt_textures.getPath().replace(".json", ".caml"));
            alts = alt_textures.getResourceStreamAll();
            for (InputStream input : alts) {
                alternates.add(CAML.parse(input));
            }
            for (DataBlock alternate : alternates) {
                alternate.getValueMap().forEach((key, value) -> textureNames.put(value.asString(), key));
            }
        } catch (FileNotFoundException ex) {
            ImmersiveRailroading.catching(ex);
        }

        modelLoc = data.getValue("model").asIdentifier();

        DataBlock passenger = data.getBlock("passenger");

        passengerCenter = new Vec3d(-passenger.getValue("center_x").asDouble(), passenger.getValue("center_y").asDouble() - 0.35, 0).scale(internal_model_scale);
        passengerCompartmentLength = passenger.getValue("length").asDouble() * internal_model_scale;
        passengerCompartmentWidth = passenger.getValue("width").asDouble() * internal_model_scale;
        maxPassengers = passenger.getValue("slots").asInteger();
        shouldSit = passenger.getValue("should_sit").asBoolean();

        DataBlock pivot = data.getBlock("trucks"); // Legacy
        if (pivot == null) {
            pivot = data.getBlock("pivot");
        }
        bogeyFront = pivot.getValue("front").asFloat() * (float) internal_model_scale;
        bogeyRear = pivot.getValue("rear").asFloat() * (float) internal_model_scale;

        dampeningAmount = 1 - data.getValue("sound_dampening_percentage").asFloat();
        if (dampeningAmount < 0 || dampeningAmount > 1) {
            dampeningAmount = 0.5f;
        }
        scalePitch = data.getValue("scale_pitch").asBoolean();

        DataBlock couplers = data.getBlock("couplers");
        couplerOffsetFront = couplers.getValue("front_offset").asFloat() * (float) internal_model_scale;
        couplerOffsetRear = couplers.getValue("rear_offset").asFloat() * (float) internal_model_scale;
        couplerSlackFront = couplers.getValue("front_slack").asFloat() * (float) internal_model_scale;
        couplerSlackRear = couplers.getValue("rear_slack").asFloat() * (float) internal_model_scale;

        DataBlock properties = data.getBlock("properties");
        weight = properties.getValue("weight_kg").asInteger() * internal_inv_scale;
        valveGear = ValveGearConfig.get(properties, "valve_gear");
        hasIndependentBrake = properties.getValue("independent_brake").asBoolean();
        hasHandBrake = properties.getValue("hand_brake").asBoolean(true);
        hasPressureBrake = properties.getValue("pressure_brake").asBoolean();
        hasEpBrake = properties.getValue("ep_brake").asBoolean(false);
        hasSingleReleaseBrake = properties.getValue("single_release_brake").asBoolean(false);
        magneticTrackBrake = properties.getValue("magnetic_brake_newton").asInteger(0);
        // Locomotives default to linear brake control
        isLinearBrakeControl = properties.getValue("linear_brake_control").asBoolean();
        speedBrakeSqueal = properties.getValue("speed_brake_squeal").asInteger(45);
        curveResistanceCoefficient = properties.getValue("curve_friction_coefficient").asFloat(1.0f);
        dragCoefficient = properties.getValue("drag_friction_coefficient").asFloat(0.02f);

        try {
            brakeMaterials = PhysicalMaterials.valueOf(properties.getValue("brake_shoe_material").asString(PhysicalMaterials.CAST_IRON.toString()));
        } catch (Exception ex) {
            ImmersiveRailroading.warn("Invalid brake_shoe_material, possible values are: %s", Arrays.toString(PhysicalMaterials.values()));
        }
        brakeCoefficient = PhysicalMaterials.STEEL.kineticFriction(brakeMaterials);
        brakeCoefficient = properties.getValue("brake_friction_coefficient").asFloat(brakeCoefficient);
        // https://en.wikipedia.org/wiki/Rolling_resistance#Rolling_resistance_coefficient_examples
        rollingResistanceCoefficient = properties.getValue("rolling_resistance_coefficient").asDouble();
        directFrictionCoefficient = properties.getValue("direct_friction_coefficient").asDouble();
        handBrakeCoefficient = properties.getValue("handbrake_coefficient").asFloat(1);
        swayMultiplier = properties.getValue("swayMultiplier").asDouble();
        tiltMultiplier = properties.getValue("tiltMultiplier").asDouble();

        interiorLightLevel = properties.getValue("interior_light_level").asFloat();

        DataBlock lights = data.getBlock("lights");
        if (lights != null) {
            lights.getBlockMap().forEach((key, block) -> this.lights.put(key, new LightDefinition(block)));
        }

        snowLayers = properties.getValue("snow_layers").asInteger();

        DataBlock sounds = data.getBlock("sounds");

        Identifier file = sounds.getValue("file").asIdentifier();
        if (file != null) {
            loadSounds(file);
        }

        wheel_sound = sounds.getValue("wheels").asIdentifier();
        clackFront = clackRear = sounds.getValue("clack").asIdentifier();
        clackFront = sounds.getValue("clack_front").asIdentifier(clackFront);
        clackRear = sounds.getValue("clack_rear").asIdentifier(clackRear);
        couple_sound = sounds.getValue("couple").asIdentifier();
        sliding_sound = sounds.getValue("sliding").asIdentifier();
        flange_sound = sounds.getValue("flange").asIdentifier();
        flange_min_yaw = sounds.getValue("flange_min_yaw").asDouble();
        collision_sound = sounds.getValue("collision").asIdentifier();
        brakeHighSpeedSound = SoundDefinition.getOrDefault(sounds, "brake_noise_fast");
        brakeLowSpeedSound = SoundDefinition.getOrDefault(sounds, "brake_noise_slow");
        brakeShoeSound = SoundDefinition.getOrDefault(sounds, "brake_apply");
        brakePressureSound = SoundDefinition.getOrDefault(sounds, "brake_pressure");
        
        DataBlock soundControls = sounds.getBlock("controls");
        if (soundControls != null) {
            soundControls.getBlockMap().forEach((key, block) -> controlSounds.put(key, new ControlSoundsDefinition(block)));
        }

        Identifier overlay = data.getValue("overlay").asIdentifier();
        this.overlay = overlay != null ? GuiBuilder.parse(overlay) : getDefaultOverlay(data);

        extraTooltipInfo = new ArrayList<>();
        List<DataBlock.Value> extra_tooltip_info = data.getValues("extra_tooltip_info");
        if (extra_tooltip_info != null) {
            extra_tooltip_info.forEach(value -> extraTooltipInfo.add(value.asString()));
        }

        smokeParticleTextures = steamParticleTextures = List.of(DEFAULT_PARTICLE_TEXTURE);
        DataBlock particles = data.getBlock("particles");
        if (particles != null) {
            DataBlock smoke = particles.getBlock("smoke");
            if (smoke != null) {
                List<DataBlock.Value> smokeTextures = smoke.getValues("textures");
                if (smokeTextures != null) {
                    smokeParticleTextures = smokeTextures.stream().map(val -> new Identifier(val.asString())).toList();
                    if (smokeParticleTextures.isEmpty()) {
                        throw new RuntimeException("Please add at least 1 particle texture in smoke textures!");
                    }
                } else {
                    //Legacy
                    smokeParticleTextures = List.of(new Identifier(smoke.getValue("texture").asString()));
                }
            }

            DataBlock steam = particles.getBlock("steam");
            if (steam != null) {
                List<DataBlock.Value> steamTextures = steam.getValues("textures");
                if (steamTextures != null) {
                    steamParticleTextures = steamTextures.stream().map(val -> new Identifier(val.asString())).toList();
                    if (steamParticleTextures.isEmpty()) {
                        throw new RuntimeException("Please add at least 1 particle texture in steam textures!");
                    }
                } else {
                    //Legacy
                    steamParticleTextures = List.of(new Identifier(steam.getValue("texture").asString()));
                }
            }
        }

        this.animations = new ArrayList<>();
        List<DataBlock> aobjs = data.getBlocks("animations");
        if (aobjs == null) {
            aobjs = data.getBlocks("animation");
        }
        if (aobjs != null) {
            for (DataBlock entry : aobjs) {
                animations.add(new AnimationDefinition(entry));
            }
        }

        this.cgDefaults = new HashMap<>();
        DataBlock controls = data.getBlock("controls");
        if (controls != null) {
            controls.getBlockMap().forEach((key, block) ->
                    this.cgDefaults.put(key, block.getValue("default").asFloat(0))
            );
        }
        this.widgetConfig = Collections.emptyMap();
        DataBlock widgets = data.getBlock("widgets");
        if (widgets != null) {
            widgetConfig = widgets.getBlockMap();
        }
    }

    public void loadSounds(Identifier file) throws IOException {
        DataBlock data = withImports(DataBlock.load(file));

        Map<String, SoundFile> soundFiles = new HashMap<>();
        data.getBlocks("sounds").forEach(s -> {
            SoundFile soundFile = new SoundFile(s);
            String name = s.getValue("name").asString();
            soundFiles.put(name, soundFile);
        });

        Map<String, ResponseCurve> curves = new HashMap<>();
        if (data.getBlocks("curve") != null) {
            data.getBlocks("curve").forEach(c -> {
                ResponseCurve curve = new ResponseCurve(c);
                String name = c.getValue("name").asString();
                curves.put(name, curve);
            });
        }

        Map<String, ModifierChain> modifierChains = new HashMap<>();
        if (data.getBlocks("modifier_chain") != null) {
            data.getBlocks("modifier_chain").forEach(m -> {
                ModifierChain modifierChain = new ModifierChain(m, curves);
                String name = m.getValue("name").asString();
                modifierChains.put(name, modifierChain);
            });
        }

        customSounds = new ArrayList<>();
        if (data.getBlocks("loop") != null) {
            data.getBlocks("loop").forEach(l -> {
                SoundFile soundFile = soundFiles.get(l.getValue("sound").asString());
                ModifierChain modifierChain = modifierChains.get(l.getValue("modifier_chain").asString());

                StockSound def = new LoopedSound(l, soundFile, modifierChain);
                customSounds.add(def);
            });
        }

        if (data.getBlocks("oneshot") != null) {
            data.getBlocks("oneshot").forEach(o -> {
                SoundFile soundFile = soundFiles.get(o.getValue("sound").asString());

                StockSound def = new OneShotSounds(o, soundFile);
                customSounds.add(def);
            });
        }
    }

    public List<ModelComponent> getComponents(ModelComponentType name) {
        if (!renderComponents.containsKey(name)) {
            return null;
        }
        return renderComponents.get(name);
    }

    public Vec3d calculateCorrectedMovement(EntityRollingStock stock, Gauge gauge, Vec3d passengerOffset, Vec3d movement) {
        if (movement.length() == 0) {
            return movement;
        }

        double scale = gauge.scale();
        // Flip Cords from game (-Z forward) to model (-X forward)
        Vec3d flippedOffset = passengerOffset.rotateYaw(-90);
        Vec3d flippedMovement = movement.rotateYaw(-90);
        Vec3d flippedTarget = flippedOffset.add(flippedMovement);

        // Try to slide along closed doors
        Vec3d doorTangent;
        if ((doorTangent = getCollidingDoorTangent(stock, gauge, flippedOffset, flippedTarget)) != null) {
            doorTangent = doorTangent.rotateYaw(90);
            double proj = movement.dotProduct(doorTangent);
            return doorTangent.scale(proj);
        }

        if (navMesh.isPointOnFloor(flippedTarget, scale)) {
            return movement;
        }

        //Try to slide along the edge (if present)
        Vec3d clamped = navMesh.closestBoundaryPoint(flippedTarget, scale);
        if (clamped == null) {
            return movement;
        }
        //Flip back
        return clamped.subtract(flippedOffset).rotateYaw(90);
    }

    //Trying to query closed doors we're colliding and get their tangent to restrict moving
    private Vec3d getCollidingDoorTangent(EntityRollingStock stock, Gauge gauge, Vec3d start, Vec3d end) {
        // Maybe filter by nearest door?
        List<Door<?>> doors = getModel().getDoors().stream()
                                        .filter(d -> d.type == Door.Types.CONNECTING || d.type == Door.Types.INTERNAL)
                                        .filter(d -> !d.isOpen(stock)).collect(Collectors.toUnmodifiableList());

        Optional<Vec3d> intersects = Optional.empty();
        Door<?> intersectingDoor = null;

        for (Door<?> door : doors) {
            IBoundingBox box = IBoundingBox.from(
                    door.part.min.scale(gauge.scale()),
                    door.part.max.scale(gauge.scale())
            );
            intersects = box.intersectsSegment(start.add(0, 1, 0), end.add(0, 1, 0));
            if (intersects.isPresent()) {
                intersectingDoor = door;
                break;
            }
        }

        if (intersects.isPresent()) {
            Vec3d p1 = intersectingDoor.part.min.scale(gauge.scale());
            Vec3d p2 = intersectingDoor.part.max.scale(gauge.scale());

            p2 = new Vec3d(p2.x, p1.y, p2.z);

            return p2.subtract(p1).normalize();
        }

        return null;
    }

    public Vec3d correctPassengerBounds(Gauge gauge, Vec3d passengerOffset, boolean shouldSit, boolean isNewlyMounted) {
        // Flip coords
        passengerOffset = passengerOffset.rotateYaw(-90);

        float searchRange = isNewlyMounted ? Float.POSITIVE_INFINITY : NavMesh.RANGE * (float) gauge.scale();
        IBoundingBox rayBox = IBoundingBox.from(
                passengerOffset.subtract(searchRange, searchRange, searchRange),
                passengerOffset.add(searchRange, searchRange, searchRange)
        );
        List<Face> nearby = new ArrayList<>();
        navMesh.queryBVH(navMesh.root, rayBox, nearby, gauge.scale());
        if (nearby.isEmpty()) {
            return passengerOffset.rotateYaw(90);
        }

        // If a player is already in bounds, we want to find the highest result, otherwise the nearest result
        Vec3d highest = null;
        double highestY = Double.NEGATIVE_INFINITY;
        Vec3d nearest = null;
        double nearestDistSq = Double.MAX_VALUE;

        for (Face face : nearby) {
            Vec3d p0 = face.vertex0.pos;
            Vec3d p1 = face.vertex1.pos;
            Vec3d p2 = face.vertex2.pos;

            Vec3d pointOnTri = MathUtil.closestPointOnTriangle(passengerOffset, p0, p1, p2);

            // For newly mounted players we always want the nearest result
            if (!isNewlyMounted && MathUtil.pointInTriangleXZ(passengerOffset, p0, p1, p2)) {
                Double h = MathUtil.heightAtXZ(passengerOffset, p0, p1, p2);
                if (h != null) {
                    if (h > highestY && h - passengerOffset.y <= searchRange) {
                        highestY = h;
                        highest = new Vec3d(passengerOffset.x, h, passengerOffset.z);
                    }
                    continue;
                }
                // (Near-)Vertical face that still has an XZ footprint: fall through to nearest
            }

            //Not directly within horizontal bounds, keep the nearest fallback
            //Use normal Y for mounting, and 0 for internal moving (mostly going across stairs)
            double distSq = passengerOffset
                    .distanceToSquared(new Vec3d(pointOnTri.x, isNewlyMounted ? pointOnTri.y : 0, pointOnTri.z));
            if (distSq < nearestDistSq) {
                nearestDistSq = distSq;
                nearest = pointOnTri;
            }
        }

        Vec3d closestPoint = highest != null ? highest : nearest;
        if (closestPoint == null) {
            closestPoint = passengerOffset;
        }
        // Flip coords back
        return closestPoint.rotateYaw(90);
    }

    public boolean isAtFront(Gauge gauge, Vec3d pos) {
        return pos.z >= (this.passengerCompartmentLength - this.passengerCenter.x) * gauge.scale();
    }

    public boolean isAtRear(Gauge gauge, Vec3d pos) {
        return pos.z <= (-this.passengerCompartmentLength - this.passengerCenter.x) * gauge.scale();
    }

    public List<ItemComponentType> getItemComponents() {
        return itemComponents;
    }

    public float getBogeyFront(Gauge gauge) {
        return (float) gauge.scale() * this.bogeyFront;
    }

    public float getBogeyRear(Gauge gauge) {
        return (float) gauge.scale() * this.bogeyRear;
    }

    public double getCouplerPosition(CouplerType coupler, Gauge gauge) {
        switch (coupler) {
            default:
            case FRONT:
                return gauge.scale() * (this.frontBounds + couplerOffsetFront);
            case BACK:
                return gauge.scale() * (this.rearBounds + couplerOffsetRear);
        }
    }

    public double getCouplerSlack(CouplerType coupler, Gauge gauge) {
        if (!Config.ImmersionConfig.slackEnabled) {
            return 0;
        }
        switch (coupler) {
            default:
            case FRONT:
                return gauge.scale() * (this.couplerSlackFront);
            case BACK:
                return gauge.scale() * (this.couplerSlackRear);
        }
    }

    public boolean hasIndependentBrake() {
        return hasIndependentBrake;
    }

    public boolean hasHandBrake() {
        return hasHandBrake;
    }

    public boolean hasPressureBrake() {
        return hasPressureBrake;
    }
    
    public boolean hasEpBrake() {
        return hasEpBrake;
    }
    
    public boolean hasSingleRealseBrake() {
        return hasSingleReleaseBrake;
    }

    private static class HeightMapData {
        final int xRes;
        final int zRes;
        final List<ModelComponent> components;
        final float[] data;

        HeightMapData(EntityRollingStockDefinition def) {
            ImmersiveRailroading.info("Generating heightmap %s", def.defID);

            double ratio = 8;
            int precision = (int) Math.ceil(def.heightBounds * 4);

            xRes = (int) Math.ceil((def.frontBounds + def.rearBounds) * ratio);
            zRes = (int) Math.ceil(def.widthBounds * ratio);
            components = def.renderComponents.values().stream()
                    .flatMap(Collection::stream)
                    .filter(rc -> rc.type.collisionsEnabled)
                    .collect(Collectors.toList());
            data = new float[components.size() * xRes * zRes];

            FaceAccessor accessor = def.stockModel.model.getFaceAccessor();

            for (int i = 0; i < components.size(); i++) {
                ModelComponent rc = components.get(i);
                int idx = i * xRes * zRes;
                for (String group : rc.modelIDs) {
                    FaceAccessor grouped = accessor.ofGroup(group);

                    for (FaceAccessor face : grouped) {
                        Path2D path = new Path2D.Float();
                        float faceHeight = 0;

                        double v0x = (face.v0.x() + def.frontBounds) * ratio;
                        double v0z = (face.v0.z() + def.widthBounds / 2) * ratio;
                        double v1x = (face.v1.x() + def.frontBounds) * ratio;
                        double v1z = (face.v1.z() + def.widthBounds / 2) * ratio;
                        double v2x = (face.v2.x() + def.frontBounds) * ratio;
                        double v2z = (face.v2.z() + def.widthBounds / 2) * ratio;

                        path.moveTo(v0x, v0z);
                        path.lineTo(v1x, v1z);
                        path.lineTo(v2x, v2z);

                        faceHeight = faceHeight + (face.v0.y() + face.v1.y() + face.v2.y()) / 3;

                        Rectangle2D bounds = path.getBounds2D();
                        if (bounds.getWidth() * bounds.getHeight() < 1) {
                            continue;
                        }
                        for (int x = 0; x < xRes; x++) {
                            for (int z = 0; z < zRes; z++) {
                                float relX = ((xRes - 1) - x);
                                float relZ = z;
                                if (bounds.contains(relX, relZ) && path.contains(relX, relZ)) {
                                    float relHeight = faceHeight / (float) def.heightBounds;
                                    relHeight = ((int) Math.ceil(relHeight * precision)) / (float) precision;
                                    data[idx + x * zRes + z] = Math.max(data[idx + x * zRes + z], relHeight);
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private Function<EntityBuildableRollingStock, float[][]> initHeightmap() {
        String key = String.format(
                "%s-%s-%s-%s-%s-%s",
                stockModel.model.hash, frontBounds, rearBounds, widthBounds, heightBounds, renderComponents.size());
        try {
            ResourceCache<HeightMapData> cache = new ResourceCache<>(
                    new Identifier(modelLoc.getDomain(), modelLoc.getPath() + "_heightmap_" + key.hashCode()),
                    provider -> new HeightMapData(this)
            );
            Supplier<GenericByteBuffer> data = cache.getResource("data.bin", builder -> new GenericByteBuffer(builder.data));
            Supplier<GenericByteBuffer> meta = cache.getResource("meta.nbt", builder -> {
                try {
                    return new GenericByteBuffer(new TagCompound()
                            .setInteger("xRes", builder.xRes)
                            .setInteger("zRes", builder.zRes)
                            .setList("components", builder.components, v -> new TagCompound().setString("key", v.key))
                            .toBytes()
                    );
                } catch (IOException e) {
                    throw new RuntimeException(e);
                }
            });
            cache.close();

            return (stock) -> {
                try {
                    float[] raw = data.get().floats();
                    TagCompound tc = new TagCompound(meta.get().bytes());

                    int xRes = tc.getInteger("xRes");
                    int zRes = tc.getInteger("zRes");
                    List<String> componentKeys = tc.getList("components", v -> v.getString("key"));

                    float[][] heightMap = new float[xRes][zRes];

                    List<ModelComponentType> availComponents = new ArrayList<>();
                    for (ItemComponentType item : stock.getItemComponents()) {
                        availComponents.addAll(item.render);
                    }

                    for (List<ModelComponent> rcl : this.renderComponents.values()) {
                        for (ModelComponent rc : rcl) {
                            if (!rc.type.collisionsEnabled) {
                                continue;
                            }

                            if (availComponents.contains(rc.type)) {
                                availComponents.remove(rc.type);
                            } else if (rc.type == ModelComponentType.REMAINING && stock.isBuilt()) {
                                //pass
                            } else {
                                continue;
                            }

                            int idx = componentKeys.indexOf(rc.key) * xRes * zRes;
                            if (idx < 0) {
                                // Code changed, we should probably invalidate this cache key...
                                continue;
                            }
                            for (int x = 0; x < xRes; x++) {
                                for (int z = 0; z < zRes; z++) {
                                    heightMap[x][z] = Math.max(heightMap[x][z], raw[idx + x * zRes + z]);
                                }
                            }
                        }
                    }

                    return heightMap;
                } catch (IOException e) {
                    throw new RuntimeException(e);
                }
            };
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    public float[][] createHeightMap(EntityBuildableRollingStock stock) {
        return heightmap.apply(stock);
    }

    public RealBB getBounds(float yaw, Gauge gauge) {
        return new RealBB(gauge.scale() * frontBounds, gauge.scale() * -rearBounds, gauge.scale() * widthBounds,
                gauge.scale() * heightBounds, yaw);
    }

    public String name() {
        String[] sp = this.defID.replaceAll(".json", "").split("/");
        String localStr = String.format("%s:entity.%s.%s", ImmersiveRailroading.MODID, sp[sp.length - 2], sp[sp.length - 1]);
        String transStr = TextUtil.translate(localStr);
        return !localStr.equals(transStr) ? transStr : name;
    }

    public List<String> getTooltip(Gauge gauge) {
        List<String> tips = new ArrayList<>();
        tips.add(GuiText.WEIGHT_TOOLTIP.toString(this.getWeight(gauge)));
        tips.add(GuiText.MODELER_TOOLTIP.toString(modelerName));
        tips.add(GuiText.PACK_TOOLTIP.toString(packName));
        if (!tags.isEmpty()) {
            String tag = String.join(",", tags);
            tips.add(GuiText.TAG_TOOLTIP.toString(tag));
        }
        return tips;
    }

    protected StockModel<?, ?> createModel() throws Exception {
        return new StockModel<>(this);
    }
    public StockModel<?, ?> getModel() {
        return this.stockModel;
    }

    /**
     * @return Stock Weight in Kg
     */
    public int getWeight(Gauge gauge) {
        return (int) Math.ceil(gauge.scale() * this.weight);
    }

    public double getHeight(Gauge gauge) {
        return gauge.scale() * this.heightBounds;
    }

    public double getWidth(Gauge gauge) {
        return gauge.scale() * this.widthBounds;
    }

    public double getLength(Gauge gauge) {
        return gauge.scale() * this.frontBounds + this.rearBounds;
    }

    public int getMaxPassengers() {
        return this.maxPassengers;
    }

    public boolean acceptsPassengers() {
        return false;
    }

    public boolean acceptsLivestock() {
        return false;
    }

    static class TagMapper implements cam72cam.mod.serialization.TagMapper<EntityRollingStockDefinition> {
        @Override
        public TagAccessor<EntityRollingStockDefinition> apply(Class<EntityRollingStockDefinition> type, String fieldName, TagField tag) {
            return new TagAccessor<>(
                    (d, o) -> d.setString(fieldName, o == null ? null : o.defID),
                    d -> DefinitionManager.getDefinition(d.getString(fieldName))
            );
        }
    }

    public ValveGearConfig getValveGear() {
        return valveGear;
    }

    public LightDefinition getLight(String name) {
        return lights.get(name);
    }
    public ControlSoundsDefinition getControlSound(String name) {
        return controlSounds.get(name);
    }

    public float interiorLightLevel() {
        return interiorLightLevel;
    }

    public boolean isLinearBrakeControl() {
        return isLinearBrakeControl;
    }

    protected GuiBuilder getDefaultOverlay(DataBlock data) throws IOException {
        return hasIndependentBrake() || hasHandBrake() ? GuiBuilder.parse(new Identifier(ImmersiveRailroading.MODID, "gui/default/independent.caml")) : null;
    }

    public GuiBuilder getOverlay() {
        return overlay;
    }

    public List<String> getExtraTooltipInfo() {
        return extraTooltipInfo;
    }

    public Identifier getSmokeParticle() {
        if (smokeParticleTextures.size() == 1) {
            //Fast fallback
            return smokeParticleTextures.getFirst();
        }
        int i = ImmersiveRailroading.RANDOM.nextInt(smokeParticleTextures.size());
        return smokeParticleTextures.get(i);
    }

    public Identifier getSteamParticle() {
        if (steamParticleTextures.size() == 1) {
            //Fast fallback
            return steamParticleTextures.getFirst();
        }
        int i = ImmersiveRailroading.RANDOM.nextInt(steamParticleTextures.size());
        return steamParticleTextures.get(i);
    }

    public double getSwayMultiplier() {
        return swayMultiplier;
    }

    public double getTiltMultiplier() {
        return tiltMultiplier;
    }

    public float getBrakeShoeFriction() {
        return brakeCoefficient;
    }
    
    public int getSnowLayers() {
        return snowLayers;
    }
    
    public float getHandBrakeCoefficient() {
        return handBrakeCoefficient;
    }

    public String getName() {
        return name;
    }
    
    public PhysicalMaterials getBrakeMaterials() {
        return brakeMaterials;
    }
    
    public int getMagnetBrakeNewton() {
        return magneticTrackBrake;
    }
    
    public int getSpeedBrakeSqueal() {
        return speedBrakeSqueal;
    }
    
    public float getCurveCoefficient() {
        return curveResistanceCoefficient;
    }
    
    public float getDragCoefficient() {
        return dragCoefficient;
    }
}
