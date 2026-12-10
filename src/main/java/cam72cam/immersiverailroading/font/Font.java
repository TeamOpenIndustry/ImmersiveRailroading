package cam72cam.immersiverailroading.font;

import cam72cam.mod.model.obj.Vec2f;
import cam72cam.mod.resource.Identifier;

import java.util.Map;

public class Font {
    public static class Glyph {
        int x;
        int y;
        int width;
        int height;
    }

    public Identifier key;
    public Map<Character, Glyph> glyphs;
    public int atlasHeight;
    public int atlasWidth;

    protected Font(Identifier key, Map<Character, Glyph> glyphs, int atlasHeight, int atlasWidth) {
        this.key = key;
        this.glyphs = glyphs;
        this.atlasWidth = atlasWidth;
        this.atlasHeight = atlasHeight;
    }

    public int getCharWidthPx(char c) {
        Glyph g = getGlyphOrDefault(c);
        return g.width;
    }

    public int getCharHeightPx(char c) {
        Glyph g = getGlyphOrDefault(c);
        return g.height;
    }

    public Vec2f getUVTop(char c) {
        Glyph glyph = getGlyphOrDefault(c);
        Vec2f uv = getUV(glyph);
        return new Vec2f(uv.x / atlasWidth, uv.y / atlasHeight);
    }

    public Vec2f getUVBottom(char c) {
        Glyph glyph = getGlyphOrDefault(c);
        Vec2f uv = getUV(glyph);
        return new Vec2f((uv.x + glyph.width) / atlasWidth, (uv.y + glyph.height) / atlasHeight);
    }

    private Glyph getGlyphOrDefault(char c) {
        Glyph g = glyphs.getOrDefault(c, glyphs.get(' '));
        if (g == null) {
            g = glyphs.values().iterator().next();
        }
        return g;
    }

    private Vec2f getUV(Glyph g) {
        FontManager.Region region = FontManager.getRegion(key);

        int x = region.transformX(g.x);
        int y = region.transformY(g.y);

        return new Vec2f(x, y);
    }
}
