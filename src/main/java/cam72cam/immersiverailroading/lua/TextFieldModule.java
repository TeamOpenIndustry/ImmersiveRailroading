package cam72cam.immersiverailroading.lua;

import cam72cam.immersiverailroading.entity.EntityRollingStock;
import cam72cam.immersiverailroading.library.TextFieldConfig;
import de.poizzy.luaj.LuaTable;
import de.poizzy.luaj.LuaValue;
import de.poizzy.luaj.Varargs;
import de.poizzy.luaj.annotations.LuaFunction;
import de.poizzy.luaj.function.VarArgFunction;
import de.poizzy.luaj.lib.LuaClass;
import de.poizzy.luaj.lib.LuaModule;

public class TextFieldModule implements LuaModule {
    private final EntityRollingStock stock;
    public VarArgFunction newEditor;

    public TextFieldModule(EntityRollingStock stock) {
        this.stock = stock;
    }

    @Override
    public String name() {
        return "textfield";
    }

    public LuaValue get(LuaValue name) {
        return LuaValue.NIL;
    }

    public class TextFieldEditor implements LuaClass {
        TextFieldConfig.State state;

        @Override
        public String name() {
            return "_G";
        }

        @Override
        public void constructor(VarArgFunction newInstance, Varargs args) {
            TextFieldModule.this.newEditor = newInstance;

            if (args.narg() > 1) {
                return;
            }

            String name = args.arg1().tojstring();

            state = stock.textfieldData.get(name);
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
        public LuaValue setAlign(LuaValue self, LuaValue algin) {
            state.setAlign(TextFieldConfig.Align.valueOf(algin.checkjstring().toUpperCase()));
            return self;
        }

        @LuaFunction
        public LuaValue setVerticalAlign(LuaValue self, LuaValue verticalAlign) {
            state.setVerticalAlign(TextFieldConfig.VerticalAlign.valueOf(verticalAlign.checkjstring().toUpperCase()));
            return self;
        }
    }
}
