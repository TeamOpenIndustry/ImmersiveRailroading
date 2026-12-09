package cam72cam.immersiverailroading.track.graph;

import cam72cam.immersiverailroading.Config;
import cam72cam.immersiverailroading.ImmersiveRailroading;
import cam72cam.immersiverailroading.library.Gauge;
import cam72cam.immersiverailroading.library.SwitchState;
import cam72cam.immersiverailroading.net.offline.TrackRegionDeltaPacket.DeltaOp;
import cam72cam.immersiverailroading.net.offline.VehicleSyncPacket;
import cam72cam.mod.entity.Player;
import cam72cam.mod.math.Vec3i;
import cam72cam.mod.math.Vec3d;
import cam72cam.mod.world.World;

import java.io.File;
import java.io.IOException;
import java.util.*;

import static cam72cam.immersiverailroading.track.graph.TrackRegionUtil.vecToRegion;

public class WorldData {
    private final World world;
    private final File directory;
    private final Map<Long, TrackRegion> regions;

    private final static Map<World, WorldData> LOADED = new HashMap<>();

    final TrackTopology topology;
    public final Map<Long, Map<Vec3i, List<Vec3i>>> trackBlockParentsByRegion = new HashMap<>();

    // region load/unload frequency
    private final Map<Long, Integer> regionCooldown = new HashMap<>();
    private int regionRefreshCounter = 0;

    private final TrackRegionSync regionSync;

    // trains
    private final Map<UUID, VehicleRef> vehicleRefs = new HashMap<>();
    public List<MapVehicle> clientMapVehicles = new ArrayList<>();

    public static final double CIRCUIT_MARKER_VIEW_RADIUS = TrackCircuitOverlay.VIEW_RADIUS;
    private final TrackCircuitOverlay circuitOverlay = new TrackCircuitOverlay();
    private final TrackCircuitData trackCircuits;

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

    // construction
    private WorldData(World world, File worldDirectory) {
        this.world = world;
        this.directory = worldDirectory;
        this.regions = new HashMap<>();
        this.regionSync = new TrackRegionSync(this, world);
        this.trackCircuits = new TrackCircuitData(this, world, worldDirectory, circuitOverlay);
        this.topology = new TrackTopology(this, world, trackCircuits);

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
                if (world != null && world.isServer) trackCircuits.refreshCircuitViews(parentAbs);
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

    void markRegionDirty(Vec3i pos) {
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

    // region getter
    public Map<Long, TrackRegion> getRegions() {
        return regions;
    }

    public boolean hasRegion(long id) {
        return regions.containsKey(id);
    }

    File regionFile(long region) {
        if (directory == null) return null;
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
        Map<TrackCircuitMarker, Vec3d> previousSamples = world.isServer
                ? trackCircuits.beforeTrackChange(pos, old, block) : Map.of();
        if (old != null) {
            topology.disconnectTrack(pos, old);
            removeTrackBlockFromParents(pos, old);
            topology.removeTrack(regionId, TrackRegionUtil.toRegionBlockPos(pos));
        }

        region.setTrackBlock(pos, block);
        addTrackBlockToParents(pos, block);

        if (world.isServer || Config.ConfigRegion.clientBuildTopo) {
            topology.buildTrack(block);
            topology.researchNeighbors(pos);
        }

        if (world.isServer) {
            trackCircuits.afterTrackChange(pos, block, previousSamples);
            regionSync.queueDelta(regionId, DeltaOp.put(TrackRegionUtil.toRegionBlockPos(pos), block));
        }
    }

    public boolean removeTrackBlock(Vec3i pos) {
        long regionId = vecToRegion(pos);
        TrackRegion region = getRegionById(regionId, false);
        if (region == null) return false;

        TrackMultiGeometrySegment old = region.getTrackBlock(pos);
        if (!region.removeTrackBlock(pos)) return false;

        if (world.isServer) trackCircuits.trackRemoved(pos, old);
        if (old != null) {
            topology.disconnectTrack(pos, old);
            removeTrackBlockFromParents(pos, old);
        }
        topology.removeTrack(regionId, TrackRegionUtil.toRegionBlockPos(pos));

        if (world.isServer) {
            regionSync.queueDelta(regionId, DeltaOp.remove(TrackRegionUtil.toRegionBlockPos(pos)));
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
            regionSync.queueDelta(regionId, DeltaOp.switchState(TrackRegionUtil.toRegionBlockPos(pos), switchState, offline, currentTime));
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
                if (world != null && world.isServer) trackCircuits.indexSegment(parentAbs, single);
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

    public record CircuitMarkerView(TrackCircuitMarker marker, Vec3d position, Vec3d direction, TrackCircuitState state) {}

    public record CircuitLine(Vec3d start, Vec3d end) {}

    public TrackCircuitMarker getCircuitMarker(TrackCircuitMarker.Anchor anchor, TrackCircuitMarker.Kind kind) {
        return trackCircuits.get(anchor, kind);
    }

    public TrackCircuitState getTrackCircuitState(TrackCircuitMarker receiver) {
        return trackCircuits.queryState(receiver);
    }

    public TrackCircuitNetwork.Status getTrackCircuitTopologyStatus(TrackCircuitMarker receiver) {
        return trackCircuits.status(receiver);
    }

    public boolean placeCircuitMarker(TrackCircuitMarker marker) {
        return trackCircuits.placeMarker(marker);
    }

    public TrackCircuitMarker removeNearestCircuitMarker(Vec3i clickedBlock, Vec3d hit, double radius) {
        return trackCircuits.removeNearestMarker(clickedBlock, hit, radius);
    }

    public void updateClientOccupiedCircuitLines(List<CircuitLine> lines) {
        if (world.isClient) circuitOverlay.updateClientOccupiedCircuitLines(lines);
    }

    public List<CircuitLine> getVisibleOccupiedCircuitLines() {
        return circuitOverlay.getVisibleOccupiedCircuitLines();
    }

    public CircuitMarkerView getCircuitMarkerView(TrackCircuitMarker marker) {
        return circuitOverlay.getCircuitMarkerView(this, world, marker);
    }

    public void updateClientCircuitMarkers(List<CircuitMarkerView> markers) {
        if (world.isClient) circuitOverlay.updateClientCircuitMarkers(markers);
    }

    public Collection<CircuitMarkerView> getVisibleCircuitMarkers(Vec3d center, double radius) {
        return circuitOverlay.getVisibleCircuitMarkers(center, radius);
    }

    public TrackSingleGeometrySegment getCircuitSegment(TrackCircuitMarker.Path path) {
        TrackMultiGeometrySegment block = getTrackBlockLoaded(path.trackPos());
        if (block == null || path.pathIndex() >= block.paths.size()) return null;
        for (TrackSingleGeometrySegment segment : block.paths.get(path.pathIndex()).values()) {
            if (segment.gauge.value() == path.gauge()) return segment;
        }
        return null;
    }

    Vec3d getCircuitSamplePosition(TrackCircuitMarker.Anchor anchor) {
        TrackSingleGeometrySegment segment = getCircuitSegment(anchor.path());
        if (segment == null || anchor.sampleIndex() >= segment.pointsCache.size()) return null;
        return segment.pointsCache.get(anchor.sampleIndex()).add(segment.getPhysicalSampleOffset(world));
    }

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
                if (world != null && world.isServer) trackCircuits.refreshCircuitViews(parentAbs);
            }

            topology.restoreRegion(region);
            trackCircuits.regionLoaded();
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    private void unloadRegion(long r) {
        TrackRegion region = regions.get(r);
        if (region == null) return;

        clearRegionIndexes(region);
        regionSync.discardPending(r);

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

    private void clearRegionIndexes(TrackRegion region) {
        topology.clearRegion(region.regionPos);
        for (Map.Entry<Vec3i, TrackMultiGeometrySegment> entry : region.trackBlocks.entrySet()) {
            removeTrackBlockFromParents(region.toBlockPos(entry.getKey()), entry.getValue());
        }
    }

    public void clientUnloadRegion(long id) {
        synchronized (regions) {
            TrackRegion region = regions.get(id);
            if (region == null) return;
            clearRegionIndexes(region);
            regions.remove(id);
        }
    }

    public void clientLoadRegion(long id, TrackRegion region) {
        synchronized (regions) {
            TrackRegion previous = regions.get(id);
            if (previous != null) clearRegionIndexes(previous);
            regions.put(id, region);
        }

        for (Map.Entry<Vec3i, TrackMultiGeometrySegment> e : region.trackBlocks.entrySet()) {
            addTrackBlockToParents(region.toBlockPos(e.getKey()), e.getValue());
        }

        if (!Config.ConfigRegion.clientBuildTopo) return;

        topology.restoreRegion(region);
    }

    // server tick
    private void tick() {
        if (!world.isServer) {
            return;
        }

        List<Player> players = world.getEntities(Player.class);

        regionSync.updateSubscriptions(players);

        trackCircuits.tick();
        circuitOverlay.syncCircuitViews(this, world, players, trackCircuits);
        regionSync.flushUpdates();

        if (++regionRefreshCounter >= Config.ConfigRegion.refreshIntervalTicks) {
            regionRefreshCounter = 0;
            refreshRegions();
        }
    }

    private void refreshRegions() {
        Set<Long> required = computeRequiredRegions();

        for (long r : required) {
            ensureRegionLoaded(r);
        }

        for (long r : new ArrayList<>(regions.keySet())) {
            if (required.contains(r) || trackCircuits.keepsRegionLoaded(r)) {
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
            required.addAll(TrackRegionUtil.regionsInRadius(player.getPosition(), Config.ConfigRegion.playerRadius));

            required.addAll(regionSync.activeMapRegions(player));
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
                TrackNode fromNode = topology.getNode(ref.lastFrontEdge.from);
                TrackNode toNode = topology.getNode(ref.lastFrontEdge.to);
                if (fromNode != null && toNode != null) {
                    addToBfs(fromNode.trackSingleGeometrySegment.parentAbsPos, queue, depths);
                    addToBfs(toNode.trackSingleGeometrySegment.parentAbsPos, queue, depths);
                }
            }
            if (ref.lastRearEdge != null) {
                TrackNode fromNode = topology.getNode(ref.lastRearEdge.from);
                TrackNode toNode = topology.getNode(ref.lastRearEdge.to);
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

    public TrackNode getTrackNode(TrackNodeId id) {
        return topology.getNode(id);
    }

    /** Returns a read-only view of the edges in the currently loaded topology. */
    public Set<TrackEdge> getTrackEdges() {
        return topology.getEdges();
    }

    public void buildAll() {
        for (TrackRegion region : regions.values()) {
            topology.buildRegion(region);
        }
    }

    public void requestFullSync(long regionId) {
        regionSync.requestFullSync(regionId);
    }

    public void handleClientMapRequest(Player player, List<Long> requestRegions) {
        if (world.isServer) regionSync.updateMapView(player, requestRegions);
    }

    // vehicle / map sync
    public void updateVehicleRefs(Map<UUID, VehicleRef> refs) {
        vehicleRefs.clear();
        vehicleRefs.putAll(refs);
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
