package cam72cam.immersiverailroading.track.graph;

import cam72cam.mod.math.Vec3d;
import cam72cam.mod.math.Vec3i;

import java.util.*;

public final class VehicleData {
    private static final int NEIGHBOR_DEPTH = 2;

    public record VehicleRef(Vec3d pos, TrackEdge lastFrontEdge, TrackEdge lastRearEdge, boolean locomotive) {}

    public record MapVehicle(UUID id, Vec3d pos, boolean locomotive) {}

    private final Map<UUID, VehicleRef> refs = new HashMap<>();
    private List<MapVehicle> mapVehicles = List.of();

    VehicleData() {}

    public void updateRefs(Map<UUID, VehicleRef> refs) {
        this.refs.clear();
        this.refs.putAll(refs);
    }

    public List<MapVehicle> getMapVehicles() {
        return mapVehicles;
    }

    public void updateMapVehicles(List<MapVehicle> vehicles) {
        mapVehicles = List.copyOf(vehicles);
    }

    public List<MapVehicle> findMapVehicles(int minX, int minZ, int maxX, int maxZ) {
        List<MapVehicle> found = new ArrayList<>();
        for (Map.Entry<UUID, VehicleRef> entry : refs.entrySet()) {
            VehicleRef ref = entry.getValue();
            if (ref.pos.x >= minX && ref.pos.x <= maxX && ref.pos.z >= minZ && ref.pos.z <= maxZ) {
                found.add(new MapVehicle(entry.getKey(), ref.pos, ref.locomotive));
            }
        }
        return found;
    }

    void addRequiredRegions(WorldData data, Set<Long> required) {
        if (refs.isEmpty()) return;

        Queue<Vec3i> queue = new ArrayDeque<>();
        Map<Vec3i, Integer> depths = new HashMap<>();
        for (VehicleRef ref : refs.values()) {
            required.add(TrackRegionUtil.vecToRegion(new Vec3i(ref.pos)));
            addEdgeParents(data, ref.lastFrontEdge, queue, depths);
            addEdgeParents(data, ref.lastRearEdge, queue, depths);
        }

        while (!queue.isEmpty()) {
            Vec3i parent = queue.remove();
            int depth = depths.get(parent);
            required.add(TrackRegionUtil.vecToRegion(parent));
            if (depth == NEIGHBOR_DEPTH) continue;

            // Include cold neighbors in the result. WorldData loads the resulting regions after this walk.
            TrackMultiGeometrySegment block = data.getTrackBlockLoaded(parent);
            if (block == null) continue;
            for (Vec3i neighbor : block.getConnectedMultiPositions()) {
                if (depths.putIfAbsent(neighbor, depth + 1) == null) queue.add(neighbor);
            }
        }
    }

    private static void addEdgeParents(WorldData data, TrackEdge edge, Queue<Vec3i> queue, Map<Vec3i, Integer> depths) {
        if (edge == null) return;
        TrackNode from = data.getTrackNode(edge.from);
        TrackNode to = data.getTrackNode(edge.to);
        if (from == null || to == null) return;

        Vec3i fromParent = from.trackSingleGeometrySegment.parentAbsPos;
        Vec3i toParent = to.trackSingleGeometrySegment.parentAbsPos;
        if (depths.putIfAbsent(fromParent, 0) == null) queue.add(fromParent);
        if (depths.putIfAbsent(toParent, 0) == null) queue.add(toParent);
    }
}
