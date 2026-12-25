package cam72cam.immersiverailroading.render.rail;

import cam72cam.mod.util.collection.ExpireableMap;
import cam72cam.immersiverailroading.track.TrackBase;
import cam72cam.immersiverailroading.util.RailInfo;
import cam72cam.mod.math.Vec3i;
import cam72cam.mod.render.opengl.DirectDraw;
import cam72cam.mod.render.opengl.RenderState;
import cam72cam.mod.render.opengl.Texture;
import cam72cam.mod.world.World;

import java.util.List;

public class RailBaseOverlayRender {
	private record CacheKey(World world, Vec3i origin, RailRender.PlacementKey placement) {}
	private static final ExpireableMap<CacheKey, DirectDraw> cache = new ExpireableMap<>(1, false);

	private static DirectDraw doDraw(List<TrackBase> tracks, World world, Vec3i origin) {
		DirectDraw draw = new DirectDraw();

		for (TrackBase base : tracks) {
			// Render tracks are built at zero, with their sub-builders' offsets intact.
			Vec3i localPos = base.getPos();
			if (!base.canPlaceTrack(world, origin.add(localPos))) {
				double width = 1.002;
				double height = base.getBedHeight() + 0.2f;
				double x = localPos.x + -0.001;
				double y = localPos.y;
				double z = localPos.z + 0.001 + 1;

				// front
				draw.vertex(x + 0.0f, y + 0.0f, z + 0.0f);
				draw.vertex(x + width, y + 0.0f, z + 0.0f);
				draw.vertex(x + width, y + height, z + 0.0f);
				draw.vertex(x + 0.0f, y + height, z + 0.0f);
				// back
				draw.vertex(x + 0.0f, y + height, z + -width);
				draw.vertex(x + width, y + height, z + -width);
				draw.vertex(x + width, y + 0.0f, z + -width);
				draw.vertex(x + 0.0f, y + 0.0f, z + -width);
				// right
				draw.vertex(x + width, y + 0.0f, z + 0.0f);
				draw.vertex(x + width, y + 0.0f, z + -width);
				draw.vertex(x + width, y + height, z + -width);
				draw.vertex(x + width, y + height, z + 0.0f);
				// left
				draw.vertex(x + 0.0f, y + height, z + 0.0f);
				draw.vertex(x + 0.0f, y + height, z + -width);
				draw.vertex(x + 0.0f, y + 0.0f, z + -width);
				draw.vertex(x + 0.0f, y + 0.0f, z + 0.0f);
				// top
				draw.vertex(x + 0.0f, y + height, z + 0.0f);
				draw.vertex(x + width, y + height, z + 0.0f);
				draw.vertex(x + width, y + height, z + -width);
				draw.vertex(x + 0.0f, y + height, z + -width);
				// bottom
				draw.vertex(x + 0.0f, y + 0.0f, z + 0.0f);
				draw.vertex(x + width, y + 0.0f, z + 0.0f);
				draw.vertex(x + width, y + 0.0f, z + -width);
				draw.vertex(x + 0.0f, y + 0.0f, z + -width);
			}
		}
		return draw;
	}

	public static void draw(RailInfo info, List<TrackBase> tracks, World world, Vec3i origin, RenderState state) {
		CacheKey key = new CacheKey(world, origin, new RailRender.PlacementKey(info));
		DirectDraw draw = cache.get(key);
		if (draw == null) {
			draw = doDraw(tracks, world, origin);
			cache.put(key, draw);
		}
		state.texture(Texture.NO_TEXTURE);
		state.color(1, 0, 0, 1);
		draw.draw(state);
	}
}
