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
	// The model ID describes the curve, not its position within the builder's block grid.
	public record PlacementKey(String id, Vec3d near, boolean hasBedFill) {
		public PlacementKey(RailInfo info) {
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
	// Publish the model and placement data together to the render thread.
	private volatile boolean isLoaded;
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

	// The caller supplies the builder's block origin. Only the rail model is relative
	// to the precise start point; the bed and placement checks already use block offsets.
	public static void renderPreview(RailInfo info, World world, Vec3i origin, RenderState state, Double previewHitY) {
		state.lighting(false);
		RailRender renderer = get(info);

		MinecraftClient.startProfiler("rail");
		renderer.renderRailModel(state.clone().translate(info.placementInfo.placementPosition));
		MinecraftClient.endProfiler();

		RenderState bedState = state.clone();
		// Preserve the legacy preview block offsets for crossings.
		if (previewHitY != null && info.settings.type == TrackItems.CROSSING) {
			double bedY = previewHitY == 0 ? -1 : previewHitY;
			Vec3d near = info.placementInfo.placementPosition;
			Vec3d far = info.customInfo.placementPosition;
			if (near.x != far.x || near.z != far.z) {
				bedY++;
			}
			bedState.translate(0, bedY, 0);
		}

		MinecraftClient.startProfiler("base");
		renderer.renderRailBase(bedState);
		MinecraftClient.endProfiler();

		MinecraftClient.startProfiler("overlay");
		renderer.renderRailMissing(world, origin, state.clone());
		MinecraftClient.endProfiler();
	}
}
