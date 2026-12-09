package cam72cam.immersiverailroading.track.graph;

import cam72cam.immersiverailroading.Config;
import cam72cam.immersiverailroading.IRItems;
import cam72cam.immersiverailroading.items.ItemTrackCircuitMarker;
import cam72cam.immersiverailroading.net.offline.TrackCircuitMarkersPacket;
import cam72cam.immersiverailroading.net.offline.TrackCircuitOccupancyPacket;
import cam72cam.immersiverailroading.track.graph.TrackCircuitNetwork.Gap;
import cam72cam.immersiverailroading.track.graph.TrackCircuitNetwork.Span;
import cam72cam.immersiverailroading.track.graph.WorldData.CircuitLine;
import cam72cam.immersiverailroading.track.graph.WorldData.CircuitMarkerView;
import cam72cam.immersiverailroading.track.graph.WorldData.TrackCircuitState;
import cam72cam.mod.entity.Player;
import cam72cam.mod.item.ItemStack;
import cam72cam.mod.math.Vec3d;
import cam72cam.mod.math.Vec3i;
import cam72cam.mod.world.World;

import java.util.*;

final class TrackCircuitOverlay {
    static final double VIEW_RADIUS = 128;
    private static final int CELL_SHIFT = 5;
    private static final int SYNC_INTERVAL = 5;

    private final Map<Vec3i, List<CircuitMarkerView>> viewsByTrack = new HashMap<>();
    private final Map<Long, Set<CircuitMarkerView>> markerCells = new HashMap<>();
    private final Map<Span, List<CircuitLine>> spanLines = new HashMap<>();
    private final Map<Gap, CircuitLine> gapLines = new HashMap<>();
    private final Map<Long, Set<CircuitLine>> lineCells = new HashMap<>();

    private final Map<Player, Set<CircuitMarkerView>> sentMarkers = new HashMap<>();
    private final Map<Player, Set<CircuitLine>> sentLines = new HashMap<>();
    private List<CircuitMarkerView> clientMarkers = List.of();
    private List<CircuitLine> clientLines = List.of();

    void updateClientCircuitMarkers(List<CircuitMarkerView> markers) {
        clientMarkers = List.copyOf(markers);
    }

    void updateClientOccupiedCircuitLines(List<CircuitLine> lines) {
        clientLines = List.copyOf(lines);
    }

    Collection<CircuitMarkerView> getVisibleCircuitMarkers(Vec3d center, double radius) {
        double radiusSquared = radius * radius;
        return clientMarkers.stream().filter(view -> view.position().distanceToSquared(center) <= radiusSquared).toList();
    }

    List<CircuitLine> getVisibleOccupiedCircuitLines() {
        return clientLines;
    }

    CircuitMarkerView getCircuitMarkerView(WorldData data, World world, TrackCircuitMarker marker) {
        TrackCircuitMarker.Anchor anchor = marker.anchor();
        TrackSingleGeometrySegment segment = data.getCircuitSegment(anchor.path());
        int index = anchor.sampleIndex();
        if (segment == null || index >= segment.pointsCache.size()) return null;

        Vec3d sample = segment.pointsCache.get(index);
        Vec3d position = sample.add(segment.getPhysicalSampleOffset(world));
        int step = marker.side();
        if (step == 0) step = index == segment.pointsCache.size() - 1 ? -1 : 1;
        int neighbor = index + step;
        Vec3d direction = neighbor >= 0 && neighbor < segment.pointsCache.size()
                ? segment.pointsCache.get(neighbor).subtract(sample).normalize()
                : Vec3d.ZERO;
        return new CircuitMarkerView(marker, position, direction, TrackCircuitState.UNKNOWN);
    }

    void refreshCircuitViews(WorldData data, World world, Vec3i trackPos, Collection<TrackCircuitMarker> markers) {
        List<CircuitMarkerView> previous = viewsByTrack.remove(trackPos);
        if (previous != null) {
            for (CircuitMarkerView view : previous) {
                long cell = key(view.position());
                Set<CircuitMarkerView> entries = markerCells.get(cell);
                entries.remove(view);
                if (entries.isEmpty()) markerCells.remove(cell);
            }
        }
        if (markers.isEmpty()) return;

        List<CircuitMarkerView> views = new ArrayList<>();
        for (TrackCircuitMarker marker : markers) {
            CircuitMarkerView view = getCircuitMarkerView(data, world, marker);
            if (view == null) continue;
            views.add(view);
            markerCells.computeIfAbsent(key(view.position()), ignored -> new HashSet<>()).add(view);
        }
        if (!views.isEmpty()) viewsByTrack.put(trackPos, views);
    }

    void syncCircuitViews(WorldData data, World world, List<Player> players, TrackCircuitData trackCircuits) {
        if (world.getTicks() % SYNC_INTERVAL != 0
                || markerCells.isEmpty() && sentMarkers.isEmpty() && sentLines.isEmpty()) return;

        sentMarkers.keySet().retainAll(players);
        sentLines.keySet().retainAll(players);
        boolean overlayUpdated = false;
        for (Player player : players) {
            if (!holdsCircuitTool(player.getHeldItem(Player.Hand.PRIMARY))
                    && !holdsCircuitTool(player.getHeldItem(Player.Hand.SECONDARY))) {
                if (sentMarkers.remove(player) != null) new TrackCircuitMarkersPacket(world, List.of()).sendToPlayer(player);
                if (sentLines.remove(player) != null) new TrackCircuitOccupancyPacket(world, List.of()).sendToPlayer(player);
                continue;
            }

            if (!overlayUpdated) {
                update(data, world, trackCircuits.occupiedCoverage());
                overlayUpdated = true;
            }
            Vec3d center = player.getPosition();
            List<CircuitLine> occupiedLines = Config.ConfigDebug.offWorldPathing ? nearby(center, VIEW_RADIUS) : List.of();
            if (snapshotChanged(sentLines, player, occupiedLines)) {
                new TrackCircuitOccupancyPacket(world, occupiedLines).sendToPlayer(player);
            }
            List<CircuitMarkerView> nearby = nearbyMarkers(data, center);
            if (snapshotChanged(sentMarkers, player, nearby)) {
                new TrackCircuitMarkersPacket(world, nearby).sendToPlayer(player);
            }
        }
    }

    private List<CircuitMarkerView> nearbyMarkers(WorldData data, Vec3d center) {
        double radiusSquared = VIEW_RADIUS * VIEW_RADIUS;
        List<CircuitMarkerView> nearby = new ArrayList<>();
        for (int x = cell(center.x - VIEW_RADIUS); x <= cell(center.x + VIEW_RADIUS); x++) {
            for (int z = cell(center.z - VIEW_RADIUS); z <= cell(center.z + VIEW_RADIUS); z++) {
                for (CircuitMarkerView view : markerCells.getOrDefault(key(x, z), Set.of())) {
                    if (view.position().distanceToSquared(center) > radiusSquared) continue;
                    TrackCircuitMarker marker = view.marker();
                    TrackCircuitState state = marker.kind() == TrackCircuitMarker.Kind.RECEIVER
                            ? data.getTrackCircuitState(marker) : TrackCircuitState.UNKNOWN;
                    nearby.add(state == view.state() ? view : new CircuitMarkerView(marker, view.position(), view.direction(), state));
                }
            }
        }
        if (nearby.size() > TrackCircuitMarkersPacket.MAX_MARKERS) {
            nearby.sort(Comparator.comparingDouble((CircuitMarkerView view) -> view.position().distanceToSquared(center))
                    .thenComparing(CircuitMarkerView::marker, TrackCircuitData::compareCircuitMarkers));
            return nearby.subList(0, TrackCircuitMarkersPacket.MAX_MARKERS);
        }
        return nearby;
    }

    private static <T> boolean snapshotChanged(Map<Player, Set<T>> snapshots, Player player, List<T> entries) {
        Set<T> snapshot = new HashSet<>(entries);
        if (snapshot.equals(snapshots.getOrDefault(player, Set.of()))) return false;
        if (snapshot.isEmpty()) snapshots.remove(player);
        else snapshots.put(player, snapshot);
        return true;
    }

    private static boolean holdsCircuitTool(ItemStack stack) {
        return stack.is(IRItems.ITEM_LARGE_WRENCH) || ItemTrackCircuitMarker.isMarker(stack);
    }

    void invalidateGeometry() {
        spanLines.clear();
        gapLines.clear();
        lineCells.clear();
    }

    void update(WorldData data, World world, TrackCircuitData.OccupiedCoverage coverage) {
        boolean changed = spanLines.keySet().retainAll(coverage.spans());
        changed |= gapLines.keySet().retainAll(coverage.gaps());
        for (Span span : coverage.spans()) {
            if (spanLines.containsKey(span)) continue;
            TrackSingleGeometrySegment segment = data.getCircuitSegment(span.path());
            if (segment == null || span.maxSample() >= segment.pointsCache.size()) continue;
            Vec3d offset = segment.getPhysicalSampleOffset(world);
            Vec3d start = segment.pointsCache.get(span.minSample()).add(offset);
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
            Vec3d start = data.getCircuitSamplePosition(gap.first());
            Vec3d end = data.getCircuitSamplePosition(gap.second());
            if (start == null || end == null) continue;
            gapLines.put(gap, new CircuitLine(start, end));
            changed = true;
        }

        if (changed) {
            lineCells.clear();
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
                for (CircuitLine line : lineCells.getOrDefault(key(x, z), Set.of())) {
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
                lineCells.computeIfAbsent(key(x, z), ignored -> new HashSet<>()).add(line);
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

    private static long key(Vec3d position) {
        return key(cell(position.x), cell(position.z));
    }

    private static long key(int x, int z) {
        return ((long) x << 32) | (z & 0xFFFFFFFFL);
    }
}
