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



	public static void renderPreview(RailInfo info, Vec3d originPlacementPos, boolean isMulti, World world, Vec3i pos, boolean renderOverlay, RenderState state) {
		state.lighting(false);

		RailRender renderer = get(info);

		RenderState railRenderState = state.clone();
		RenderState overlayState = renderOverlay ? state.clone() : null;
		Vec3d off = info.placementInfo.placementPosition;

		// just added by test result... why?
		if(originPlacementPos != null) {
			railRenderState.translate(0, -originPlacementPos.y, 0);
			if(originPlacementPos.y == 0 && !isMulti) {
				state.translate(0, -1, 0);
			}
			if(!isMulti && (info.placementInfo.placementPosition.x != info.customInfo.placementPosition.x ||
					info.placementInfo.placementPosition.z != info.customInfo.placementPosition.z)) {
				state.translate(0, 1, 0);
			}
			if(isMulti) state.translate(0, -originPlacementPos.y, 0);
			if(info.settings.type == TrackItems.TURNTABLE) railRenderState.translate(0, -1, 0);
		}
		if(info.settings.type == TrackItems.TURNTABLE) railRenderState.translate(0, -info.placementInfo.placementPosition.y, 0);

		MinecraftClient.startProfiler("rail");
		renderer.renderRailModel(railRenderState);
		MinecraftClient.endProfiler();

		if (renderOverlay) {
			state.translate(-off.x, -off.y, -off.z);

			MinecraftClient.startProfiler("base");
			renderer.renderRailBase(state);
			MinecraftClient.endProfiler();

			MinecraftClient.startProfiler("overlay");
			double previewY = originPlacementPos == null ? 0 : originPlacementPos.y;
			overlayState.translate(-off.x, -off.y - previewY, -off.z);
			renderer.renderRailMissing(world, pos, overlayState);
			MinecraftClient.endProfiler();
		}
	}
}
