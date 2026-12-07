package cam72cam.immersiverailroading.lua;

import cam72cam.immersiverailroading.font.Font;
import cam72cam.immersiverailroading.font.FontManager;
import cam72cam.mod.resource.Identifier;
import de.poizzy.luaj.LuaValue;
import de.poizzy.luaj.annotations.LuaField;
import de.poizzy.luaj.annotations.LuaFunction;
import de.poizzy.luaj.lib.LuaClass;
import de.poizzy.luaj.lib.jse.CoerceJavaToLua;

import static de.poizzy.luaj.LuaValue.valueOf;

public class FontModule implements LuaClass {
    @LuaField
    public static final String TYPE = "font";
    @LuaField
    public String key;
    private Font font;

    @Override
    public String name() {
        return TYPE;
    }

    @LuaFunction
    public static LuaValue getLoadedFonts() {
        return CoerceJavaToLua.coerce(FontManager.getLoadedFonts().stream().map(Identifier::toString).toList());
    }

    @Override
    public void constructor(LuaValue font) {
        this.font = FontManager.getFontOrDefault(new Identifier(font.checkjstring()));
        this.key = font.tojstring();
    }

    @Override
    public LuaClass createInstance() {
        return new FontModule();
    }

    @LuaFunction
    public LuaValue getCharWidthPx(LuaValue character) {
        char c = character.tochar();
        return valueOf(font.getCharWidthPx(c));
    }

    @LuaFunction
    public LuaValue getCharHeightPx(LuaValue character) {
        char c = character.tochar();
        return valueOf(font.getCharHeightPx(c));
    }
}
