package cam72cam.immersiverailroading.track.graph;

import cam72cam.immersiverailroading.physics.TickPos;
import cam72cam.immersiverailroading.track.VecYPR;
import cam72cam.mod.math.Vec3i;

import java.util.*;

public final class VehicleData {
    private static final int NEIGHBOR_DEPTH = 2;

    /** Consecutive IR physics ticks only. Never advances the simulation or retains the stock. */
    public record Motion(int firstTick, List<VecYPR> poses) {
        public static final int MAX_POSES = 10;
        public static final Motion STILL = new Motion(0, List.of());

        public Motion {
            if (poses.size() > MAX_POSES) throw new IllegalArgumentException("Excess vehicle poses");
            poses = List.copyOf(poses);
        }

        public static Motion capture(List<TickPos> positions) {
            if (positions.size() < 2) return STILL;
            TickPos first = positions.get(0);
            int count = 1;
            boolean changed = false;
            while (count < positions.size() && count < MAX_POSES) {
                TickPos p = positions.get(count);
                if (p.tickID != first.tickID + count) break;
                changed |= p.position.distanceToSquared(first.position) > 1e-10 || p.rotationYaw != first.rotationYaw
                        || p.rotationPitch != first.rotationPitch || p.rotationRoll != first.rotationRoll;
                count++;
            }
            if (!changed) return STILL;
            List<VecYPR> poses = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                TickPos p = positions.get(i);
                poses.add(new VecYPR(p.position, p.rotationYaw, p.rotationPitch, p.rotationRoll));
            }
            return new Motion(first.tickID, poses);
        }
    }

    public record VehicleRef(VecYPR pos, TrackEdge lastFrontEdge, TrackEdge lastRearEdge, boolean locomotive,
                             String defID, String texture, Motion motion) {}

    public record MapVehicle(UUID id, VecYPR pos, boolean locomotive, String defID, String texture, Motion motion) {
        public MapVehicle(UUID id, VecYPR pos, boolean locomotive, String defID) {
            this(id, pos, locomotive, defID, "", Motion.STILL);
        }
    }
    private final Map<UUID, VehicleRef> refs = new HashMap<>();
    private List<MapVehicle> mapVehicles = List.of();
    // The world view and the map can request different rectangles at the same time.
    private List<MapVehicle> viewVehicles = List.of();

    public List<MapVehicle> getViewVehicles() {
        return viewVehicles;
    }

    public void updateViewVehicles(List<MapVehicle> vehicles) {
        viewVehicles = List.copyOf(vehicles);
    }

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
                found.add(new MapVehicle(entry.getKey(), ref.pos, ref.locomotive, ref.defID, ref.texture, ref.motion));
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
