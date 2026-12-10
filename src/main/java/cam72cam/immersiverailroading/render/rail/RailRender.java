package cam72cam.immersiverailroading.render.rail;

import cam72cam.immersiverailroading.library.TrackItems;
import cam72cam.mod.util.collection.ExpireableMap;
import cam72cam.immersiverailroading.track.VecYPR;
import cam72cam.immersiverailroading.track.BuilderBase;
import cam72cam.immersiverailroading.track.TrackBase;
import cam72cam.immersiverailroading.util.RailInfo;
import cam72cam.mod.MinecraftClient;
import cam72cam.mod.math.Vec3d;
import cam72cam.mod.math.Vec3i;
import cam72cam.mod.render.opengl.RenderState;
import cam72cam.mod.world.World;

import java.util.List;
import java.util.concurrent.*;

public class RailRender {
	record PlacementKey(String id, Vec3d near, boolean hasBedFill) {
		PlacementKey(RailInfo info) {
			this(info.uniqueID, info.placementInfo.placementPosition, !info.settings.railBedFill.isEmpty());
		}
	}

	private static final ExpireableMap<PlacementKey, RailRender> cache = new ExpireableMap<>();

	private static final ExecutorService pool = new ThreadPoolExecutor(0, Runtime.getRuntime().availableProcessors(),
			5L, TimeUnit.SECONDS,
			new LinkedBlockingQueue<>(),
			runnable -> {
				Thread thread = new Thread(runnable);
				thread.setName("IR-TrackLoader");
				thread.setPriority(Thread.MIN_PRIORITY);
				return thread;
			});


	private final RailInfo info;
	private boolean isLoaded;
	private boolean isLoading;
	private List<VecYPR> renderData;
	private List<TrackBase> tracks;

	private RailRender(RailInfo info) {
		this.info = info;
		this.isLoaded = false;
	}

	private void startLoad() {
		if (!isLoading) {
			isLoading = true;
			pool.submit(this::load);
		}
	}

	public void load() {
		// This may have some thread safety problems client side...
		// Might need to add synchronization inside the builders
		BuilderBase builder = info.getBuilder(MinecraftClient.getPlayer().getWorld());
		renderData = builder.getRenderData();
		tracks = builder.getTracksForRender();
		isLoaded = true;
		isLoading = false;
	}
	public void renderRailModel(RenderState state) {
		if (info.settings.type.isTable()) {
			load();
		}

		if (!isLoaded) {
			startLoad();
		} else {
			RailBuilderRender.renderRailBuilder(info, renderData, state);
		}
	}

	public void renderRailBase(RenderState state) {
		if (!isLoaded) {
			startLoad();
		} else {
			RailBaseRender.draw(info, tracks, state);
		}

	}

	public void renderRailMissing(World world, Vec3i pos, RenderState state) {
		if (!isLoaded) {
			startLoad();
		} else {
			RailBaseOverlayRender.draw(info, tracks, world, pos, state);
		}
	}

	public static RailRender get(RailInfo info) {
		PlacementKey key = new PlacementKey(info);
		RailRender cached = cache.get(key);
		if (cached == null) {
			cached = new RailRender(info);
			cache.put(key, cached);
		}
		return cached;
	}



	// The input state is positioned at the builder's block origin.
	public static void renderPreview(RailInfo info, World world, Vec3i pos, RenderState state, Double previewHitY) {
		state.lighting(false);

		RailRender renderer = get(info);
		TrackItems type = info.settings.type;
		Vec3d near = info.placementInfo.placementPosition;

		RenderState railState = state.clone();
		if (type == TrackItems.TURNTABLE) {
			railState.translate(near.x, previewHitY == null ? 0 : -1, near.z);
		} else {
			railState.translate(near);
		}

		MinecraftClient.startProfiler("rail");
		renderer.renderRailModel(railState);
		MinecraftClient.endProfiler();

		RenderState bedState = state;
		// Preserve the preview block offsets for tables and crossings.
		if (previewHitY != null && (type.isTable() || type == TrackItems.CROSSING)) {
			double bedY = previewHitY == 0 ? -1 : previewHitY;
			Vec3d far = info.customInfo.placementPosition;
			if (near.x != far.x || near.z != far.z) {
				bedY++;
			}
			bedState = state.clone().translate(0, bedY, 0);
		}

		MinecraftClient.startProfiler("base");
		renderer.renderRailBase(bedState);
		MinecraftClient.endProfiler();

		MinecraftClient.startProfiler("overlay");
		renderer.renderRailMissing(world, pos, state.clone());
		MinecraftClient.endProfiler();
	}
}
