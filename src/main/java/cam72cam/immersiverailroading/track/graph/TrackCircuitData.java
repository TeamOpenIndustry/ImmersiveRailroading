package cam72cam.immersiverailroading.track.graph;

import cam72cam.immersiverailroading.Config;
import cam72cam.immersiverailroading.ImmersiveRailroading;
import cam72cam.immersiverailroading.entity.EntityCoupleableRollingStock;
import cam72cam.immersiverailroading.library.Gauge;
import cam72cam.immersiverailroading.track.graph.WorldData.CircuitMarkerRemoval;
import cam72cam.immersiverailroading.track.graph.WorldData.TrackCircuitState;
import cam72cam.immersiverailroading.tile.TileRail;
import cam72cam.immersiverailroading.track.graph.TrackCircuitMarker.Anchor;
import cam72cam.immersiverailroading.track.graph.TrackCircuitMarker.Attachment;
import cam72cam.immersiverailroading.track.graph.TrackCircuitMarker.Kind;
import cam72cam.immersiverailroading.track.graph.TrackCircuitMarker.Path;
import cam72cam.immersiverailroading.util.TrackSnapUtil;
import cam72cam.immersiverailroading.util.VecUtil;
import cam72cam.mod.entity.EntityPool;
import cam72cam.mod.entity.ModdedEntity;
import cam72cam.mod.math.Vec3d;
import cam72cam.mod.math.Vec3i;
import cam72cam.mod.world.World;

import java.io.File;
import java.util.*;

import static cam72cam.immersiverailroading.track.graph.TrackRegionUtil.vecToRegion;

final class TrackCircuitData {
    private static final int SEARCH_BUDGET = 128;

    private final WorldData data;
    private final World world;
    private final TrackCircuitOverlay overlay;

    private final Map<Path, Set<TrackEdge>> circuitGapEdges = new HashMap<>();
    private final Map<Path, Set<Long>> circuitPathRegions = new HashMap<>();
    private final Map<Long, Set<Long>> circuitRegionOwners = new HashMap<>();
    private final Set<Long> searchRegions = new HashSet<>();
    private final Set<Long> circuitUnreadableRegions = new HashSet<>();
    private int circuitRegionLoadsLeft = 1;
    private boolean circuitOccupancyDirty;

    private final Map<Path, Set<TrackCircuitMarker>> markers = new HashMap<>();
    private final Map<Vec3i, Set<Path>> pathsByTrack = new HashMap<>();
    private final Set<TrackCircuitMarker> receivers = new HashSet<>();
    private final Set<TrackCircuitMarker> pending = new LinkedHashSet<>();
    private final Map<TrackCircuitMarker, Compiled> compiled = new HashMap<>();
    private final Map<Vec3i, Set<Compiled>> dependents = new HashMap<>();
    private final Map<Long, Set<Compiled>> regionDependents = new HashMap<>();
    private final Map<Path, List<Coverage>> coverage = new HashMap<>();
    private final Map<TrackCircuitNetwork.Gap, Set<Compiled>> gapCoverage = new HashMap<>();
    private final Set<Compiled> occupied = new HashSet<>();
    private Set<Long> uncertainRegions = Set.of();
    private TrackCircuitMarker currentReceiver;
    private TrackCircuitNetwork.Search search;
    private double currentLimit = -1;

    TrackCircuitData(WorldData data, World world, TrackCircuitOverlay overlay) {
        this.data = data;
        this.world = world;
        this.overlay = overlay;
    }

    void loadRegionMarkers(TrackRegion region) {
        Map<Path, Set<TrackCircuitMarker>> byPath = new HashMap<>();
        for (TrackCircuitMarker marker : region.circuitMarkers()) {
            byPath.computeIfAbsent(marker.anchor().path(), ignored -> new HashSet<>()).add(marker);
        }
        for (Vec3i relative : region.trackBlocks.keySet()) {
            Set<Path> previous = pathsByTrack.get(region.toBlockPos(relative));
            if (previous == null) continue;
            for (Path path : previous) byPath.putIfAbsent(path, Set.of());
        }
        byPath.forEach(this::replaceIndexedMarkers);
    }

    Collection<TrackCircuitMarker> markers(Path path) {
        return Collections.unmodifiableSet(markers.getOrDefault(path, Set.of()));
    }

    Collection<TrackCircuitMarker> markers(Vec3i trackPos) {
        Set<Path> paths = pathsByTrack.get(trackPos);
        if (paths == null) return List.of();
        List<TrackCircuitMarker> result = new ArrayList<>();
        for (Path path : paths) result.addAll(markers(path));
        return result;
    }

    TrackCircuitMarker get(Anchor anchor, Kind kind) {
        for (TrackCircuitMarker marker : markers(anchor.path())) {
            if (marker.kind() == kind && marker.anchor().equals(anchor)) return marker;
        }
        return null;
    }

    private void replaceIndexedMarkers(Path path, Set<TrackCircuitMarker> next) {
        Set<TrackCircuitMarker> previous = markers.getOrDefault(path, Set.of());
        if (previous.equals(next)) return;

        for (TrackCircuitMarker marker : previous) {
            if (!next.contains(marker)) {
                receivers.remove(marker);
                pending.remove(marker);
            }
        }
        if (next.isEmpty()) {
            markers.remove(path);
            Set<Path> paths = pathsByTrack.get(path.trackPos());
            paths.remove(path);
            if (paths.isEmpty()) pathsByTrack.remove(path.trackPos());
        } else {
            markers.put(path, Set.copyOf(next));
            pathsByTrack.computeIfAbsent(path.trackPos(), ignored -> new HashSet<>()).add(path);
            for (TrackCircuitMarker marker : next) {
                if (marker.kind() == Kind.RECEIVER && receivers.add(marker)) pending.add(marker);
            }
        }
        invalidate(path.trackPos());
    }

    private void publish(TrackRegion region, Path path, Set<TrackCircuitMarker> next) {
        region.setCircuitMarkers(path, next);
        if (markers(path).equals(next)) return;
        replaceIndexedMarkers(path, next);
        refreshCircuitViews(path.trackPos());
    }

    void invalidate(Vec3i trackPos) {
        Set<Compiled> stale = dependents.get(trackPos);
        if (stale != null) {
            for (Compiled circuit : new ArrayList<>(stale)) discard(circuit);
        }
        cancelSearch();
    }

    void invalidateRegion(long region) {
        Set<Compiled> stale = regionDependents.get(region);
        if (stale != null) {
            for (Compiled circuit : new ArrayList<>(stale)) discard(circuit);
        }
    }

    boolean observesRegion(long region) {
        return regionDependents.containsKey(region);
    }

    private void cancelSearch() {
        if (currentReceiver != null && receivers.contains(currentReceiver)) pending.add(currentReceiver);
        currentReceiver = null;
        search = null;
    }

    boolean keepsRegionLoaded(long regionId) {
        return search != null && searchRegions.contains(regionId);
    }

    boolean hasCoverage() {
        return !coverage.isEmpty() || !gapCoverage.isEmpty();
    }

    void compilePending(TrackCircuitNetwork.Access access, double limit) {
        if (receivers.isEmpty()) return;
        if (currentLimit != limit) {
            for (Compiled circuit : new HashSet<>(compiled.values())) discard(circuit);
            cancelSearch();
            currentLimit = limit;
        }
        if (search == null) {
            searchRegions.clear();
            Iterator<TrackCircuitMarker> iterator = pending.iterator();
            if (!iterator.hasNext()) return;
            currentReceiver = iterator.next();
            iterator.remove();
            search = new TrackCircuitNetwork.Search(currentReceiver, limit);
        }
        TrackCircuitNetwork.Search active = search;
        TrackCircuitNetwork.Result result = active.step(access, SEARCH_BUDGET);
        if (search != active || result == null) return;

        Set<TrackCircuitMarker> outputs = new HashSet<>();
        outputs.add(currentReceiver);
        if (result.status() == TrackCircuitNetwork.Status.READY) {
            for (TrackCircuitMarker receiver : result.receivers()) {
                if (receivers.contains(receiver)) outputs.add(receiver);
            }
        }
        Set<Vec3i> tracks = new HashSet<>();
        tracks.add(currentReceiver.anchor().trackPos());
        for (Path path : result.paths()) tracks.add(path.trackPos());
        Compiled circuit = new Compiled(result, tracks, outputs, Set.copyOf(searchRegions));
        Set<Compiled> superseded = new HashSet<>();
        for (TrackCircuitMarker receiver : outputs) {
            Compiled previous = compiled.get(receiver);
            if (previous != null && superseded.add(previous)) discard(previous);
        }
        for (TrackCircuitMarker receiver : outputs) {
            compiled.put(receiver, circuit);
            pending.remove(receiver);
        }
        for (Vec3i track : tracks) dependents.computeIfAbsent(track, ignored -> new HashSet<>()).add(circuit);
        for (long region : circuit.regions) regionDependents.computeIfAbsent(region, ignored -> new HashSet<>()).add(circuit);
        if (result.status() == TrackCircuitNetwork.Status.READY) {
            for (TrackCircuitNetwork.Span span : result.spans()) {
                coverage.computeIfAbsent(span.path(), ignored -> new ArrayList<>()).add(new Coverage(circuit, span));
            }
            for (TrackCircuitNetwork.Gap gap : result.gaps()) {
                gapCoverage.computeIfAbsent(gap, ignored -> new HashSet<>()).add(circuit);
            }
        }
        search = null;
        currentReceiver = null;
        searchRegions.clear();
    }

    private void discard(Compiled circuit) {
        for (TrackCircuitMarker receiver : circuit.outputs) {
            if (compiled.remove(receiver, circuit) && receivers.contains(receiver)) pending.add(receiver);
        }
        for (Vec3i track : circuit.tracks) {
            Set<Compiled> values = dependents.get(track);
            values.remove(circuit);
            if (values.isEmpty()) dependents.remove(track);
        }
        for (long region : circuit.regions) {
            Set<Compiled> values = regionDependents.get(region);
            values.remove(circuit);
            if (values.isEmpty()) regionDependents.remove(region);
        }
        if (circuit.result.status() == TrackCircuitNetwork.Status.READY) {
            for (TrackCircuitNetwork.Span span : circuit.result.spans()) {
                List<Coverage> spans = coverage.get(span.path());
                spans.remove(new Coverage(circuit, span));
                if (spans.isEmpty()) coverage.remove(span.path());
            }
            for (TrackCircuitNetwork.Gap gap : circuit.result.gaps()) {
                Set<Compiled> values = gapCoverage.get(gap);
                values.remove(circuit);
                if (values.isEmpty()) gapCoverage.remove(gap);
            }
        }
        occupied.remove(circuit);
    }

    void resetOccupancy() {
        occupied.clear();
        uncertainRegions = new HashSet<>();
    }

    void markUncertain(long region) {
        uncertainRegions.add(region);
    }

    void occupy(Path path, double low, double high) {
        List<Coverage> spans = coverage.get(path);
        if (spans == null) return;
        for (Coverage entry : spans) {
            if (entry.span.minSample() <= high && entry.span.maxSample() >= low) occupied.add(entry.circuit);
        }
    }

    void occupy(TrackCircuitNetwork.Gap gap) {
        Set<Compiled> circuits = gapCoverage.get(gap);
        if (circuits != null) occupied.addAll(circuits);
    }

    record OccupiedCoverage(Set<TrackCircuitNetwork.Span> spans, Set<TrackCircuitNetwork.Gap> gaps) {}

    OccupiedCoverage occupiedCoverage() {
        Set<TrackCircuitNetwork.Span> spans = new HashSet<>();
        Set<TrackCircuitNetwork.Gap> gaps = new HashSet<>();
        for (Compiled circuit : occupied) {
            spans.addAll(circuit.result.spans());
            gaps.addAll(circuit.result.gaps());
        }
        return new OccupiedCoverage(spans, gaps);
    }

    Set<Long> coverageRegions(TrackCircuitMarker receiver) {
        Compiled circuit = compiled.get(receiver);
        return circuit == null ? Set.of() : circuit.coverageRegions;
    }

    TrackCircuitState state(TrackCircuitMarker receiver) {
        Compiled circuit = compiled.get(receiver);
        if (circuit == null || circuit.result.status() != TrackCircuitNetwork.Status.READY) {
            return TrackCircuitState.UNKNOWN;
        }
        if (occupied.contains(circuit)) return TrackCircuitState.OCCUPIED;
        for (Long region : uncertainRegions) {
            if (circuit.regions.contains(region)) return TrackCircuitState.UNKNOWN;
        }
        return TrackCircuitState.CLEAR;
    }

    TrackCircuitNetwork.Status status(TrackCircuitMarker receiver) {
        Compiled circuit = compiled.get(receiver);
        return circuit == null ? null : circuit.result.status();
    }

    TrackCircuitState queryState(TrackCircuitMarker receiver) {
        if (!world.isServer || !Config.ConfigDebug.offWorldPathing) return TrackCircuitState.UNKNOWN;
        for (long region : coverageRegions(receiver)) {
            try {
                if (!ensureCircuitRegionLoaded(region, false)) return TrackCircuitState.UNKNOWN;
            } catch (TrackCircuitNetwork.Pending pending) {
                return TrackCircuitState.UNKNOWN;
            }
        }
        if (circuitOccupancyDirty && hasCoverage()) updateTrackCircuitOccupancy();
        return state(receiver);
    }

    private static Path tilePath(TileRail tile) {
        if (tile.info == null) return null;
        int branch = tile.info.switchBranchIndex;
        Vec3i parent = branch > 1 ? tile.getParentWithoutDamage() : tile.getPos();
        return parent == null ? null : new Path(parent, Math.max(0, branch - 1), tile.info.settings.gauge.value());
    }

    private TileRail loadedOwner(Path path, TrackSingleGeometrySegment segment) {
        Vec3i position = segment.getAbsPos();
        if (!world.isBlockLoaded(position)) return null;
        TileRail tile = world.getBlockEntity(position, TileRail.class);
        return tile != null && path.equals(tilePath(tile)) ? tile : null;
    }

    private static boolean fits(TrackCircuitMarker marker, TrackSingleGeometrySegment segment) {
        int index = marker.anchor().sampleIndex();
        int last = segment.pointsCache.size() - 1;
        return last >= 1 && index <= last
                && !(index == 0 && marker.side() < 0 || index == last && marker.side() > 0);
    }

    private static Set<TrackCircuitMarker> projectAttachments(Path path, TrackSingleGeometrySegment segment,
                                                             Set<Attachment> attachments) {
        Set<TrackCircuitMarker> projected = new HashSet<>();
        for (Attachment attachment : attachments) {
            if (attachment.gauge() != path.gauge()) continue;
            TrackCircuitMarker marker = attachment.at(path.trackPos(), path.pathIndex());
            if (fits(marker, segment)) projected.add(marker);
        }
        return projected;
    }

    boolean syncAttachments(Path path) {
        if (!world.isServer) return false;
        TrackSingleGeometrySegment segment = data.getCircuitSegment(path);
        if (segment == null) return false;
        TileRail owner = loadedOwner(path, segment);
        if (owner == null) return false;
        publish(data.getRegions().get(vecToRegion(path.trackPos())), path,
                projectAttachments(path, segment, owner.getCircuitAttachments()));
        return true;
    }

    boolean syncAttachments(TileRail tile) {
        Path path = tilePath(tile);
        if (path == null) return false;
        long regionId = vecToRegion(path.trackPos());
        data.ensureRegionLoaded(regionId);
        TrackMultiGeometrySegment block = data.getTrackBlockLoaded(path.trackPos());
        if (block == null) {
            if (path.pathIndex() != 0) return false;
            data.setTrackBlock(path.trackPos(), new TrackMultiGeometrySegment(tile, world));
        }
        TrackSingleGeometrySegment segment = data.getCircuitSegment(path);
        if (segment == null) return false;
        // A switch continuation can have its own tile without owning this path's samples.
        if (!segment.getAbsPos().equals(tile.getPos())) return true;
        publish(data.getRegions().get(regionId), path, projectAttachments(path, segment, tile.getCircuitAttachments()));
        return true;
    }

    void removeAttachments(TileRail tile) {
        Path path = tilePath(tile);
        if (path == null) return;
        long regionId = vecToRegion(path.trackPos());
        data.ensureRegionLoaded(regionId);
        TrackSingleGeometrySegment segment = data.getCircuitSegment(path);
        if (segment != null && segment.getAbsPos().equals(tile.getPos())) {
            publish(data.getRegions().get(regionId), path, Set.of());
        }
    }

    boolean placeMarker(TrackCircuitMarker marker) {
        if (!world.isServer) return false;
        Path path = marker.anchor().path();
        TrackSingleGeometrySegment segment = data.getCircuitSegment(path);
        if (segment == null || !fits(marker, segment)) return false;
        TileRail owner = loadedOwner(path, segment);
        if (owner == null) return false;

        Set<Attachment> attachments = new HashSet<>(owner.getCircuitAttachments());
        for (Attachment attachment : attachments) {
            if (attachment.gauge() == path.gauge() && attachment.sampleIndex() == marker.anchor().sampleIndex()
                    && attachment.kind() == marker.kind()) return false;
        }
        attachments.add(marker.attachment());
        commitAttachments(owner, path, segment, attachments);
        return true;
    }

    private void commitAttachments(TileRail owner, Path path, TrackSingleGeometrySegment segment, Set<Attachment> attachments) {
        TrackRegion region = data.getRegions().get(vecToRegion(path.trackPos()));
        Set<TrackCircuitMarker> projected = projectAttachments(path, segment, attachments);
        owner.setCircuitAttachments(attachments);
        publish(region, path, projected);
    }

    CircuitMarkerRemoval removeNearestMarker(Vec3i clickedBlock, Vec3d hit, double radius) {
        if (!world.isServer) return null;
        Vec3d target = new Vec3d(clickedBlock).add(hit);
        Set<Vec3i> parents = TrackSnapUtil.getTrackParentsNear(data, clickedBlock, (int) Math.ceil(radius));
        TrackCircuitMarker nearest = null;
        double best = radius * radius;
        for (Vec3i pos : parents) {
            TrackMultiGeometrySegment block = data.getTrackBlockLoaded(pos);
            if (block == null) continue;
            for (Map<Gauge, TrackSingleGeometrySegment> branch : block.paths) {
                for (TrackSingleGeometrySegment segment : branch.values()) syncAttachments(pathOf(segment));
            }
            for (TrackCircuitMarker marker : markers(pos)) {
                Vec3d position = data.getCircuitSamplePosition(marker.anchor());
                if (position == null) continue;
                double distance = position.distanceToSquared(target);
                if (distance < best || distance == best && (nearest == null || compareCircuitMarkers(marker, nearest) < 0)) {
                    best = distance;
                    nearest = marker;
                }
            }
        }
        return nearest == null ? null : removeMarker(nearest);
    }

    boolean hasMarker(Anchor anchor) {
        return markerAt(anchor) != null;
    }

    private TrackCircuitMarker markerAt(Anchor anchor) {
        TrackCircuitMarker first = null;
        for (TrackCircuitMarker marker : markers(anchor.path())) {
            if (anchor.equals(marker.anchor()) && (first == null || marker.kind().compareTo(first.kind()) < 0)) {
                first = marker;
            }
        }
        return first;
    }

    CircuitMarkerRemoval removeMarker(Anchor anchor) {
        if (!world.isServer) return null;
        if (!syncAttachments(anchor.path())) {
            TrackCircuitMarker marker = markerAt(anchor);
            return marker == null ? null : new CircuitMarkerRemoval(marker, false);
        }
        TrackCircuitMarker marker = markerAt(anchor);
        return marker == null ? null : removeMarker(marker);
    }

    private CircuitMarkerRemoval removeMarker(TrackCircuitMarker marker) {
        Path path = marker.anchor().path();
        TrackSingleGeometrySegment segment = data.getCircuitSegment(path);
        TileRail owner = segment == null ? null : loadedOwner(path, segment);
        if (owner == null) return new CircuitMarkerRemoval(marker, false);

        Set<Attachment> attachments = new HashSet<>(owner.getCircuitAttachments());
        if (!attachments.remove(marker.attachment())) return new CircuitMarkerRemoval(marker, false);
        commitAttachments(owner, path, segment, attachments);
        return new CircuitMarkerRemoval(marker, true);
    }

    static int compareCircuitMarkers(TrackCircuitMarker first, TrackCircuitMarker second) {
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

    void beforeTrackChange(Vec3i pos, TrackMultiGeometrySegment old) {
        overlay.invalidateGeometry();
        invalidateTrack(pos, old);
    }

    void afterTrackChange(TrackRegion region, Vec3i pos, TrackMultiGeometrySegment old, TrackMultiGeometrySegment block) {
        Set<Path> previousPaths = Set.copyOf(pathsByTrack.getOrDefault(pos, Set.of()));
        for (Path path : previousPaths) {
            TrackSingleGeometrySegment previous = findSegment(old, path);
            TrackSingleGeometrySegment current = findSegment(block, path);
            if (current == null || previous != null && !current.getAbsPos().equals(previous.getAbsPos())) {
                publish(region, path, Set.of());
            }
        }
        for (Map<Gauge, TrackSingleGeometrySegment> branch : block.paths) {
            for (TrackSingleGeometrySegment segment : branch.values()) {
                Path path = pathOf(segment);
                for (long dependency : circuitPathRegions.getOrDefault(path, Set.of())) invalidateRegion(dependency);
                if (old == block || syncAttachments(path)) continue;
                if (!markers(path).isEmpty()) {
                    Set<TrackCircuitMarker> valid = new HashSet<>(markers(path));
                    valid.removeIf(marker -> !fits(marker, segment));
                    publish(region, path, valid);
                }
            }
        }
        for (Vec3i neighbor : block.getConnectedMultiPositions()) invalidate(neighbor);
        refreshCircuitViews(pos);
    }

    void trackRemoved(TrackRegion region, Vec3i pos, TrackMultiGeometrySegment old) {
        overlay.invalidateGeometry();
        region.removeCircuitMarkers(pos);
        for (Path path : Set.copyOf(pathsByTrack.getOrDefault(pos, Set.of()))) replaceIndexedMarkers(path, Set.of());
        refreshCircuitViews(pos);
        invalidateTrack(pos, old);
    }

    private void invalidateTrack(Vec3i pos, TrackMultiGeometrySegment old) {
        invalidate(pos);
        invalidateRegion(vecToRegion(pos));
        if (old != null) {
            for (Vec3i neighbor : old.getConnectedMultiPositions()) invalidate(neighbor);
            invalidateCircuitFootprint(old);
        }
    }

    void refreshCircuitViews(Vec3i pos) {
        overlay.refreshCircuitViews(data, world, pos, markers(pos));
    }

    void regionLoaded() {
        circuitOccupancyDirty = true;
    }

    static TrackSingleGeometrySegment findSegment(TrackMultiGeometrySegment block, Path path) {
        if (block == null || path.pathIndex() >= block.paths.size()) return null;
        for (TrackSingleGeometrySegment segment : block.paths.get(path.pathIndex()).values()) {
            if (segment.gauge.value() == path.gauge()) return segment;
        }
        return null;
    }

    private static Path pathOf(TrackSingleGeometrySegment segment) {
        return new Path(segment.parentAbsPos, segment.switchIdex, segment.gauge.value());
    }

    private static TrackCircuitNetwork.Gap gapBetween(TrackNode from, TrackNode to) {
        return new TrackCircuitNetwork.Gap(pathOf(from.trackSingleGeometrySegment).at(from.index),
                pathOf(to.trackSingleGeometrySegment).at(to.index), to.point.distanceTo(from.point));
    }

    void indexGap(TrackEdge edge, TrackNode from, TrackNode to, boolean add) {
        if (world == null || !world.isServer || edge.edgeType != TrackEdge.EdgeType.GAP) return;
        Path fromPath = pathOf(from.trackSingleGeometrySegment);
        Path toPath = pathOf(to.trackSingleGeometrySegment);
        for (Path path : fromPath.equals(toPath) ? List.of(fromPath) : List.of(fromPath, toPath)) {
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

    void indexSegment(Vec3i trackPos, TrackSingleGeometrySegment segment) {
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
        TrackRegionUtil.forEachRegionInBounds(minX, minZ, maxX, maxZ,
                region -> circuitRegionOwners.computeIfAbsent(region, ignored -> new HashSet<>()).add(owner));
        int halo = Math.max((int) (segment.gauge.scale() * 2), 1);
        Set<Long> relevant = circuitPathRegions.computeIfAbsent(pathOf(segment), ignored -> new HashSet<>());
        TrackRegionUtil.forEachRegionInBounds(minX - halo, minZ - halo, maxX + halo, maxZ + halo, relevant::add);
    }

    private void invalidateCircuitFootprint(TrackMultiGeometrySegment block) {
        for (Map<Gauge, TrackSingleGeometrySegment> branch : block.paths) {
            for (TrackSingleGeometrySegment segment : branch.values()) {
                Set<Long> regions = circuitPathRegions.remove(pathOf(segment));
                if (regions != null) {
                    for (long region : regions) invalidateRegion(region);
                }
            }
        }
    }

    private boolean prepareCircuitRegion(long regionId) {
        searchRegions.add(regionId);
        return ensureCircuitRegionLoaded(regionId, true);
    }

    private boolean ensureCircuitRegionLoaded(long regionId, boolean allowAbsent) {
        if (data.hasRegion(regionId)) return true;
        if (circuitUnreadableRegions.contains(regionId)) return false;
        File file = data.regionFile(regionId);
        if (file == null) return allowAbsent;
        if (!file.exists()) return allowAbsent && !new File(file.getPath() + ".corrupted").exists();
        if (circuitRegionLoadsLeft == 0) throw new TrackCircuitNetwork.Pending();
        circuitRegionLoadsLeft--;
        try {
            data.ensureRegionLoaded(regionId);
            return data.hasRegion(regionId);
        } catch (RuntimeException ex) {
            circuitUnreadableRegions.add(regionId);
            ImmersiveRailroading.error("Could not read track circuit region %s", regionId);
            ImmersiveRailroading.catching(ex);
            return false;
        }
    }

    private final TrackCircuitNetwork.Access circuitAccess = new TrackCircuitNetwork.Access() {
        @Override
        public TrackSingleGeometrySegment segment(Path path) {
            return prepareCircuitRegion(vecToRegion(path.trackPos())) ? data.getCircuitSegment(path) : null;
        }

        @Override
        public Collection<TrackCircuitMarker> markers(Path path) {
            return TrackCircuitData.this.markers(path);
        }

        @Override
        public Collection<TrackCircuitNetwork.Gap> gaps(Path path) {
            TrackMultiGeometrySegment block = data.getTrackBlockLoaded(path.trackPos());
            if (block == null) return null;
            for (long area : circuitPathRegions.getOrDefault(path, Set.of())) {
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
                TrackNode from = data.topology.getNode(edge.from);
                TrackNode to = data.topology.getNode(edge.to);
                if (from == null || to == null) return null;
                gaps.add(gapBetween(from, to));
            }
            return gaps;
        }
    };

    void tick() {
        circuitRegionLoadsLeft = 1;
        compilePending(circuitAccess, Config.ConfigRegion.trackCircuitRange);
        if (Config.ConfigDebug.offWorldPathing && hasCoverage()) updateTrackCircuitOccupancy();
    }

    private void updateTrackCircuitOccupancy() {
        circuitOccupancyDirty = false;
        // Read the committed entity positions, including stock retained by the offline entity pool.
        resetOccupancy();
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
            Set<Long> nearby = TrackRegionUtil.regionsInRadius(stock.getPosition(), halfLength);
            if (nearby.stream().noneMatch(this::observesRegion)) return;
            // Parked stock can lack a committed edge until it moves.
            if (front == null) front = approximateCircuitBogie(stock, stock.getDefinition().getBogeyFront(stock.gauge));
            if (rear == null) rear = approximateCircuitBogie(stock, stock.getDefinition().getBogeyRear(stock.gauge));
            if (front == null || rear == null) {
                for (long region : nearby) markUncertain(region);
            }
        }
        if (front != null && rear != null && front.path != null && front.path.equals(rear.path)) {
            occupy(front.path, Math.min(front.index, rear.index), Math.max(front.index, rear.index));
        }
    }

    private BogieSample approximateCircuitBogie(EntityCoupleableRollingStock stock, double offset) {
        Vec3d position = stock.getPosition().add(VecUtil.fromWrongYawPitch(offset, stock.getRotationYaw(), stock.getRotationPitch()));
        Vec3i block = new Vec3i(position);
        TrackCircuitMarker.Anchor anchor = TrackSnapUtil.getNearestCircuitSample(world, block, position.subtract(block),
                0.35 * stock.gauge.scale(), stock.gauge.value());
        if (anchor == null) return null;
        occupy(anchor.path(), anchor.sampleIndex(), anchor.sampleIndex());
        return new BogieSample(anchor.path(), anchor.sampleIndex());
    }

    private BogieSample observeCircuitBogie(TrackEdge edge, double t) {
        if (edge == null || !Double.isFinite(t) || t < 0 || t > 1 || !data.topology.containsEdge(edge)) return null;
        TrackNode from = data.topology.getNode(edge.from);
        TrackNode to = data.topology.getNode(edge.to);
        if (from == null || to == null) return null;
        if (edge.edgeType == TrackEdge.EdgeType.GAP) {
            occupy(gapBetween(from, to));
            Path fromPath = pathOf(from.trackSingleGeometrySegment);
            Path toPath = pathOf(to.trackSingleGeometrySegment);
            occupy(fromPath, from.index, from.index);
            occupy(toPath, to.index, to.index);
            return new BogieSample(null, 0);
        }
        Path path = pathOf(from.trackSingleGeometrySegment);
        double index = from.index + (to.index - from.index) * t;
        occupy(path, index, index);
        return new BogieSample(path, index);
    }

    private record BogieSample(Path path, double index) {}

    private static final class Compiled {
        private final TrackCircuitNetwork.Result result;
        private final Set<Vec3i> tracks;
        private final Set<TrackCircuitMarker> outputs;
        private final Set<Long> regions;
        private final Set<Long> coverageRegions;

        private Compiled(TrackCircuitNetwork.Result result, Set<Vec3i> tracks, Set<TrackCircuitMarker> outputs, Set<Long> regions) {
            this.result = result;
            this.tracks = tracks;
            this.outputs = outputs;
            this.regions = regions;
            Set<Long> owners = new HashSet<>();
            if (result.status() == TrackCircuitNetwork.Status.READY) {
                for (TrackCircuitMarker receiver : outputs) {
                    owners.add(TrackRegionUtil.vecToRegion(receiver.anchor().trackPos()));
                }
                for (TrackCircuitNetwork.Span span : result.spans()) {
                    owners.add(TrackRegionUtil.vecToRegion(span.path().trackPos()));
                }
                for (TrackCircuitNetwork.Gap gap : result.gaps()) {
                    owners.add(TrackRegionUtil.vecToRegion(gap.first().trackPos()));
                    owners.add(TrackRegionUtil.vecToRegion(gap.second().trackPos()));
                }
            }
            this.coverageRegions = Set.copyOf(owners);
        }
    }

    private record Coverage(Compiled circuit, TrackCircuitNetwork.Span span) {}
}
