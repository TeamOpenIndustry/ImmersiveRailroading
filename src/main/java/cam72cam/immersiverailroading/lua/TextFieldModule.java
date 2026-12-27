package cam72cam.immersiverailroading.lua;

import cam72cam.immersiverailroading.entity.EntityCoupleableRollingStock;
import cam72cam.immersiverailroading.entity.EntityRollingStock;
import cam72cam.immersiverailroading.library.TextFieldConfig;
import cam72cam.mod.resource.Identifier;
import de.poizzy.luaj.LuaTable;
import de.poizzy.luaj.LuaValue;
import de.poizzy.luaj.annotations.LuaField;
import de.poizzy.luaj.annotations.LuaFunction;
import de.poizzy.luaj.lib.LuaClass;
import de.poizzy.luaj.lib.jse.CoerceJavaToLua;

public class TextFieldModule implements LuaClass {
    @LuaField
    public static final String TYPE = "text_field";
    private final EntityRollingStock stock;
    @LuaField
    public String name;
    private TextFieldConfig.State state;
    private TextFieldConfig.Definition definition;

    public TextFieldModule(EntityRollingStock stock) {
        this.stock = stock;
    }

    @Override
    public void constructor(LuaValue name) {
        this.name = name.tojstring();

        state = stock.textfieldData.get(this.name);
        definition = stock.getDefinition().textFieldConfig.get(this.name).getDefinition();
    }

    @Override
    public LuaClass createInstance() {
        return new TextFieldModule(stock);
    }

    @LuaFunction
    public LuaValue setColor(LuaValue self, LuaValue color) {
        state.setColor(color.checkjstring());
        return self;
    }

    @LuaFunction
    public LuaValue setText(LuaValue self, LuaValue color) {
        state.setText(color.checkjstring());
        return self;
    }

    @LuaFunction
    public LuaValue setAlign(LuaValue self, LuaValue align) {
        state.setAlign(TextFieldConfig.Align.valueOf(align.checkjstring().toUpperCase()));
        return self;
    }

    @LuaFunction
    public LuaValue setVerticalAlign(LuaValue self, LuaValue verticalAlign) {
        state.setVerticalAlign(TextFieldConfig.VerticalAlign.valueOf(verticalAlign.checkjstring().toUpperCase()));
        return self;
    }

    @LuaFunction
    public LuaValue setFont(LuaValue self, LuaValue font) {
        state.setFont(new Identifier(font.checkjstring()));
        return self;
    }

    @LuaFunction
    public LuaValue setGap(LuaValue self, LuaValue gap) {
        state.setGap(gap.checkint());
        return self;
    }

    @LuaFunction
    public LuaValue setOffset(LuaValue self, LuaValue offset) {
        state.setOffset(offset.checkint());
        return self;
    }

    @LuaFunction
    public LuaValue setScale(LuaValue self, LuaValue scale) {
        state.setScale((float) scale.checkdouble());
        return self;
    }

    @LuaFunction
    public LuaValue update(LuaValue self) {
        stock.updateTextField(name, state);
        return LuaValue.NIL;
    }

    @LuaFunction
    public LuaValue getDefinition(LuaValue self) {
        LuaTable table = LuaValue.tableOf();

        table.set("object", definition.object);
        table.set("resX", definition.resolutionX);
        table.set("resY", definition.resolutionY);
        table.set("linked", CoerceJavaToLua.coerce(definition.linked));
        table.set("fullbright", LuaValue.valueOf(definition.fullbright));
        table.set("global", LuaValue.valueOf(definition.global));
        table.set("selectable", LuaValue.valueOf(definition.selectable));
        table.set("availableFonts", CoerceJavaToLua.coerce(definition.availableFonts.stream().map(Identifier::toString).toList()));

        return table;
    }

    @LuaFunction
    public LuaValue getState(LuaValue self) {
        LuaTable table = LuaValue.tableOf();

        table.set("color", state.color);
        table.set("text", state.text);
        table.set("align", state.align.toString());
        table.set("verticalAlign", state.verticalAlign.toString());
        table.set("font", state.font.toString());
        table.set("gap", state.gap);
        table.set("offset", state.offset);
        table.set("scale", state.scale);

        return table;
    }

    @Override
    public String name() {
        return TYPE;
    }
}
