package cam72cam.immersiverailroading.track.graph;

import cam72cam.immersiverailroading.ImmersiveRailroading;
import cam72cam.immersiverailroading.track.graph.TrackCircuitMarker.Anchor;
import cam72cam.immersiverailroading.track.graph.TrackCircuitMarker.Kind;
import cam72cam.immersiverailroading.track.graph.TrackCircuitMarker.Path;
import cam72cam.mod.math.Vec3i;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.*;

final class TrackCircuitData {
    private static final int VERSION = 1;
    private static final int SEARCH_BUDGET = 128;

    private final File file;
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
    private boolean dirty;
    private boolean readFailed;

    TrackCircuitData(File directory) {
        file = directory == null ? null : new File(directory, "track_circuits.dat");
        if (file == null || !file.exists()) return;
        try (DataInputStream input = new DataInputStream(Files.newInputStream(file.toPath()))) {
            if (input.readInt() != VERSION) throw new IOException("Unknown track circuit data version");
            int count = input.readInt();
            if (count < 0 || count > file.length() / 30) throw new IOException("Invalid marker count");
            for (int i = 0; i < count; i++) {
                Anchor anchor = new Anchor(new Vec3i(input.readInt(), input.readInt(), input.readInt()),
                        input.readInt(), input.readDouble(), input.readInt());
                TrackCircuitMarker marker = new TrackCircuitMarker(anchor, Kind.fromId(input.readUTF()), input.readByte());
                add(marker);
            }
            dirty = false;
        } catch (IOException | IllegalArgumentException ex) {
            markers.clear();
            pathsByTrack.clear();
            receivers.clear();
            pending.clear();
            readFailed = true;
            ImmersiveRailroading.error("Could not read track circuit data %s", file);
            ImmersiveRailroading.catching(ex);
        }
    }

    void save() throws IOException {
        if (!dirty || file == null) return;
        java.nio.file.Path temporary = file.toPath().resolveSibling(file.getName() + ".tmp");
        try (DataOutputStream output = new DataOutputStream(Files.newOutputStream(temporary))) {
            output.writeInt(VERSION);
            output.writeInt(markers.values().stream().mapToInt(Set::size).sum());
            for (Set<TrackCircuitMarker> entries : markers.values()) {
                for (TrackCircuitMarker marker : entries) {
                    Anchor anchor = marker.anchor();
                    output.writeInt(anchor.trackPos().x);
                    output.writeInt(anchor.trackPos().y);
                    output.writeInt(anchor.trackPos().z);
                    output.writeInt(anchor.pathIndex());
                    output.writeDouble(anchor.gauge());
                    output.writeInt(anchor.sampleIndex());
                    output.writeUTF(marker.kind().id());
                    output.writeByte(marker.side());
                }
            }
        }
        try {
            Files.move(temporary, file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ex) {
            Files.move(temporary, file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
        dirty = false;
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

    boolean add(TrackCircuitMarker marker) {
        if (readFailed || get(marker.anchor(), marker.kind()) != null) return false;
        Path path = marker.anchor().path();
        markers.computeIfAbsent(path, ignored -> new HashSet<>()).add(marker);
        pathsByTrack.computeIfAbsent(path.trackPos(), ignored -> new HashSet<>()).add(path);
        if (marker.kind() == Kind.RECEIVER) {
            receivers.add(marker);
            pending.add(marker);
        }
        invalidate(path.trackPos());
        dirty = true;
        return true;
    }

    void remove(TrackCircuitMarker marker) {
        Path path = marker.anchor().path();
        Set<TrackCircuitMarker> entries = markers.get(path);
        if (entries == null || !entries.remove(marker)) return;
        if (entries.isEmpty()) {
            markers.remove(path);
            Set<Path> paths = pathsByTrack.get(path.trackPos());
            paths.remove(path);
            if (paths.isEmpty()) pathsByTrack.remove(path.trackPos());
        }
        receivers.remove(marker);
        pending.remove(marker);
        invalidate(path.trackPos());
        dirty = true;
    }

    void removeTrack(Vec3i trackPos) {
        for (TrackCircuitMarker marker : markers(trackPos)) remove(marker);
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

    boolean hasSearch() {
        return search != null;
    }

    boolean hasCoverage() {
        return !coverage.isEmpty() || !gapCoverage.isEmpty();
    }

    void tick(TrackCircuitNetwork.Access access, double limit, Set<Long> searchRegions) {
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
        TrackCircuitNetwork.Result result = search.step(access, SEARCH_BUDGET);
        if (result == null) return;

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

    WorldData.TrackCircuitState state(TrackCircuitMarker receiver) {
        Compiled circuit = compiled.get(receiver);
        if (circuit == null || circuit.result.status() != TrackCircuitNetwork.Status.READY) {
            return WorldData.TrackCircuitState.UNKNOWN;
        }
        if (occupied.contains(circuit)) return WorldData.TrackCircuitState.OCCUPIED;
        for (Long region : uncertainRegions) {
            if (circuit.regions.contains(region)) return WorldData.TrackCircuitState.UNKNOWN;
        }
        return WorldData.TrackCircuitState.CLEAR;
    }

    TrackCircuitNetwork.Status status(TrackCircuitMarker receiver) {
        Compiled circuit = compiled.get(receiver);
        return circuit == null ? null : circuit.result.status();
    }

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
