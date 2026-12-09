package cam72cam.immersiverailroading.track.graph;

import cam72cam.immersiverailroading.Config;
import cam72cam.immersiverailroading.IRItems;
import cam72cam.immersiverailroading.ImmersiveRailroading;
import cam72cam.immersiverailroading.entity.EntityCoupleableRollingStock;
import cam72cam.immersiverailroading.items.ItemTrackCircuitMarker;
import cam72cam.immersiverailroading.library.Gauge;
import cam72cam.immersiverailroading.library.SwitchState;
import cam72cam.immersiverailroading.net.offline.TrackCircuitMarkersPacket;
import cam72cam.immersiverailroading.net.offline.TrackCircuitOccupancyPacket;
import cam72cam.immersiverailroading.net.offline.TrackRegionDeltaPacket;
import cam72cam.immersiverailroading.net.offline.TrackRegionPacket;
import cam72cam.immersiverailroading.net.offline.VehicleSyncPacket;
import cam72cam.immersiverailroading.track.VecYPR;
import cam72cam.immersiverailroading.util.TrackSnapUtil;
import cam72cam.immersiverailroading.util.VecUtil;
import cam72cam.mod.entity.EntityPool;
import cam72cam.mod.entity.ModdedEntity;
import cam72cam.mod.entity.Player;
import cam72cam.mod.item.ItemStack;
import cam72cam.mod.math.Vec3i;
import cam72cam.mod.math.Vec3d;
import cam72cam.mod.world.World;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.*;

import static cam72cam.immersiverailroading.track.graph.TrackRegionUtil.vecToRegion;

public class WorldData {
    private final World world;
    private final File directory;
    private final Map<Long, TrackRegion> regions;

    private final static Map<World, WorldData> LOADED = new HashMap<>();

    //topo
    public final Map<TrackNodeId, TrackNode> nodes = new HashMap<>();
    protected final Map<TrackNodeId, List<TrackEdge>> outgoing = new HashMap<>();
    public final Set<TrackEdge> edges = new HashSet<>();

    public final Map<Long, Map<Vec3i, List<Vec3i>>> trackBlockParentsByRegion = new HashMap<>();

    protected final Map<Long, Set<TrackEdge>> edgesByRegion = new HashMap<>();
    protected final Map<TrackNodeId, SwitchInfo> switchByHub = new HashMap<>();

    private final Map<Long, Set<TrackNodeId>> nodeIdsByRegion = new HashMap<>();
    private final Map<Long, Set<TrackNodeId>> outgoingByToRegion = new HashMap<>();
    private final Map<Long, Set<TrackNodeId>> switchHubIdsByRegion = new HashMap<>();

    // region load/unload frequency
    private final Map<Long, Integer> regionCooldown = new HashMap<>();
    private int regionRefreshCounter = 0;

    // region delta sync
    private final Map<Long, Map<Vec3i, DeltaOp>> pendingDeltas = new HashMap<>();
    private final Set<Long> pendingFullSync = new HashSet<>();

    // player subscribe
    private final Map<Player, Set<Long>> playerRegionMap = new HashMap<>();
    private final Map<Player, Map<Long, Long>> playerMapViewRegions = new HashMap<>();

    // trains
    private final Map<UUID, VehicleRef> vehicleRefs = new HashMap<>();
    public List<MapVehicle> clientMapVehicles = new ArrayList<>();

    private final TrackCircuitData trackCircuits;
    private final Map<TrackCircuitMarker.Path, Set<TrackEdge>> circuitGapEdges = new HashMap<>();
    private final Map<TrackCircuitMarker.Path, Set<Long>> circuitPathRegions = new HashMap<>();
    private final Map<Long, Set<Long>> circuitRegionOwners = new HashMap<>();
    private final Set<Long> circuitSearchRegions = new HashSet<>();
    private final Set<Long> circuitUnreadableRegions = new HashSet<>();
    private int circuitRegionLoadsLeft = 1;
    private boolean circuitOccupancyDirty;

    public static final double CIRCUIT_MARKER_VIEW_RADIUS = 128;
    private static final int CIRCUIT_MARKER_CELL_SHIFT = 5;
    private static final int CIRCUIT_MARKER_SYNC_INTERVAL = 5;
    private final Map<Vec3i, List<CircuitMarkerView>> circuitViewsByTrack = new HashMap<>();
    private final Map<Long, Set<CircuitMarkerView>> circuitViewCells = new HashMap<>();
    private final Map<Player, Set<CircuitMarkerView>> sentCircuitViews = new HashMap<>();
    private List<CircuitMarkerView> clientCircuitViews = List.of();
    private final TrackCircuitOverlay circuitOverlay = new TrackCircuitOverlay();
    private final Map<Player, Set<CircuitLine>> sentOccupiedCircuitLines = new HashMap<>();
    private List<CircuitLine> clientOccupiedCircuitLines = List.of();


    // internal class
    public static class DeltaOp {
        public enum Kind { PUT, REMOVE, SWITCH_STATE }

        public final Kind kind;
        public final Vec3i regionBlockPos;

        public final TrackMultiGeometrySegment block;

        public final SwitchState switchState;
        public final boolean offline;
        public final long currentTime;

        private DeltaOp(Kind kind, Vec3i pos,
                        TrackMultiGeometrySegment block,
                        SwitchState switchState, boolean offline, long currentTime) {
            this.kind = kind;
            this.regionBlockPos = pos;
            this.block = block;
            this.switchState = switchState;
            this.offline = offline;
            this.currentTime = currentTime;
        }

        public static DeltaOp put(Vec3i regionBlockPos, TrackMultiGeometrySegment block) {
            return new DeltaOp(Kind.PUT, regionBlockPos, block, null, false, 0);
        }

        public static DeltaOp remove(Vec3i regionBlockPos) {
            return new DeltaOp(Kind.REMOVE, regionBlockPos, null, null, false, 0);
        }

        public static DeltaOp switchState(Vec3i regionBlockPos,
                                          SwitchState switchState,
                                          boolean offline,
                                          long currentTime) {
            return new DeltaOp(Kind.SWITCH_STATE, regionBlockPos, null, switchState, offline, currentTime);
        }
    }

    public static class VehicleRef {
        public final Vec3d pos;
        public final Vec3d velocity;
        public final TrackEdge lastFrontEdge;
        public final TrackEdge lastRearEdge;
        public final boolean locomotive;

        public VehicleRef(Vec3d pos, Vec3d velocity, TrackEdge lastFrontEdge, TrackEdge lastRearEdge, boolean locomotive) {
            this.pos = pos;
            this.velocity = velocity;
            this.lastFrontEdge = lastFrontEdge;
            this.lastRearEdge = lastRearEdge;
            this.locomotive = locomotive;
        }
    }

    public static class MapVehicle {
        public final UUID id;
        public final Vec3d pos;
        public final boolean locomotive;

        public MapVehicle(UUID id, Vec3d pos, boolean locomotive) {
            this.id = id;
            this.pos = pos;
            this.locomotive = locomotive;
        }
    }

    /**
     * 道岔信息。只有 hub（岔心）需要，因为只有岔心是 3 条边（直轨、tie GAP、外部 GAP）的三岔口。
     * 直轨远端用 straightEnd 标识，弯轨起点用 turnStarts 标识。
     * blockPos 用于动态查最新 switchState，避免 segment 引用 stale。
     */
    public static class SwitchInfo {
        public final TrackNodeId straightEnd;
        public final List<TrackNodeId> turnStarts;
        public final Vec3i blockPos;

        public SwitchInfo(TrackNodeId straightEnd,
                          List<TrackNodeId> turnStarts,
                          Vec3i blockPos) {
            this.straightEnd = straightEnd;
            this.turnStarts = turnStarts;
            this.blockPos = blockPos;
        }

        public SwitchState getState(WorldData data) {
            TrackMultiGeometrySegment b = data.getTrackBlockEnsured(blockPos);
            return b != null ? b.getSwitchStateEnum() : SwitchState.STRAIGHT;
        }
    }

    // construction
    private WorldData(World world, File worldDirectory) {
        this.world = world;
        this.directory = worldDirectory;
        this.trackCircuits = new TrackCircuitData(worldDirectory);
        this.regions = new HashMap<>();

        if (worldDirectory != null && worldDirectory.exists()) {
            File[] files = worldDirectory.listFiles();
            if (files != null) {
                Arrays.stream(files).parallel().forEach(file -> {
                    String name = file.getName();
                    if (!name.endsWith(".irr")) {
                        return;
                    }
                    String baseName = name.substring(0, name.length() - 4);
                    String[] parts = baseName.split("\\.");
                    if (parts.length != 3 || !parts[0].equals("r")) {
                        return;
                    }
                    try {
                        int x = Integer.parseInt(parts[1]);
                        int z = Integer.parseInt(parts[2]);
                        long id = ((long) x << 32) | (z & 0xFFFFFFFFL);
                        TrackRegion region = new TrackRegion(id, TrackRegionUtil.readBuffer(file), world);
                        synchronized (regions) {
                            regions.put(id, region);
                        }
                    } catch (Exception e) {
                        ImmersiveRailroading.error("Track region file %s is corrupted! Renaming to .corrupted", file.getName());
                        ImmersiveRailroading.catching(e);
                        File badFile = new File(file.getParentFile(), file.getName() + ".corrupted");
                        if (badFile.exists()) badFile.delete();
                        file.renameTo(badFile);
                    }
                });
            }
        }

        for (TrackRegion region : regions.values()) {
            for (Map.Entry<Vec3i, TrackMultiGeometrySegment> e : region.trackBlocks.entrySet()) {
                Vec3i parentAbs = region.toBlockPos(e.getKey());
                addTrackBlockToParents(parentAbs, e.getValue());
                if (world != null && world.isServer) refreshCircuitViews(parentAbs);
            }
        }
    }

    // data static life
    public static WorldData get(World world) {
        return LOADED.get(world);
    }

    public static WorldData getOrCreate(World world) {
        return LOADED.computeIfAbsent(world, w -> new WorldData(w, null));
    }

    private void markRegionDirty(Vec3i pos) {
        long r = TrackRegionUtil.vecToRegion(pos);
        TrackRegion region = getRegionById(r, false);
        if (region != null) {
            region.markDirty();
        }
    }

    public static void save(World world, File levelDirectory) {
        synchronized (LOADED) {
            if (LOADED.containsKey(world)) {
                LOADED.get(world).saveInternal();
            }
        }
    }

    public static void load(World world, File levelDirectory) {
        synchronized (LOADED) {
            if (LOADED.containsKey(world)) {
                ImmersiveRailroading.warn("World %s / %s already loaded!  This is a bug!",
                        levelDirectory.toString(), world.getId());
            }
            String folderName = "immersiverailroading_" + world.getStringId().replace(":", "_");//todo 移到umc
            WorldData data = new WorldData(world, new File(levelDirectory, folderName));
            LOADED.put(world, data);

            data.buildAll();
        }
    }

    public static void unload(World world, File levelDirectory) {
        synchronized (LOADED) {
            LOADED.remove(world);
        }
    }

    public static void tick(World world) {
        WorldData data = get(world);
        if (data != null) {
            data.tick();
        }
    }

    // delta operation packet serialize/deserialize
    public static byte[] serializeDeltaOps(List<DeltaOp> ops) {
        int size = Integer.BYTES;
        for (DeltaOp op : ops) {
            size += Byte.BYTES + 3 * Integer.BYTES;
            switch (op.kind) {
                case PUT:          size += op.block.sizeBytes(); break;
                case SWITCH_STATE: size += Integer.BYTES + Byte.BYTES + Long.BYTES; break;
                case REMOVE:       break;
            }
        }
        ByteBuffer buf = ByteBuffer.allocate(size);
        buf.putInt(ops.size());
        for (DeltaOp op : ops) {
            buf.put((byte) op.kind.ordinal());
            buf.putInt(op.regionBlockPos.x);
            buf.putInt(op.regionBlockPos.y);
            buf.putInt(op.regionBlockPos.z);
            switch (op.kind) {
                case PUT:
                    op.block.write(buf);
                    break;
                case SWITCH_STATE:
                    buf.putInt(op.switchState.ordinal());
                    buf.put((byte) (op.offline ? 1 : 0));
                    buf.putLong(op.currentTime);
                    break;
                case REMOVE:
                    break;
            }
        }
        return buf.array();
    }

    public static List<DeltaOp> deserializeDeltaOps(byte[] raw, World world, long regionId) {
        ByteBuffer buf = ByteBuffer.wrap(raw);
        int count = buf.getInt();
        List<DeltaOp> ops = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            DeltaOp.Kind kind = DeltaOp.Kind.values()[buf.get() & 0xFF];
            Vec3i pos = new Vec3i(buf.getInt(), buf.getInt(), buf.getInt());
            switch (kind) {
                case PUT: {
                    TrackMultiGeometrySegment block =
                            new TrackMultiGeometrySegment(buf, world, regionId, pos);
                    ops.add(DeltaOp.put(pos, block));
                    break;
                }
                case SWITCH_STATE: {
                    SwitchState state = SwitchState.values()[buf.getInt()];
                    boolean offline = buf.get() != 0;
                    long currentTime = buf.getLong();
                    ops.add(DeltaOp.switchState(pos, state, offline, currentTime));
                    break;
                }
                case REMOVE: {
                    ops.add(DeltaOp.remove(pos));
                    break;
                }
            }
        }
        return ops;
    }

    // region getter
    public Map<Long, TrackRegion> getRegions() {
        return regions;
    }

    public boolean hasRegion(long id) {
        return regions.containsKey(id);
    }

    private File regionFile(long region) {
        int x = TrackRegionUtil.regionX(region);
        int z = TrackRegionUtil.regionZ(region);
        return new File(directory, String.format("r.%d.%d.irr", x, z));
    }

    protected TrackRegion getRegion(Vec3i pos, boolean create) {
        long id = vecToRegion(pos);
        return getRegionById(id, create);
    }

    private TrackRegion getRegionById(long id, boolean create) {
        synchronized (regions) {
            TrackRegion region = regions.get(id);
            if (region == null && create) {
                region = new TrackRegion(id);
                regions.put(id, region);
            }
            return region;
        }
    }

    // trackMultiGeometrySegment read/write
    public TrackMultiGeometrySegment getTrackBlockLoaded(Vec3i pos) {
        TrackRegion region = getRegion(pos, false);
        if (region != null) {
            return region.getTrackBlock(pos);
        }
        return null;
    }

    public TrackMultiGeometrySegment getTrackBlockEnsured(Vec3i pos) {
        long regionId = vecToRegion(pos);
        ensureRegionLoaded(regionId);
        TrackRegion region = getRegionById(regionId, true);
        return region.getTrackBlock(pos);
    }

    public void setTrackBlock(Vec3i pos, TrackMultiGeometrySegment block) {
        long regionId = vecToRegion(pos);
        ensureRegionLoaded(regionId);
        TrackRegion region = getRegionById(regionId, true);

        TrackMultiGeometrySegment old = region.getTrackBlock(pos);
        Map<TrackCircuitMarker, Vec3d> previousSamples = new HashMap<>();
        if (world.isServer) {
            circuitOverlay.invalidateGeometry();
            trackCircuits.invalidate(pos);
            trackCircuits.invalidateRegion(regionId);
            if (old != null) {
                for (Vec3i neighbor : old.getConnectedMultiPositions()) trackCircuits.invalidate(neighbor);
                invalidateCircuitFootprint(old);
                if (old != block) {
                    for (TrackCircuitMarker marker : trackCircuits.markers(pos)) {
                        previousSamples.put(marker, TrackSnapUtil.getCircuitSamplePosition(this, world, marker.anchor()));
                    }
                }
            }
        }
        if (old != null) {
            // 【核心】：先清除所有旧的物理邻居连接，告诉他们我变了
            for (Vec3i neighbor : old.getConnectedMultiPositions()) {
                TrackMultiGeometrySegment nMulti = getTrackBlockLoaded(neighbor);
                if (nMulti != null) {
                    if (nMulti.removeConnectedMulti(pos)) {
                        markRegionDirty(neighbor);
                    }
                }
            }
            old.clearConnectedMultiPositions();
            markRegionDirty(pos);

            removeTrackBlockFromParents(pos, old);
            removeTopologyFor(regionId, TrackRegionUtil.toRegionBlockPos(pos));
        }

        region.setTrackBlock(pos, block);
        addTrackBlockToParents(pos, block);

        if (world.isServer || Config.ConfigRegion.clientBuildTopo) {
            buildTopologyFor(block);
            researchNeighbors(pos);
        }

        if (world.isServer) {
            for (Map<Gauge, TrackSingleGeometrySegment> branch : block.paths) {
                for (TrackSingleGeometrySegment segment : branch.values()) {
                    for (long regionPos : circuitPathRegions.getOrDefault(circuitPath(segment), Set.of())) {
                        trackCircuits.invalidateRegion(regionPos);
                    }
                }
            }
            for (Map.Entry<TrackCircuitMarker, Vec3d> entry : previousSamples.entrySet()) {
                TrackCircuitMarker marker = entry.getKey();
                Vec3d previous = entry.getValue();
                Vec3d current = TrackSnapUtil.getCircuitSamplePosition(this, world, marker.anchor());
                if (previous == null || current == null || previous.distanceToSquared(current) > 1e-8) trackCircuits.remove(marker);
            }
            for (Vec3i neighbor : block.getConnectedMultiPositions()) trackCircuits.invalidate(neighbor);
            refreshCircuitViews(pos);
            queueDelta(regionId, DeltaOp.put(TrackRegionUtil.toRegionBlockPos(pos), block));
        }
    }

    public boolean removeTrackBlock(Vec3i pos) {
        long regionId = vecToRegion(pos);
        TrackRegion region = getRegionById(regionId, false);
        if (region == null) return false;

        TrackMultiGeometrySegment old = region.getTrackBlock(pos);
        if (!region.removeTrackBlock(pos)) return false;

        if (world.isServer) {
            circuitOverlay.invalidateGeometry();
            trackCircuits.removeTrack(pos);
            refreshCircuitViews(pos);
            trackCircuits.invalidate(pos);
            trackCircuits.invalidateRegion(regionId);
            if (old != null) {
                for (Vec3i neighbor : old.getConnectedMultiPositions()) trackCircuits.invalidate(neighbor);
                invalidateCircuitFootprint(old);
            }
        }
        if (old != null) {
            // 【核心】：拆除时，双向断开物理邻居
            for (Vec3i neighbor : old.getConnectedMultiPositions()) {
                TrackMultiGeometrySegment nMulti = getTrackBlockLoaded(neighbor);
                if (nMulti != null) {
                    if (nMulti.removeConnectedMulti(pos)) {
                        markRegionDirty(neighbor);
                    }
                }
            }
            old.clearConnectedMultiPositions();
            markRegionDirty(pos);

            removeTrackBlockFromParents(pos, old);
        }
        removeTopologyFor(regionId, TrackRegionUtil.toRegionBlockPos(pos));

        if (world.isServer) {
            queueDelta(regionId, DeltaOp.remove(TrackRegionUtil.toRegionBlockPos(pos)));
        }
        return true;
    }

    public void updateSwitchState(Vec3i pos, SwitchState switchState, boolean offline, long currentTime) {
        long regionId = vecToRegion(pos);
        ensureRegionLoaded(regionId);
        TrackRegion region = getRegionById(regionId, true);

        TrackMultiGeometrySegment seg = region.getTrackBlock(pos);
        if (seg != null) {
            seg.updateSwitchSate(switchState, offline, currentTime);
            region.updateBuildTime(seg);
            region.markDirty();
        }

        if (world.isServer) {
            queueDelta(regionId, DeltaOp.switchState(TrackRegionUtil.toRegionBlockPos(pos), switchState, offline, currentTime));
        }
    }

    public void clientApplySwitchStateDelta(long regionId, Vec3i regionBlockPos, SwitchState state, boolean offline, long currentTime) {
        if (!world.isClient) return;
        TrackRegion region = getRegionById(regionId, false);
        if (region == null) return;
        TrackMultiGeometrySegment seg = region.getTrackBlock(region.toBlockPos(regionBlockPos));
        if (seg != null) {
            seg.updateSwitchSate(state, offline, currentTime);
            region.updateBuildTime(seg);
        }
    }

    public void updateTablePos(Vec3i pos, double tablePos, boolean offline, long currentTime) {
        long regionId = vecToRegion(pos);
        ensureRegionLoaded(regionId);
        TrackRegion region = getRegionById(regionId, true);

        TrackMultiGeometrySegment seg = region.getTrackBlock(pos);
        if (seg != null) {
            seg.updateTablePos(tablePos, offline, currentTime);
        }

        setTrackBlock(pos, seg);
    }

    // rail_gag parent index
    private void addTrackBlockToParents(Vec3i parentAbs, TrackMultiGeometrySegment block) {
        for (Map<Gauge, TrackSingleGeometrySegment> branch : block.paths) {
            for (TrackSingleGeometrySegment single : branch.values()) {
                if (world != null && world.isServer) indexCircuitRegionFootprint(parentAbs, single);
                Vec3i basePos = single.getAbsPos();
                for (Vec3i offset : single.positionsCache) {
                    Vec3i occupiedAbs = basePos.add(offset);
                    long r = TrackRegionUtil.vecToRegion(occupiedAbs);
                    trackBlockParentsByRegion
                            .computeIfAbsent(r, k -> new HashMap<>())
                            .computeIfAbsent(occupiedAbs, k -> new ArrayList<>())
                            .add(parentAbs);
                }
            }
        }
    }

    private void removeTrackBlockFromParents(Vec3i parentAbs, TrackMultiGeometrySegment block) {
        for (Map<Gauge, TrackSingleGeometrySegment> branch : block.paths) {
            for (TrackSingleGeometrySegment single : branch.values()) {
                Vec3i basePos = single.getAbsPos();
                for (Vec3i offset : single.positionsCache) {
                    Vec3i occupiedAbs = basePos.add(offset);
                    long r = TrackRegionUtil.vecToRegion(occupiedAbs);
                    Map<Vec3i, List<Vec3i>> regionMap = trackBlockParentsByRegion.get(r);
                    if (regionMap == null) continue;

                    List<Vec3i> parents = regionMap.get(occupiedAbs);
                    if (parents != null) {
                        parents.remove(parentAbs);
                        if (parents.isEmpty()) regionMap.remove(occupiedAbs);
                    }
                    if (regionMap.isEmpty()) trackBlockParentsByRegion.remove(r);
                }
            }
        }
    }

    public List<Vec3i> getParentsAt(Vec3i absBlock) {
        long r = TrackRegionUtil.vecToRegion(absBlock);
        Map<Vec3i, List<Vec3i>> regionMap = trackBlockParentsByRegion.get(r);
        if (regionMap == null) return null;
        return regionMap.get(absBlock);
    }

    public enum TrackCircuitState { CLEAR, OCCUPIED, UNKNOWN }

    public TrackCircuitMarker getCircuitMarker(TrackCircuitMarker.Anchor anchor, TrackCircuitMarker.Kind kind) {
        return trackCircuits.get(anchor, kind);
    }

    public TrackCircuitState getTrackCircuitState(TrackCircuitMarker receiver) {
        if (!world.isServer || !Config.ConfigDebug.offWorldPathing) return TrackCircuitState.UNKNOWN;
        for (long region : trackCircuits.coverageRegions(receiver)) {
            try {
                if (!ensureCircuitRegionLoaded(region, false)) return TrackCircuitState.UNKNOWN;
            } catch (TrackCircuitNetwork.Pending pending) {
                return TrackCircuitState.UNKNOWN;
            }
        }
        if (circuitOccupancyDirty && trackCircuits.hasCoverage()) updateTrackCircuitOccupancy();
        return trackCircuits.state(receiver);
    }

    public TrackCircuitNetwork.Status getTrackCircuitTopologyStatus(TrackCircuitMarker receiver) {
        return trackCircuits.status(receiver);
    }

    public boolean placeCircuitMarker(TrackCircuitMarker marker) {
        if (!world.isServer) return false;
        TrackSingleGeometrySegment segment = getCircuitSegment(marker.anchor().path());
        if (segment == null) return false;
        int index = marker.anchor().sampleIndex();
        int last = segment.pointsCache.size() - 1;
        if (last < 1 || index > last) return false;
        if (marker.side() != 0 && (index == 0 && marker.side() < 0 || index == last && marker.side() > 0)) return false;
        if (!trackCircuits.add(marker)) return false;
        refreshCircuitViews(marker.anchor().trackPos());
        return true;
    }

    public TrackCircuitMarker removeNearestCircuitMarker(Vec3i clickedBlock, Vec3d hit, double radius) {
        if (!world.isServer) return null;
        Vec3d target = new Vec3d(clickedBlock).add(hit);
        Set<Vec3i> parents = new HashSet<>();
        int delta = (int) Math.ceil(radius);
        for (int x = -delta; x <= delta; x++) {
            for (int y = -delta; y <= delta; y++) {
                for (int z = -delta; z <= delta; z++) {
                    List<Vec3i> matches = getParentsAt(clickedBlock.add(x, y, z));
                    if (matches != null) parents.addAll(matches);
                }
            }
        }
        TrackCircuitMarker nearest = null;
        double best = radius * radius;
        for (Vec3i pos : parents) {
            for (TrackCircuitMarker marker : trackCircuits.markers(pos)) {
                Vec3d position = TrackSnapUtil.getCircuitSamplePosition(this, world, marker.anchor());
                if (position == null) continue;
                double distance = position.distanceToSquared(target);
                if (distance < best || distance == best && (nearest == null || compareCircuitMarkers(marker, nearest) < 0)) {
                    best = distance;
                    nearest = marker;
                }
            }
        }
        if (nearest != null) {
            trackCircuits.remove(nearest);
            refreshCircuitViews(nearest.anchor().trackPos());
        }
        return nearest;
    }

    private static int compareCircuitMarkers(TrackCircuitMarker first, TrackCircuitMarker second) {
        TrackCircuitMarker.Anchor a = first.anchor();
        TrackCircuitMarker.Anchor b = second.anchor();
        int cmp = Integer.compare(a.trackPos().x, b.trackPos().x);
        if (cmp == 0) cmp = Integer.compare(a.trackPos().y, b.trackPos().y);
        if (cmp == 0) cmp = Integer.compare(a.trackPos().z, b.trackPos().z);
        if (cmp == 0) cmp = Integer.compare(a.pathIndex(), b.pathIndex());
        if (cmp == 0) cmp = Double.compare(a.gauge(), b.gauge());
        if (cmp == 0) cmp = Integer.compare(a.sampleIndex(), b.sampleIndex());
        return cmp == 0 ? first.kind().compareTo(second.kind()) : cmp;
    }

    public record CircuitMarkerView(TrackCircuitMarker marker, Vec3d position, Vec3d direction, TrackCircuitState state) {}

    public record CircuitLine(Vec3d start, Vec3d end) {}

    public void updateClientOccupiedCircuitLines(List<CircuitLine> lines) {
        if (world.isClient) clientOccupiedCircuitLines = List.copyOf(lines);
    }

    public List<CircuitLine> getVisibleOccupiedCircuitLines() {
        return clientOccupiedCircuitLines;
    }

    public CircuitMarkerView getCircuitMarkerView(TrackCircuitMarker marker) {
        TrackCircuitMarker.Anchor anchor = marker.anchor();
        TrackSingleGeometrySegment segment = getCircuitSegment(anchor.path());
        if (segment == null || anchor.sampleIndex() >= segment.pointsCache.size()) return null;
        Vec3d position = TrackSnapUtil.getCircuitSamplePosition(this, world, anchor);
        if (position == null) return null;

        int index = anchor.sampleIndex();
        int step = marker.side();
        if (step == 0) step = index == segment.pointsCache.size() - 1 ? -1 : 1;
        int neighbor = index + step;
        Vec3d direction = neighbor >= 0 && neighbor < segment.pointsCache.size()
                ? segment.pointsCache.get(neighbor).subtract(segment.pointsCache.get(index)).normalize()
                : Vec3d.ZERO;
        return new CircuitMarkerView(marker, position, direction, TrackCircuitState.UNKNOWN);
    }

    public void updateClientCircuitMarkers(List<CircuitMarkerView> markers) {
        if (world.isClient) clientCircuitViews = List.copyOf(markers);
    }

    public Collection<CircuitMarkerView> getVisibleCircuitMarkers(Vec3d center, double radius) {
        double radiusSquared = radius * radius;
        return clientCircuitViews.stream().filter(view -> view.position().distanceToSquared(center) <= radiusSquared).toList();
    }

    private void refreshCircuitViews(Vec3i trackPos) {
        List<CircuitMarkerView> previous = circuitViewsByTrack.remove(trackPos);
        if (previous != null) {
            for (CircuitMarkerView view : previous) {
                long cell = circuitViewCell(view.position());
                Set<CircuitMarkerView> entries = circuitViewCells.get(cell);
                entries.remove(view);
                if (entries.isEmpty()) circuitViewCells.remove(cell);
            }
        }

        Collection<TrackCircuitMarker> markers = trackCircuits.markers(trackPos);
        if (markers.isEmpty()) return;
        List<CircuitMarkerView> views = new ArrayList<>();
        for (TrackCircuitMarker marker : markers) {
            CircuitMarkerView view = getCircuitMarkerView(marker);
            if (view == null) continue;
            views.add(view);
            circuitViewCells.computeIfAbsent(circuitViewCell(view.position()), ignored -> new HashSet<>()).add(view);
        }
        if (!views.isEmpty()) circuitViewsByTrack.put(trackPos, views);
    }

    private void syncCircuitViews(List<Player> players) {
        sentCircuitViews.keySet().retainAll(players);
        sentOccupiedCircuitLines.keySet().retainAll(players);
        boolean overlayUpdated = false;
        for (Player player : players) {
            if (!holdsCircuitTool(player.getHeldItem(Player.Hand.PRIMARY))
                    && !holdsCircuitTool(player.getHeldItem(Player.Hand.SECONDARY))) {
                if (sentCircuitViews.remove(player) != null) new TrackCircuitMarkersPacket(world, List.of()).sendToPlayer(player);
                if (sentOccupiedCircuitLines.remove(player) != null) new TrackCircuitOccupancyPacket(world, List.of()).sendToPlayer(player);
                continue;
            }

            if (!overlayUpdated) {
                circuitOverlay.update(this, world, trackCircuits.occupiedCoverage());
                overlayUpdated = true;
            }
            Vec3d center = player.getPosition();
            double radius = CIRCUIT_MARKER_VIEW_RADIUS;
            List<CircuitLine> occupiedLines = Config.ConfigDebug.offWorldPathing ? circuitOverlay.nearby(center, radius) : List.of();
            Set<CircuitLine> lineSnapshot = new HashSet<>(occupiedLines);
            if (!lineSnapshot.equals(sentOccupiedCircuitLines.getOrDefault(player, Set.of()))) {
                if (lineSnapshot.isEmpty()) sentOccupiedCircuitLines.remove(player);
                else sentOccupiedCircuitLines.put(player, lineSnapshot);
                new TrackCircuitOccupancyPacket(world, occupiedLines).sendToPlayer(player);
            }
            double radiusSquared = radius * radius;
            List<CircuitMarkerView> nearby = new ArrayList<>();
            for (int x = circuitViewCellCoordinate(center.x - radius); x <= circuitViewCellCoordinate(center.x + radius); x++) {
                for (int z = circuitViewCellCoordinate(center.z - radius); z <= circuitViewCellCoordinate(center.z + radius); z++) {
                    for (CircuitMarkerView view : circuitViewCells.getOrDefault(circuitViewCell(x, z), Set.of())) {
                        if (view.position().distanceToSquared(center) > radiusSquared) continue;
                        TrackCircuitMarker marker = view.marker();
                        TrackCircuitState state = marker.kind() == TrackCircuitMarker.Kind.RECEIVER
                                ? getTrackCircuitState(marker) : TrackCircuitState.UNKNOWN;
                        nearby.add(state == view.state() ? view : new CircuitMarkerView(marker, view.position(), view.direction(), state));
                    }
                }
            }
            if (nearby.size() > TrackCircuitMarkersPacket.MAX_MARKERS) {
                nearby.sort(Comparator.comparingDouble((CircuitMarkerView view) -> view.position().distanceToSquared(center))
                        .thenComparing(CircuitMarkerView::marker, WorldData::compareCircuitMarkers));
                nearby = nearby.subList(0, TrackCircuitMarkersPacket.MAX_MARKERS);
            }
            Set<CircuitMarkerView> snapshot = new HashSet<>(nearby);
            Set<CircuitMarkerView> last = sentCircuitViews.getOrDefault(player, Set.of());
            if (snapshot.equals(last)) continue;
            sentCircuitViews.put(player, snapshot);
            new TrackCircuitMarkersPacket(world, nearby).sendToPlayer(player);
        }
    }

    private static boolean holdsCircuitTool(ItemStack stack) {
        return stack.is(IRItems.ITEM_LARGE_WRENCH) || ItemTrackCircuitMarker.isMarker(stack);
    }

    private static long circuitViewCell(Vec3d position) {
        return circuitViewCell(circuitViewCellCoordinate(position.x), circuitViewCellCoordinate(position.z));
    }

    private static int circuitViewCellCoordinate(double coordinate) {
        return ((int) Math.floor(coordinate)) >> CIRCUIT_MARKER_CELL_SHIFT;
    }

    private static long circuitViewCell(int x, int z) {
        return ((long) x << 32) | (z & 0xFFFFFFFFL);
    }


    TrackSingleGeometrySegment getCircuitSegment(TrackCircuitMarker.Path path) {
        TrackMultiGeometrySegment block = getTrackBlockLoaded(path.trackPos());
        if (block == null || path.pathIndex() >= block.paths.size()) return null;
        for (TrackSingleGeometrySegment segment : block.paths.get(path.pathIndex()).values()) {
            if (segment.gauge.value() == path.gauge()) return segment;
        }
        return null;
    }

    private static TrackCircuitMarker.Path circuitPath(TrackSingleGeometrySegment segment) {
        return new TrackCircuitMarker.Path(segment.parentAbsPos, segment.switchIdex, segment.gauge.value());
    }

    private static TrackCircuitNetwork.Gap circuitGap(TrackNode from, TrackNode to) {
        return new TrackCircuitNetwork.Gap(circuitPath(from.trackSingleGeometrySegment).at(from.index),
                circuitPath(to.trackSingleGeometrySegment).at(to.index), to.point.distanceTo(from.point));
    }

    private void indexCircuitGap(TrackEdge edge, TrackNode from, TrackNode to, boolean add) {
        if (world == null || !world.isServer || edge.edgeType != TrackEdge.EdgeType.GAP) return;
        TrackCircuitMarker.Path fromPath = circuitPath(from.trackSingleGeometrySegment);
        TrackCircuitMarker.Path toPath = circuitPath(to.trackSingleGeometrySegment);
        for (TrackCircuitMarker.Path path : fromPath.equals(toPath) ? List.of(fromPath) : List.of(fromPath, toPath)) {
            if (add) {
                circuitGapEdges.computeIfAbsent(path, ignored -> new HashSet<>()).add(edge);
            } else {
                Set<TrackEdge> entries = circuitGapEdges.get(path);
                if (entries != null) {
                    entries.remove(edge);
                    if (entries.isEmpty()) circuitGapEdges.remove(path);
                }
            }
        }
    }

    private void indexCircuitRegionFootprint(Vec3i trackPos, TrackSingleGeometrySegment segment) {
        int minX = segment.absPos.x;
        int minZ = segment.absPos.z;
        int maxX = minX;
        int maxZ = minZ;
        for (Vec3i offset : segment.positionsCache) {
            int x = segment.absPos.x + offset.x;
            int z = segment.absPos.z + offset.z;
            minX = Math.min(x, minX);
            minZ = Math.min(z, minZ);
            maxX = Math.max(x, maxX);
            maxZ = Math.max(z, maxZ);
        }
        long owner = vecToRegion(trackPos);
        for (int x = minX >> 9; x <= maxX >> 9; x++) {
            for (int z = minZ >> 9; z <= maxZ >> 9; z++) {
                long positionRegion = ((long) x << 32) | (z & 0xFFFFFFFFL);
                circuitRegionOwners.computeIfAbsent(positionRegion, ignored -> new HashSet<>()).add(owner);
            }
        }
        int halo = Math.max((int) (segment.gauge.scale() * 2), 1);
        Set<Long> relevant = circuitPathRegions.computeIfAbsent(circuitPath(segment), ignored -> new HashSet<>());
        for (int x = (minX - halo) >> 9; x <= (maxX + halo) >> 9; x++) {
            for (int z = (minZ - halo) >> 9; z <= (maxZ + halo) >> 9; z++) {
                relevant.add(((long) x << 32) | (z & 0xFFFFFFFFL));
            }
        }
    }

    private void invalidateCircuitFootprint(TrackMultiGeometrySegment block) {
        for (Map<Gauge, TrackSingleGeometrySegment> branch : block.paths) {
            for (TrackSingleGeometrySegment segment : branch.values()) {
                Set<Long> regions = circuitPathRegions.remove(circuitPath(segment));
                if (regions != null) {
                    for (long region : regions) trackCircuits.invalidateRegion(region);
                }
            }
        }
    }

    private boolean prepareCircuitRegion(long regionId) {
        circuitSearchRegions.add(regionId);
        return ensureCircuitRegionLoaded(regionId, true);
    }

    private boolean ensureCircuitRegionLoaded(long regionId, boolean allowAbsent) {
        if (regions.containsKey(regionId)) return true;
        if (circuitUnreadableRegions.contains(regionId)) return false;
        if (directory == null) return allowAbsent;
        File file = regionFile(regionId);
        if (!file.exists()) return allowAbsent && !new File(file.getPath() + ".corrupted").exists();
        if (circuitRegionLoadsLeft == 0) throw new TrackCircuitNetwork.Pending();
        circuitRegionLoadsLeft--;
        try {
            ensureRegionLoaded(regionId);
            return regions.containsKey(regionId);
        } catch (RuntimeException ex) {
            circuitUnreadableRegions.add(regionId);
            ImmersiveRailroading.error("Could not read track circuit region %s", regionId);
            ImmersiveRailroading.catching(ex);
            return false;
        }
    }

    private final TrackCircuitNetwork.Access circuitAccess = new TrackCircuitNetwork.Access() {
        @Override
        public TrackSingleGeometrySegment segment(TrackCircuitMarker.Path path) {
            return prepareCircuitRegion(vecToRegion(path.trackPos())) ? getCircuitSegment(path) : null;
        }

        @Override
        public Collection<TrackCircuitMarker> markers(TrackCircuitMarker.Path path) {
            return trackCircuits.markers(path);
        }

        @Override
        public Collection<TrackCircuitNetwork.Gap> gaps(TrackCircuitMarker.Path path) {
            TrackMultiGeometrySegment block = getTrackBlockLoaded(path.trackPos());
            if (block == null) return null;
            for (long area : circuitPathRegions.getOrDefault(path, Set.of())) {
                circuitSearchRegions.add(area);
                if (!prepareCircuitRegion(area)) return null;
                for (long owner : circuitRegionOwners.getOrDefault(area, Set.of())) {
                    if (!prepareCircuitRegion(owner)) return null;
                }
            }
            for (Vec3i neighbor : List.copyOf(block.getConnectedMultiPositions())) {
                if (!prepareCircuitRegion(vecToRegion(neighbor))) return null;
            }
            Set<TrackCircuitNetwork.Gap> gaps = new HashSet<>();
            for (TrackEdge edge : circuitGapEdges.getOrDefault(path, Set.of())) {
                TrackNode from = nodes.get(edge.from);
                TrackNode to = nodes.get(edge.to);
                if (from == null || to == null) return null;
                gaps.add(circuitGap(from, to));
            }
            return gaps;
        }
    };

    private void tickTrackCircuits() {
        circuitRegionLoadsLeft = 1;
        trackCircuits.tick(circuitAccess, Config.ConfigRegion.trackCircuitRange, circuitSearchRegions);
        if (Config.ConfigDebug.offWorldPathing && trackCircuits.hasCoverage()) updateTrackCircuitOccupancy();
    }

    private void updateTrackCircuitOccupancy() {
        circuitOccupancyDirty = false;
        // Read the committed entity positions, including stock retained by the offline entity pool.
        trackCircuits.resetOccupancy();
        Set<UUID> seen = new HashSet<>();
        for (EntityCoupleableRollingStock stock : world.getEntities(EntityCoupleableRollingStock.class)) {
            if (!stock.isDead() && seen.add(stock.getUUID())) observeCircuitStock(stock);
        }
        if (Config.ConfigDebug.enableEntityPool) {
            for (ModdedEntity entity : EntityPool.get(world).getAllEntities()) {
                if (entity.getSelf() instanceof EntityCoupleableRollingStock stock
                        && !stock.isDead() && seen.add(stock.getUUID())) observeCircuitStock(stock);
            }
        }
    }

    private void observeCircuitStock(EntityCoupleableRollingStock stock) {
        BogieSample front = observeCircuitBogie(stock.lastFrontEdge, stock.lastFrontT);
        BogieSample rear = observeCircuitBogie(stock.lastRearEdge, stock.lastRearT);
        if (front == null || rear == null) {
            double halfLength = stock.getDefinition().getLength(stock.gauge) / 2.0;
            Set<Long> nearby = regionsInRadius(stock.getPosition(), halfLength);
            if (nearby.stream().noneMatch(trackCircuits::observesRegion)) return;
            // Parked stock can lack a committed edge until it moves.
            if (front == null) front = approximateCircuitBogie(stock, stock.getDefinition().getBogeyFront(stock.gauge));
            if (rear == null) rear = approximateCircuitBogie(stock, stock.getDefinition().getBogeyRear(stock.gauge));
            if (front == null || rear == null) {
                for (long region : nearby) trackCircuits.markUncertain(region);
            }
        }
        if (front != null && rear != null && front.path != null && front.path.equals(rear.path)) {
            trackCircuits.occupy(front.path, Math.min(front.index, rear.index), Math.max(front.index, rear.index));
        }
    }

    private BogieSample approximateCircuitBogie(EntityCoupleableRollingStock stock, double offset) {
        Vec3d position = stock.getPosition().add(VecUtil.fromWrongYawPitch(offset, stock.getRotationYaw(), stock.getRotationPitch()));
        Vec3i block = new Vec3i(position);
        TrackCircuitMarker.Anchor anchor = TrackSnapUtil.getNearestCircuitSample(world, block, position.subtract(block),
                0.35 * stock.gauge.scale(), stock.gauge.value());
        if (anchor == null) return null;
        trackCircuits.occupy(anchor.path(), anchor.sampleIndex(), anchor.sampleIndex());
        return new BogieSample(anchor.path(), anchor.sampleIndex());
    }

    private BogieSample observeCircuitBogie(TrackEdge edge, double t) {
        if (edge == null || !Double.isFinite(t) || t < 0 || t > 1 || !edges.contains(edge)) return null;
        TrackNode from = nodes.get(edge.from);
        TrackNode to = nodes.get(edge.to);
        if (from == null || to == null) return null;
        if (edge.edgeType == TrackEdge.EdgeType.GAP) {
            trackCircuits.occupy(circuitGap(from, to));
            TrackCircuitMarker.Path fromPath = circuitPath(from.trackSingleGeometrySegment);
            TrackCircuitMarker.Path toPath = circuitPath(to.trackSingleGeometrySegment);
            trackCircuits.occupy(fromPath, from.index, from.index);
            trackCircuits.occupy(toPath, to.index, to.index);
            return new BogieSample(null, 0);
        }
        TrackCircuitMarker.Path path = circuitPath(from.trackSingleGeometrySegment);
        double index = from.index + (to.index - from.index) * t;
        trackCircuits.occupy(path, index, index);
        return new BogieSample(path, index);
    }

    private record BogieSample(TrackCircuitMarker.Path path, double index) {}
    // data save
    private void saveInternal() {
        if (!directory.exists()) {
            if (!directory.mkdirs()) {
                throw new RuntimeException(String.format(
                        "Unable to create ImmersiveRailroading data directory %s!", directory));
            }
        }
        if (!directory.isDirectory()) {
            throw new RuntimeException(String.format(
                    "Expected ImmersiveRailroading data directory %s is not a directory!", directory));
        }

        try {
            trackCircuits.save();
        } catch (IOException ex) {
            ImmersiveRailroading.error("Could not save track circuit data in %s", directory);
            ImmersiveRailroading.catching(ex);
        }

        synchronized (regions) {
            Iterator<Map.Entry<Long, TrackRegion>> iterator = regions.entrySet().iterator();
            while (iterator.hasNext()) {
                Map.Entry<Long, TrackRegion> entry = iterator.next();
                TrackRegion region = entry.getValue();

                if (!region.needsWriteToDisk()) {
                    continue;
                }

                File file = regionFile(entry.getKey());

                if (region.isEmpty()) {
                    if (file.exists() && !file.delete()) {
                        throw new RuntimeException(String.format("Unable to delete empty region file %s!", file));
                    }
                    iterator.remove();
                    continue;
                }

                try {
                    File tmpFile = new File(file.getParentFile(), file.getName() + ".tmp");
                    TrackRegionUtil.writeBuffer(tmpFile, region.write());

                    try {
                        java.nio.file.Files.move(tmpFile.toPath(), file.toPath(),
                                java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                                java.nio.file.StandardCopyOption.ATOMIC_MOVE);
                    } catch (java.nio.file.AtomicMoveNotSupportedException e) {
                        java.nio.file.Files.move(tmpFile.toPath(), file.toPath(),
                                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    }

                    region.clearDirty();
                } catch (IOException e) {
                    throw new RuntimeException(e);
                }
            }
        }
    }

    // region load/unload
    protected void ensureRegionLoaded(long r) {
        if (regions.containsKey(r)) return;
        if (directory == null) return;

        File f = regionFile(r);
        if (!f.exists()) {
            return;
        }

        try {
            TrackRegion region = new TrackRegion(r, TrackRegionUtil.readBuffer(f), world);
            synchronized (regions) {
                regions.put(r, region);
                regionCooldown.put(r, Config.ConfigRegion.unloadDelayTicks);
                ImmersiveRailroading.info("loading chunk " + TrackRegionUtil.regionX(r) + ", " + TrackRegionUtil.regionZ(r));
            }

            for (Map.Entry<Vec3i, TrackMultiGeometrySegment> e : region.trackBlocks.entrySet()) {
                Vec3i parentAbs = region.toBlockPos(e.getKey());
                addTrackBlockToParents(parentAbs, e.getValue());
                if (world != null && world.isServer) refreshCircuitViews(parentAbs);
            }

            for (Map.Entry<Vec3i, TrackMultiGeometrySegment> e : region.trackBlocks.entrySet()) {
                buildTopologyFor(e.getValue());
            }

            researchCrossRegionNeighbors(region);
            circuitOccupancyDirty = true;
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    private void unloadRegion(long r) {
        TrackRegion region = regions.get(r);
        if (region == null) return;

        clearTopologyInRegion(r);

        for (Map.Entry<Vec3i, TrackMultiGeometrySegment> e : region.trackBlocks.entrySet()) {
            Vec3i parentAbs = region.toBlockPos(e.getKey());
            removeTrackBlockFromParents(parentAbs, e.getValue());
        }

        synchronized (pendingDeltas) {
            pendingDeltas.remove(r);
        }
        synchronized (pendingFullSync) {
            pendingFullSync.remove(r);
        }

        if (region.needsWriteToDisk() && directory != null) {
            try {
                if (!directory.exists()) {
                    if (!directory.mkdirs()) {
                        throw new RuntimeException(String.format(
                                "Unable to create ImmersiveRailroading data directory %s!", directory));
                    }
                }

                File file = regionFile(r);
                if (region.isEmpty()) {
                    if (file.exists() && !file.delete()) {
                        ImmersiveRailroading.warn("Unable to delete empty region file %s", file);
                    }
                } else {
                    TrackRegionUtil.writeBuffer(file, region.write());
                    region.clearDirty();
                }
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        }

        regions.remove(r);
    }

    public void clientUnloadRegion(long id) {
        synchronized (regions) {
            if (!regions.containsKey(id)) return;
            clearTopologyInRegion(id);
            trackBlockParentsByRegion.remove(id);
            regions.remove(id);
        }
    }

    public void clientLoadRegion(long id, TrackRegion region) {
        synchronized (regions) {
            if (regions.containsKey(id)) {
                clearTopologyInRegion(id);
                trackBlockParentsByRegion.remove(id);
            }
            regions.put(id, region);
        }

        for (Map.Entry<Vec3i, TrackMultiGeometrySegment> e : region.trackBlocks.entrySet()) {
            addTrackBlockToParents(region.toBlockPos(e.getKey()), e.getValue());
        }

        if(!Config.ConfigRegion.clientBuildTopo) return;

        for (Map.Entry<Vec3i, TrackMultiGeometrySegment> e : region.trackBlocks.entrySet()) {
            buildTopologyFor(e.getValue());
        }

        researchCrossRegionNeighbors(region);
    }

    // server tick（subscribe / delta sending / region life refresh）
    private void tick() {
        if (!world.isServer) {
            return;
        }

        List<Player> players = world.getEntities(Player.class);

        List<Player> removedPlayers = new ArrayList<>(playerRegionMap.keySet());
        removedPlayers.removeAll(players);
        for (Player removedPlayer : removedPlayers) {
            playerRegionMap.remove(removedPlayer);
            playerMapViewRegions.remove(removedPlayer);
        }

        for (Player player : players) {
            Set<Long> sentRegions = playerRegionMap.computeIfAbsent(player, p -> new HashSet<>());
            Set<Long> trackingRegions = new HashSet<>();
            int radius = 16;
            for (int x = -radius; x <= radius; x++) {
                for (int z = -radius; z <= radius; z++) {
                    trackingRegions.add(vecToRegion(new Vec3i(player.getPosition()).add(x * 16, 0, z * 16)));
                }
            }

            Map<Long, Long> mapView = activeMapView(player);
            if (mapView != null) {
                trackingRegions.addAll(mapView.keySet());
            }

            Set<Long> leftRegions = new HashSet<>(sentRegions);
            leftRegions.removeAll(trackingRegions);
            for (Long leftRegion : leftRegions) {
                sentRegions.remove(leftRegion);
                new TrackRegionPacket(world, leftRegion, null).sendToPlayer(player);
            }

            for (Long trackingRegion : trackingRegions) {
                TrackRegion region = regions.get(trackingRegion);

                if (region == null && mapView != null && mapView.containsKey(trackingRegion)) {
                    ensureRegionLoaded(trackingRegion);
                    region = regions.get(trackingRegion);
                }

                if (region == null) {
                    if (sentRegions.contains(trackingRegion)) {
                        sentRegions.remove(trackingRegion);
                        new TrackRegionPacket(world, trackingRegion, null).sendToPlayer(player);
                    }
                    continue;
                }

                if (!sentRegions.contains(trackingRegion)) {
                    sentRegions.add(trackingRegion);
                    new TrackRegionPacket(world, trackingRegion, region).sendToPlayer(player);
                }
            }
        }

        tickTrackCircuits();
        if (world.getTicks() % CIRCUIT_MARKER_SYNC_INTERVAL == 0
                && (!circuitViewCells.isEmpty() || !sentCircuitViews.isEmpty() || !sentOccupiedCircuitLines.isEmpty())) {
            syncCircuitViews(players);
        }
        flushDeltas();
        flushFullSyncRequests();

        if (++regionRefreshCounter >= Config.ConfigRegion.refreshIntervalTicks) {
            regionRefreshCounter = 0;
            refreshRegions();
        }
    }

    private void flushDeltas() {
        Map<Long, Map<Vec3i, DeltaOp>> snapshot;
        synchronized (pendingDeltas) {
            if (pendingDeltas.isEmpty()) {
                return;
            }
            snapshot = new HashMap<>(pendingDeltas);
            pendingDeltas.clear();
        }

        for (Map.Entry<Long, Map<Vec3i, DeltaOp>> entry : snapshot.entrySet()) {
            long regionId = entry.getKey();
            Map<Vec3i, DeltaOp> ops = entry.getValue();
            if (ops.isEmpty()) continue;

            if (!regions.containsKey(regionId)) continue;

            List<DeltaOp> opList = new ArrayList<>(ops.values());

            for (Map.Entry<Player, Set<Long>> e : playerRegionMap.entrySet()) {
                if (e.getValue().contains(regionId)) {
                    new TrackRegionDeltaPacket(world, regionId, opList).sendToPlayer(e.getKey());
                }
            }
        }
    }

    private void flushFullSyncRequests() {
        Set<Long> copy;
        synchronized (pendingFullSync) {
            if (pendingFullSync.isEmpty()) {
                return;
            }
            copy = new HashSet<>(pendingFullSync);
            pendingFullSync.clear();
        }

        for (Long fullSyncId : copy) {
            TrackRegion region = regions.get(fullSyncId);
            if (region == null) continue;
            for (Map.Entry<Player, Set<Long>> e : playerRegionMap.entrySet()) {
                if (e.getValue().contains(fullSyncId)) {
                    new TrackRegionPacket(world, fullSyncId, region).sendToPlayer(e.getKey());
                }
            }
        }
    }

    private void refreshRegions() {
        Set<Long> required = computeRequiredRegions();

        for (long r : required) {
            ensureRegionLoaded(r);
        }

        for (long r : new ArrayList<>(regions.keySet())) {
            if (required.contains(r) || (trackCircuits.hasSearch() && circuitSearchRegions.contains(r))) {
                regionCooldown.put(r, Config.ConfigRegion.unloadDelayTicks);
            } else {
                int cd = regionCooldown.getOrDefault(r, 0) - Config.ConfigRegion.refreshIntervalTicks;
                if (cd <= 0) {
                    unloadRegion(r);
                    regionCooldown.remove(r);
                } else {
                    regionCooldown.put(r, cd);
                }
            }
        }
    }

    private Set<Long> computeRequiredRegions() {
        Set<Long> required = new HashSet<>();

        for (Player player : world.getEntities(Player.class)) {
            required.addAll(regionsInRadius(player.getPosition(), Config.ConfigRegion.playerRadius));

            Map<Long, Long> mapView = activeMapView(player);
            if (mapView != null) {
                required.addAll(mapView.keySet());
            }
        }

        for (VehicleRef ref : vehicleRefs.values()) {
            required.add(TrackRegionUtil.vecToRegion(new Vec3i(ref.pos)));
        }

        // 基于车辆所在的边，进行 N 层拓扑 BFS
        int MAX_DEPTH = 2;
        Queue<Vec3i> queue = new LinkedList<>();
        Map<Vec3i, Integer> depths = new HashMap<>();

        for (VehicleRef ref : vehicleRefs.values()) {
            if (ref.lastFrontEdge != null) {
                TrackNode fromNode = nodes.get(ref.lastFrontEdge.from);
                TrackNode toNode = nodes.get(ref.lastFrontEdge.to);
                if (fromNode != null && toNode != null) {
                    addToBfs(fromNode.trackSingleGeometrySegment.parentAbsPos, queue, depths);
                    addToBfs(toNode.trackSingleGeometrySegment.parentAbsPos, queue, depths);
                }
            }
            if (ref.lastRearEdge != null) {
                TrackNode fromNode = nodes.get(ref.lastRearEdge.from);
                TrackNode toNode = nodes.get(ref.lastRearEdge.to);
                if (fromNode != null && toNode != null) {
                    addToBfs(fromNode.trackSingleGeometrySegment.parentAbsPos, queue, depths);
                    addToBfs(toNode.trackSingleGeometrySegment.parentAbsPos, queue, depths);
                }
            }
        }

        while (!queue.isEmpty()) {
            Vec3i multiPos = queue.poll();
            int currentDepth = depths.get(multiPos);

            // 把当前 multi 的 region 加入加载列表
            required.add(TrackRegionUtil.vecToRegion(multiPos));

            if (currentDepth >= MAX_DEPTH) continue;

            TrackMultiGeometrySegment multi = getTrackBlockLoaded(multiPos);
            if (multi != null) {
                for (Vec3i neighbor : multi.getConnectedMultiPositions()) {
                    if (!depths.containsKey(neighbor)) {
                        depths.put(neighbor, currentDepth + 1);
                        queue.add(neighbor);
                    }
                }
            }
        }

        return required;
    }

    private void addToBfs(Vec3i pos, Queue<Vec3i> queue, Map<Vec3i, Integer> depths) {
        if (!depths.containsKey(pos)) {
            depths.put(pos, 0);
            queue.add(pos);
        }
    }

    private Set<Long> regionsInRadius(Vec3d center, double radius) {
        int blockRadius = (int) Math.ceil(radius);
        int cx = (int) Math.floor(center.x);
        int cz = (int) Math.floor(center.z);
        int minRX = (cx - blockRadius) >> 9;
        int maxRX = (cx + blockRadius) >> 9;
        int minRZ = (cz - blockRadius) >> 9;
        int maxRZ = (cz + blockRadius) >> 9;

        Set<Long> result = new HashSet<>();
        for (int rx = minRX; rx <= maxRX; rx++) {
            for (int rz = minRZ; rz <= maxRZ; rz++) {
                result.add(((long) rx << 32) | (rz & 0xFFFFFFFFL));
            }
        }
        return result;
    }

    // topo building
    public void buildAll() {
        for (TrackRegion region : regions.values()) {
            buildTopologyForRegion(region);
        }
    }

    protected void buildTopologyForRegion(TrackRegion region) {
        for (Map.Entry<Vec3i, TrackMultiGeometrySegment> entry : region.trackBlocks.entrySet()) {
            buildTopologyFor(entry.getValue());
        }
    }

    protected void buildTopologyFor(TrackMultiGeometrySegment block) {
        if (block.type.isSwitch() && block.paths.size() >= 2) {
            buildSwitchTopology(block);
            return;
        }

        for (int pathIndex = 0; pathIndex < block.paths.size(); pathIndex++) {
            Map<Gauge, TrackSingleGeometrySegment> branch = block.paths.get(pathIndex);
            for (Map.Entry<Gauge, TrackSingleGeometrySegment> entry : branch.entrySet()) {
                TrackSingleGeometrySegment single = entry.getValue();
                int lastIdx = single.pointsCache.size() - 1;

                if (lastIdx > 0) {
                    TrackNode startNode = new TrackNode(single, 0, world);
                    addNode(startNode);
                    searchAndAddGap(single, false);

                    TrackNode endNode = new TrackNode(single, lastIdx, world);
                    addNode(endNode);
                    searchAndAddGap(single, true);

                    addEdge(startNode.id, endNode.id, TrackEdge.EdgeType.NORMAL);
                    addEdge(endNode.id, startNode.id, TrackEdge.EdgeType.NORMAL);
                }
            }
        }
    }

    /**
     * 道岔拓扑：
     *   hub ─── NORMAL ─── straightEnd
     *    ⇅ tie GAP
     *  turnStart ── NORMAL ── turnEnd
     *
     * 只有 hub 参与 switchByHub（岔心是唯一需要 switchState 决策的节点）。
     * turnStart 只有两条方向相反的边（turnEnd / hub），普通 cos 处理零歧义。
     * turnStart 不允许外接（不给它调 searchAndAddGap）。
     */
    private void buildSwitchTopology(TrackMultiGeometrySegment block) {
        Map<Gauge, TrackSingleGeometrySegment> straightBranch = block.paths.get(0);
        long siRegion = TrackRegionUtil.vecToRegion(block.getAbsPos());

        for (Map.Entry<Gauge, TrackSingleGeometrySegment> e : straightBranch.entrySet()) {
            Gauge gauge = e.getKey();
            TrackSingleGeometrySegment straight = e.getValue();
            int sLast = straight.pointsCache.size() - 1;
            if (sLast <= 0) continue;

            TrackNode hub = new TrackNode(straight, 0, world);
            TrackNode straightEnd = new TrackNode(straight, sLast, world);
            addNode(hub);
            addNode(straightEnd);

            addEdge(hub.id, straightEnd.id, TrackEdge.EdgeType.NORMAL);
            addEdge(straightEnd.id, hub.id, TrackEdge.EdgeType.NORMAL);

            List<TrackNodeId> turnStarts = new ArrayList<>();

            for (int pathIndex = 1; pathIndex < block.paths.size(); pathIndex++) {
                TrackSingleGeometrySegment turn = block.paths.get(pathIndex).get(gauge);
                if (turn == null) continue;
                int tLast = turn.pointsCache.size() - 1;
                if (tLast <= 0) continue;

                TrackNode turnStart = new TrackNode(turn, 0, world);
                TrackNode turnEnd = new TrackNode(turn, tLast, world);
                addNode(turnStart);
                addNode(turnEnd);

                addEdge(turnStart.id, turnEnd.id, TrackEdge.EdgeType.NORMAL);
                addEdge(turnEnd.id, turnStart.id, TrackEdge.EdgeType.NORMAL);

                // tie GAP：hub ↔ turnStart（道岔切换点）
                addEdge(hub.id, turnStart.id, TrackEdge.EdgeType.GAP);
                addEdge(turnStart.id, hub.id, TrackEdge.EdgeType.GAP);

                turnStarts.add(turnStart.id);

                // turnStart 不外接；只给 turnEnd 向外接
                searchAndAddGap(turn, false);
            }

            switchByHub.put(hub.id, new SwitchInfo(straightEnd.id, turnStarts, block.getAbsPos()));
            switchHubIdsByRegion.computeIfAbsent(siRegion, k -> new HashSet<>()).add(hub.id);

            searchAndAddGap(straight, false);   // straightEnd 外接
            searchAndAddGap(straight, true);    // hub 外接
        }
    }

    private void searchAndAddGap(TrackSingleGeometrySegment single, boolean isNear) {
        int lastIdx = single.pointsCache.size() - 1;
        if (lastIdx <= 0) return;

        TrackNode startNode = new TrackNode(single, 0, world);
        TrackNode endNode = new TrackNode(single, lastIdx, world);

        TrackNode node = isNear ? startNode : endNode;
        addNode(node);

        boolean forward = !isNear;
        TrackNode other = node.getConn(world, forward);
        if (other == null && single.switchIdex > 0 && !isNear) {
            other = node.getConn(world, false);
        }

        if (other == null || other.id.equals(node.id)) return;

        addNode(other);
        addEdge(node.id, other.id, TrackEdge.EdgeType.GAP);

        int otherLastIdx = other.trackSingleGeometrySegment.pointsCache.size() - 1;
        if (other.index != 0 && other.index != otherLastIdx) {
            TrackNode otherStartNode = new TrackNode(other.trackSingleGeometrySegment, 0, world);
            TrackNode otherEndNode = new TrackNode(other.trackSingleGeometrySegment, otherLastIdx, world);

            Vec3d gapDir = other.point.subtract(node.point);
            double gapLen = gapDir.length();
            if (gapLen < 1e-6) {
                List<VecYPR> nodePoints = node.trackSingleGeometrySegment.pointsCache;
                VecYPR a;
                VecYPR b;
                if (isNear) {
                    a = nodePoints.get(0);
                    b = nodePoints.get(1);
                } else {
                    a = nodePoints.get(nodePoints.size() - 2);
                    b = nodePoints.get(nodePoints.size() - 1);
                }
                gapDir = new Vec3d(b.x - a.x, b.y - a.y, b.z - a.z);
                gapLen = gapDir.length();
            }

            List<VecYPR> otherPoints = other.trackSingleGeometrySegment.pointsCache;
            VecYPR oa = otherPoints.get(other.index);
            VecYPR ob = otherPoints.get(other.index + 1);
            Vec3d localDir = new Vec3d(ob.x - oa.x, ob.y - oa.y, ob.z - oa.z);

            if (localDir.length() < 1e-9) {
                ImmersiveRailroading.error("searchAndAddGap: localDir is zero at other.index=%s, points.size=%s, node=%s, other=%s",
                        other.index, otherPoints.size(), node.id, other.id);
                return;
            }

            // there will be T shape here, offworld pathing will decide which way to go
            addNode(otherStartNode);
            addNode(otherEndNode);
            addEdge(other.id, otherStartNode.id, TrackEdge.EdgeType.NORMAL);
            addEdge(other.id, otherEndNode.id, TrackEdge.EdgeType.NORMAL);
        }
    }

    private void addNode(TrackNode node) {
        if (nodes.putIfAbsent(node.id, node) == null) {
            long r = TrackRegionUtil.vecToRegion(node.trackSingleGeometrySegment.parentAbsPos);
            nodeIdsByRegion.computeIfAbsent(r, k -> new HashSet<>()).add(node.id);
        }
    }

    private void removeNode(TrackNodeId id) {
        TrackNode node = nodes.remove(id);
        if (node != null) {
            long r = TrackRegionUtil.vecToRegion(node.trackSingleGeometrySegment.parentAbsPos);
            Set<TrackNodeId> set = nodeIdsByRegion.get(r);
            if (set != null) {
                set.remove(id);
                if (set.isEmpty()) nodeIdsByRegion.remove(r);
            }
        }
    }

    private void addEdge(TrackNodeId from, TrackNodeId to, TrackEdge.EdgeType type) {
        if (from.equals(to)) return;
        TrackNode fromNode = nodes.get(from);
        TrackNode toNode = nodes.get(to);
        if (fromNode == null || toNode == null) return;

        Vec3i fromParent = fromNode.trackSingleGeometrySegment.parentAbsPos;
        Vec3i toParent = toNode.trackSingleGeometrySegment.parentAbsPos;

        if (!fromParent.equals(toParent)) { // 提前到这里无条件加入了，但是真有可能发生!edges.add(edge)但是multi内存储连接缺失的情况吗？
            TrackMultiGeometrySegment fromMulti = getTrackBlockLoaded(fromParent);
            TrackMultiGeometrySegment toMulti = getTrackBlockLoaded(toParent);

            if (fromMulti != null && fromMulti.addConnectedMulti(toParent)) {
                markRegionDirty(fromParent);
            }
            if (toMulti != null && toMulti.addConnectedMulti(fromParent)) {
                markRegionDirty(toParent);
            }
        }

        TrackEdge edge = new TrackEdge(from, to, type);
        if (!edges.add(edge)) return;
        indexCircuitGap(edge, fromNode, toNode, true);
        outgoing.computeIfAbsent(from, k -> new ArrayList<>()).add(edge);

        long toRegion = TrackRegionUtil.vecToRegion(toNode.trackSingleGeometrySegment.parentAbsPos);
        outgoingByToRegion.computeIfAbsent(toRegion, k -> new HashSet<>()).add(from);

        TrackSingleGeometrySegment fromSeg = fromNode.trackSingleGeometrySegment;
        edge.coveringRegions.add(TrackRegionUtil.vecToRegion(fromSeg.absPos));
        edge.coveringRegions.add(TrackRegionUtil.vecToRegion(fromSeg.parentAbsPos));

        if (type == TrackEdge.EdgeType.GAP) {
            TrackSingleGeometrySegment toSeg = toNode.trackSingleGeometrySegment;
            edge.coveringRegions.add(TrackRegionUtil.vecToRegion(toSeg.absPos));
            edge.coveringRegions.add(TrackRegionUtil.vecToRegion(toSeg.parentAbsPos));

            Vec3d fp = new Vec3d(fromNode.point.x, fromNode.point.y, fromNode.point.z);
            Vec3d tp = new Vec3d(toNode.point.x,   toNode.point.y,   toNode.point.z);
            double len = fp.distanceTo(tp);
            int steps = Math.max(1, (int) Math.ceil(len / 8.0));
            for (int i = 0; i <= steps; i++) {
                double t = (double) i / steps;
                Vec3i sample = new Vec3i(
                        fp.x + (tp.x - fp.x) * t,
                        fp.y + (tp.y - fp.y) * t,
                        fp.z + (tp.z - fp.z) * t
                );
                edge.coveringRegions.add(TrackRegionUtil.vecToRegion(sample));
            }
        }

        for (long r : edge.coveringRegions) {
            edgesByRegion.computeIfAbsent(r, k -> new HashSet<>()).add(edge);
        }
    }

    protected void removeEdge(TrackEdge edge) {
        if (!edges.remove(edge)) return;

        List<TrackEdge> list = outgoing.get(edge.from);
        if (list != null) list.remove(edge);

        TrackNode fromNode = nodes.get(edge.from);
        TrackNode toNode = nodes.get(edge.to);
        if (fromNode != null && toNode != null) indexCircuitGap(edge, fromNode, toNode, false);
        if (toNode != null) {
            long toRegion = TrackRegionUtil.vecToRegion(toNode.trackSingleGeometrySegment.parentAbsPos);
            Set<TrackNodeId> set = outgoingByToRegion.get(toRegion);
            if (set != null) {
                List<TrackEdge> fromList = outgoing.get(edge.from);
                boolean stillHas = false;
                if (fromList != null) {
                    for (TrackEdge e : fromList) {
                        TrackNode eTo = nodes.get(e.to);
                        if (eTo == null) continue;
                        if (TrackRegionUtil.vecToRegion(eTo.trackSingleGeometrySegment.parentAbsPos) == toRegion) {
                            stillHas = true;
                            break;
                        }
                    }
                }
                if (!stillHas) {
                    set.remove(edge.from);
                    if (set.isEmpty()) outgoingByToRegion.remove(toRegion);
                }
            }
        }

        for (long r : edge.coveringRegions) {
            Set<TrackEdge> set = edgesByRegion.get(r);
            if (set != null) set.remove(edge);
        }
        edge.coveringRegions.clear();
    }

    private void removeSwitchesInRegion(long regionId, Vec3i relBlockPosOrNull) {
        Set<TrackNodeId> hubIds = switchHubIdsByRegion.get(regionId);
        if (hubIds == null) return;

        List<TrackNodeId> toRemove = new ArrayList<>();
        for (TrackNodeId hubId : hubIds) {
            SwitchInfo si = switchByHub.get(hubId);
            if (si == null) {
                toRemove.add(hubId);
                continue;
            }
            if (relBlockPosOrNull != null) {
                if (!TrackRegionUtil.toRegionBlockPos(si.blockPos).equals(relBlockPosOrNull)) continue;
            }
            toRemove.add(hubId);
        }

        for (TrackNodeId hubId : toRemove) {
            hubIds.remove(hubId);
            switchByHub.remove(hubId);
        }

        if (hubIds.isEmpty()) switchHubIdsByRegion.remove(regionId);
    }

    protected void removeTopologyFor(long regionId, Vec3i relBlockPos) {
        Set<TrackNodeId> regionNodes = nodeIdsByRegion.get(regionId);
        if (regionNodes == null) return;

        Set<TrackNodeId> affected = new HashSet<>();
        for (TrackNodeId id : regionNodes) {
            TrackNode node = nodes.get(id);
            if (node == null) continue;
            Vec3i parentAbs = node.trackSingleGeometrySegment.parentAbsPos;
            if (TrackRegionUtil.toRegionBlockPos(parentAbs).equals(relBlockPos)) {
                affected.add(id);
            }
        }
        if (affected.isEmpty()) return;

        Set<TrackEdge> toRemove = new HashSet<>();
        for (TrackNodeId id : affected) {
            List<TrackEdge> out = outgoing.get(id);
            if (out != null) toRemove.addAll(out);
        }

        Set<TrackNodeId> fromIds = outgoingByToRegion.get(regionId);
        if (fromIds != null) {
            for (TrackNodeId fromId : fromIds) {
                List<TrackEdge> list = outgoing.get(fromId);
                if (list == null) continue;
                for (TrackEdge e : list) {
                    if (affected.contains(e.to)) toRemove.add(e);
                }
            }
        }

        removeSwitchesInRegion(regionId, relBlockPos);

        for (TrackEdge e : toRemove) removeEdge(e);

        for (TrackNodeId id : affected) {
            removeNode(id);
            outgoing.remove(id);
        }
    }

    private void clearTopologyInRegion(long regionId) {
        Set<TrackNodeId> regionNodes = nodeIdsByRegion.get(regionId);
        if (regionNodes == null || regionNodes.isEmpty()) return;
        Set<TrackNodeId> regionNodesCopy = new HashSet<>(regionNodes);

        Set<TrackEdge> toRemove = new HashSet<>();
        for (TrackNodeId id : regionNodesCopy) {
            List<TrackEdge> out = outgoing.get(id);
            if (out != null) toRemove.addAll(out);
        }

        Set<TrackNodeId> fromIds = outgoingByToRegion.get(regionId);
        if (fromIds != null) {
            for (TrackNodeId fromId : fromIds) {
                List<TrackEdge> list = outgoing.get(fromId);
                if (list == null) continue;
                for (TrackEdge e : list) {
                    if (regionNodesCopy.contains(e.to)) toRemove.add(e);
                }
            }
        }

        removeSwitchesInRegion(regionId, null);

        for (TrackEdge e : toRemove) removeEdge(e);

        for (TrackNodeId id : regionNodesCopy) {
            removeNode(id);
            outgoing.remove(id);
        }
    }

    private void researchCrossRegionNeighbors(TrackRegion region) {
        Set<TrackMultiGeometrySegment> neighbors = new LinkedHashSet<>();
        for (TrackMultiGeometrySegment block : region.trackBlocks.values()) {
            for (Vec3i neighborPos : block.getConnectedMultiPositions()) {
                if (TrackRegionUtil.vecToRegion(neighborPos) == region.regionPos) continue;
                TrackMultiGeometrySegment neighbor = getTrackBlockLoaded(neighborPos);
                if (neighbor != null) neighbors.add(neighbor);
            }
        }
        researchBlocks(neighbors);
    }

    private void researchBlocks(Collection<TrackMultiGeometrySegment> blocks) {
        for (TrackMultiGeometrySegment block : blocks) {
            if (block.type.isSwitch() && block.paths.size() >= 2) {
                for (TrackSingleGeometrySegment straight : block.paths.get(0).values()) {
                    if (straight.pointsCache.size() <= 1) continue;
                    searchAndAddGap(straight, true);
                    searchAndAddGap(straight, false);
                }
                for (int pi = 1; pi < block.paths.size(); pi++) {
                    for (TrackSingleGeometrySegment turn : block.paths.get(pi).values()) {
                        if (turn.pointsCache.size() <= 1) continue;
                        searchAndAddGap(turn, false);
                    }
                }
            } else {
                for (Map<Gauge, TrackSingleGeometrySegment> branch : block.paths) {
                    for (TrackSingleGeometrySegment single : branch.values()) {
                        if (single.pointsCache.size() <= 1) continue;
                        searchAndAddGap(single, true);
                        searchAndAddGap(single, false);
                    }
                }
            }
        }
    }

    // neighbor connection
    private void researchNeighbors(Vec3i newAbsPos) {
        TrackMultiGeometrySegment newBlock = getTrackBlockLoaded(newAbsPos);
        if (newBlock == null) return;
        if (newBlock.paths.isEmpty()) return;

        double gaugeScale = newBlock.paths.get(0).values().iterator().next().gauge.scale();// well just use the first yet...
        int hori = Math.max((int) (gaugeScale * 2), 1);
        int vert = 1;

        Set<TrackMultiGeometrySegment> nearbyBlocks = new LinkedHashSet<>();
        Set<Vec3i> scanned = new HashSet<>();

        for (Vec3i rel : newBlock.getPositionsCache()) {
            Vec3i coverAbs = newAbsPos.add(rel);
            for (int x = -hori; x <= hori; x++) {
                for (int y = -vert; y <= vert; y++) {
                    for (int z = -hori; z <= hori; z++) {
                        Vec3i scan = coverAbs.add(x, y, z);
                        if (!scanned.add(scan)) continue;

                        List<Vec3i> parents = getParentsAt(scan);
                        if (parents == null) continue;
                        for (Vec3i parentAbs : parents) {
                            TrackMultiGeometrySegment block = getTrackBlockLoaded(parentAbs);
                            if (block != null) {
                                nearbyBlocks.add(block);
                            }
                        }
                    }
                }
            }
        }

        researchBlocks(nearbyBlocks);
    }

    // delta sync queue
    public void requestFullSync(long regionId) {
        synchronized (pendingFullSync) {
            pendingFullSync.add(regionId);
        }
    }

    private void queueDelta(long regionId, DeltaOp op) {
        synchronized (pendingDeltas) {
            pendingDeltas.computeIfAbsent(regionId, k -> new HashMap<>())
                    .put(op.regionBlockPos, op);
        }
    }

    // vehicle / map subscribe
    public void updateVehicleRefs(Map<UUID, VehicleRef> refs) {
        vehicleRefs.clear();
        vehicleRefs.putAll(refs);
    }

    public void handleClientMapRequest(Player player, List<Long> requestRegions) {
        if (!world.isServer) return;

        if (requestRegions == null || requestRegions.isEmpty()) {
            playerMapViewRegions.remove(player);
            return;
        }

        long currentTick = world.getTicks();
        Map<Long, Long> viewRegions = playerMapViewRegions.computeIfAbsent(player, p -> new HashMap<>());
        for (Long id : requestRegions) {
            viewRegions.put(id, currentTick + Config.ConfigRegion.unloadDelayTicks);
        }
        viewRegions.entrySet().removeIf(e -> e.getValue() < currentTick);
    }

    private Map<Long, Long> activeMapView(Player player) {
        long currentTick = world.getTicks();
        Map<Long, Long> mapView = playerMapViewRegions.get(player);
        if (mapView == null) return null;
        mapView.entrySet().removeIf(e -> e.getValue() < currentTick);
        return mapView.isEmpty() ? null : mapView;
    }

    public void updateClientVehicles(List<MapVehicle> vehicles) {
        if (!world.isClient) return;
        this.clientMapVehicles.clear();
        this.clientMapVehicles.addAll(vehicles);
    }

    public void handleVehicleRequest(Player player, int minX, int minZ, int maxX, int maxZ) {
        if (!world.isServer) return;

        List<MapVehicle> found = new ArrayList<>();
        for (Map.Entry<UUID, VehicleRef> entry : vehicleRefs.entrySet()) {
            VehicleRef ref = entry.getValue();
            if (ref.pos.x >= minX && ref.pos.x <= maxX && ref.pos.z >= minZ && ref.pos.z <= maxZ) {
                found.add(new MapVehicle(entry.getKey(), ref.pos, ref.locomotive));
            }
        }
        new VehicleSyncPacket(world, found).sendToPlayer(player);
    }
}
