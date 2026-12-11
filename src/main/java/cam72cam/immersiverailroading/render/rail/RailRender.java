package cam72cam.immersiverailroading.render.rail;

import cam72cam.immersiverailroading.library.TrackItems;
import cam72cam.immersiverailroading.tile.TileRail;
import cam72cam.mod.util.collection.ExpireableMap;
import cam72cam.immersiverailroading.track.VecYPR;
import cam72cam.immersiverailroading.track.BuilderBase;
import cam72cam.immersiverailroading.track.SwitchRenderData;
import cam72cam.immersiverailroading.track.TrackBase;
import cam72cam.immersiverailroading.util.RailInfo;
import cam72cam.mod.MinecraftClient;
import cam72cam.mod.event.ClientEvents;
import cam72cam.mod.math.Vec3d;
import cam72cam.mod.math.Vec3i;
import cam72cam.mod.render.opengl.RenderState;
import cam72cam.mod.world.World;

import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.stream.IntStream;
import java.util.concurrent.*;

public class RailRender {
	record PlacementKey(String id, Vec3d near, boolean hasBedFill) {
		PlacementKey(RailInfo info) {
			this(info.uniqueID, info.placementInfo.placementPosition, !info.settings.railBedFill.isEmpty());
		}
	}

	private static final ExpireableMap<PlacementKey, RailRender> cache = new ExpireableMap<>();
	private static final ExpireableMap<PlacementKey, RailRender> splitSwitchCache = new ExpireableMap<>();
	private record PlacedSwitchKey(PlacementKey root, List<PlacementKey> branches, List<Vec3i> positions) {}
	private static final ExpireableMap<PlacedSwitchKey, CompletableFuture<SwitchAnimation.Plan>> placedSwitchCache =
			new ExpireableMap<>((key, future) -> {
				if (future.isCompletedExceptionally()) return;
				SwitchAnimation.Plan plan = future.getNow(null);
				if (plan != null) plan.free();
			});
	private static final Map<TileRail, SwitchAnimation> switchAnimations = new WeakHashMap<>();
	private static long switchAnimationTicks;

	static {
		// World time can be corrected by server packets while the points are moving.
		ClientEvents.TICK.subscribe(() -> {
			if (!MinecraftClient.isPaused()) switchAnimationTicks++;
		});
	}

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
	private final boolean allSections;
	private volatile boolean isLoaded;
	private boolean isLoading;
	private List<VecYPR> renderData;
	private List<SwitchRenderData> switchData;
	private List<TrackBase> tracks;

	private RailRender(RailInfo info, boolean allSections) {
		this.info = info;
		this.allSections = allSections;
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
		if (builder instanceof SwitchRenderData.Source source) {
			switchData = source.getSwitchRenderData(allSections);
		} else {
			renderData = builder.getRenderData();
		}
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
			if (switchData != null) {
				for (SwitchRenderData section : switchData) {
					Vec3d offset = section.origin().subtract(info.placementInfo.placementPosition);
					renderSwitchSection(section, state.clone().translate(offset));
				}
			} else {
				RailBuilderRender.renderRailBuilder(info, renderData, state);
			}
		}
	}

	private static void renderSwitchSection(SwitchRenderData section, RenderState state) {
		RailBuilderRender.renderRailBuilder(section.info(), section.pieces(), section.modelKey(), state);
	}

	public static List<SwitchRenderData> getSplitSwitchSections(RailInfo info) {
		RailRender render = get(info, true);
		if (render.isLoaded) return render.switchData;
		render.startLoad();
		return List.of();
	}

	public static void renderPlacedSwitch(TileRail rail, RenderState state, float partialTicks) {
		World world = rail.getWorld();
		RailInfo root = rail.info;
		List<RailInfo> branches = rail.subInfos;
		List<Vec3i> positions = rail.subInfoPos;
		Vec3i rootPos = rail.getPos();
		int count = branches == null || positions == null ? 0 : Math.min(branches.size(), positions.size());
		List<RailInfo> branchInfos = count == 0 ? List.of() : List.copyOf(branches.subList(0, count));
		List<Vec3i> offsets = IntStream.range(0, count).mapToObj(i -> positions.get(i).subtract(rootPos)).toList();
		PlacedSwitchKey key = new PlacedSwitchKey(switchPlacementKey(root),
				branchInfos.stream().map(RailRender::switchPlacementKey).toList(), offsets);
		CompletableFuture<SwitchAnimation.Plan> sections = placedSwitchCache.get(key);
		if (sections == null) {
			sections = CompletableFuture.supplyAsync(
					() -> new SwitchAnimation.Plan(SwitchRenderData.placedPoses(world, root, branchInfos, offsets)), pool);
			placedSwitchCache.put(key, sections);
		}
		SwitchAnimation.Plan plan = sections.getNow(null);
		if (plan == null) return;
		int target = SwitchRenderData.activeRoute(root.switchState, plan.poseCount);
		double tick = switchAnimationTicks + (double) partialTicks;
		SwitchAnimation animation = switchAnimations.get(rail);
		if (animation == null || !animation.uses(plan)) {
			animation = new SwitchAnimation(plan, target, tick);
			switchAnimations.put(rail, animation);
		}
		animation.draw(plan, state, target, tick);
	}

	private static PlacementKey switchPlacementKey(RailInfo info) {
		return new PlacementKey(info.geometryID, info.placementInfo.placementPosition, !info.settings.railBedFill.isEmpty());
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
		return get(info, false);
	}

	private static RailRender get(RailInfo info, boolean allSections) {
		ExpireableMap<PlacementKey, RailRender> lookup = allSections ? splitSwitchCache : cache;
		PlacementKey key = new PlacementKey(info);
		RailRender cached = lookup.get(key);
		if (cached == null) {
			cached = new RailRender(info, allSections);
			lookup.put(key, cached);
		}
		return cached;
	}



	// The input state is positioned at the builder's block origin.
	public static void renderPreview(RailInfo info, World world, Vec3i pos, RenderState state, Double previewHitY) {
		renderPreview(info, world, pos, state, previewHitY, null);
	}

	public static void renderPreview(RailInfo info, World world, Vec3i pos, RenderState state, Double previewHitY, SwitchRenderData section) {
		state.lighting(false);

		RailRender renderer = get(info);
		TrackItems type = info.settings.type;
		Vec3d near = info.placementInfo.placementPosition;

		RenderState railState = state.clone().translate(near);

		MinecraftClient.startProfiler("rail");
		if (section != null) {
			renderSwitchSection(section, railState);
		} else {
			renderer.renderRailModel(railState);
		}
		MinecraftClient.endProfiler();

		RenderState bedState = state;
		// Preserve the legacy preview block offsets for crossings.
		if (previewHitY != null && type == TrackItems.CROSSING) {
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
