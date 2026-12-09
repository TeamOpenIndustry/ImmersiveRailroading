package cam72cam.immersiverailroading.track.graph;

import cam72cam.immersiverailroading.net.offline.TrackCircuitOccupancyPacket;
import cam72cam.immersiverailroading.track.graph.TrackCircuitNetwork.Gap;
import cam72cam.immersiverailroading.track.graph.TrackCircuitNetwork.Span;
import cam72cam.immersiverailroading.track.graph.WorldData.CircuitLine;
import cam72cam.immersiverailroading.util.TrackSnapUtil;
import cam72cam.mod.math.Vec3d;
import cam72cam.mod.world.World;

import java.util.*;

final class TrackCircuitOverlay {
    private static final int CELL_SHIFT = 5;

    private final Map<Span, List<CircuitLine>> spanLines = new HashMap<>();
    private final Map<Gap, CircuitLine> gapLines = new HashMap<>();
    private final Map<Long, Set<CircuitLine>> cells = new HashMap<>();

    void invalidateGeometry() {
        spanLines.clear();
        gapLines.clear();
        cells.clear();
    }

    void update(WorldData data, World world, TrackCircuitData.OccupiedCoverage coverage) {
        boolean changed = spanLines.keySet().retainAll(coverage.spans());
        changed |= gapLines.keySet().retainAll(coverage.gaps());
        for (Span span : coverage.spans()) {
            if (spanLines.containsKey(span)) continue;
            TrackSingleGeometrySegment segment = data.getCircuitSegment(span.path());
            if (segment == null || span.maxSample() >= segment.pointsCache.size()) continue;
            Vec3d start = TrackSnapUtil.getCircuitSamplePosition(data, world, span.path().at(span.minSample()));
            if (start == null) continue;
            Vec3d offset = start.subtract(segment.pointsCache.get(span.minSample()));
            List<CircuitLine> lines = new ArrayList<>(span.maxSample() - span.minSample());
            for (int i = span.minSample() + 1; i <= span.maxSample(); i++) {
                Vec3d end = segment.pointsCache.get(i).add(offset);
                if (start.distanceToSquared(end) > 1e-12) lines.add(new CircuitLine(start, end));
                start = end;
            }
            spanLines.put(span, lines);
            changed = true;
        }

        for (Gap gap : coverage.gaps()) {
            if (gap.length() <= 1e-6 || gapLines.containsKey(gap)) continue;
            Vec3d start = TrackSnapUtil.getCircuitSamplePosition(data, world, gap.first());
            Vec3d end = TrackSnapUtil.getCircuitSamplePosition(data, world, gap.second());
            if (start == null || end == null) continue;
            gapLines.put(gap, new CircuitLine(start, end));
            changed = true;
        }

        if (changed) {
            cells.clear();
            for (List<CircuitLine> lines : spanLines.values()) {
                for (CircuitLine line : lines) index(line);
            }
            for (CircuitLine line : gapLines.values()) index(line);
        }
    }

    List<CircuitLine> nearby(Vec3d center, double radius) {
        Set<CircuitLine> found = new HashSet<>();
        double limit = radius * radius;
        for (int x = cell(center.x - radius); x <= cell(center.x + radius); x++) {
            for (int z = cell(center.z - radius); z <= cell(center.z + radius); z++) {
                for (CircuitLine line : cells.getOrDefault(key(x, z), Set.of())) {
                    if (distanceSquared(center, line) <= limit) found.add(line);
                }
            }
        }

        List<CircuitLine> nearby = new ArrayList<>(found);
        if (nearby.size() > TrackCircuitOccupancyPacket.MAX_LINES) {
            nearby.sort(Comparator.comparingDouble(line -> distanceSquared(center, line)));
            nearby = nearby.subList(0, TrackCircuitOccupancyPacket.MAX_LINES);
        }
        return nearby;
    }

    private void index(CircuitLine line) {
        Vec3d start = line.start();
        Vec3d end = line.end();
        for (int x = cell(Math.min(start.x, end.x)); x <= cell(Math.max(start.x, end.x)); x++) {
            for (int z = cell(Math.min(start.z, end.z)); z <= cell(Math.max(start.z, end.z)); z++) {
                cells.computeIfAbsent(key(x, z), ignored -> new HashSet<>()).add(line);
            }
        }
    }

    static double distanceSquared(Vec3d point, CircuitLine line) {
        Vec3d vector = line.end().subtract(line.start());
        Vec3d fromStart = point.subtract(line.start());
        double projection = fromStart.dotProduct(vector);
        if (projection <= 0) return fromStart.lengthSquared();
        double lengthSquared = vector.lengthSquared();
        if (projection >= lengthSquared) return point.distanceToSquared(line.end());
        return fromStart.subtract(vector.scale(projection / lengthSquared)).lengthSquared();
    }

    private static int cell(double coordinate) {
        return ((int) Math.floor(coordinate)) >> CELL_SHIFT;
    }

    private static long key(int x, int z) {
        return ((long) x << 32) | (z & 0xFFFFFFFFL);
    }
}
