package cam72cam.immersiverailroading.track.graph;

import cam72cam.immersiverailroading.track.graph.TrackCircuitMarker.Anchor;
import cam72cam.immersiverailroading.track.graph.TrackCircuitMarker.Path;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.TreeMap;

/** Walks electrical connections between device, seam, and rail end samples. */
public final class TrackCircuitNetwork {
    private static final double DISTANCE_EPS = 1e-6;
    private static final Comparator<Anchor> ANCHOR_ORDER = Comparator
            .comparingInt((Anchor anchor) -> anchor.trackPos().x)
            .thenComparingInt(anchor -> anchor.trackPos().y)
            .thenComparingInt(anchor -> anchor.trackPos().z)
            .thenComparingInt(Anchor::pathIndex)
            .thenComparingDouble(Anchor::gauge)
            .thenComparingInt(Anchor::sampleIndex);

    private TrackCircuitNetwork() {
    }

    public interface Access {
        TrackSingleGeometrySegment segment(Path path);

        Collection<TrackCircuitMarker> markers(Path path);

        /** All incident seams on this path. Null means the seam data could not be read. */
        Collection<Gap> gaps(Path path);
    }

    /** Raised by Access when more track data can be read on the next tick. */
    public static final class Pending extends RuntimeException {
        public Pending() {
            super(null, null, false, false);
        }
    }

    public enum Status {
        READY,
        NO_TRANSMITTER,
        MULTIPLE_TRANSMITTERS,
        DISTANCE_LIMIT,
        MISSING_GEOMETRY,
        INVALID_MARKER,
        AMBIGUOUS_GAP
    }

    public record Span(Path path, int minSample, int maxSample) {
    }

    public record Gap(Anchor first, Anchor second, double length) {
        public Gap {
            if (ANCHOR_ORDER.compare(first, second) > 0) {
                Anchor originalFirst = first;
                first = second;
                second = originalFirst;
            }
        }

        private Anchor opposite(Anchor anchor) {
            return first.equals(anchor) ? second : first;
        }
    }

    /** Span ends are inclusive for wheel overlap. A wheel on a seam can be tested using gaps. */
    public record Result(Status status, Set<TrackCircuitMarker> receivers, Set<TrackCircuitMarker> transmitters,
                         Set<Span> spans, Set<Gap> gaps, Set<Path> paths) {
    }

    private record Port(Anchor anchor, int side) {
        private Port opposite() {
            return new Port(anchor, -side);
        }
    }

    private record QueueEntry(Port port, double distance) {
    }

    private static final class Junction {
        private boolean insulated;
        private final List<TrackCircuitMarker> devices = new ArrayList<>();
        private final List<Gap> gaps = new ArrayList<>();
    }

    private static final class PathLayout {
        private final TrackSingleGeometrySegment segment;
        private final int lastSample;
        private final NavigableMap<Integer, Junction> junctions = new TreeMap<>();

        private PathLayout(TrackSingleGeometrySegment segment) {
            this.segment = segment;
            this.lastSample = segment.pointsCache.size() - 1;
            junction(0);
            junction(lastSample);
        }

        private Junction junction(int index) {
            return junctions.computeIfAbsent(index, unused -> new Junction());
        }

        private boolean hasSample(Anchor anchor) {
            return anchor.sampleIndex() >= 0 && anchor.sampleIndex() <= lastSample;
        }

        private boolean isInterior(int index) {
            return index > 0 && index < lastSample;
        }

        private int gapSide(int index) {
            // Attach at the rail exterior. At an uninsulated interior junction the two ports are bonded.
            return index == lastSample ? 1 : -1;
        }
    }

    /** Each step consumes a bounded number of queue entries. Call on the owner of the Access data. */
    public static final class Search {
        private final TrackCircuitMarker receiver;
        private final double limit;
        private final Map<Path, PathLayout> layouts = new HashMap<>();
        private final Set<Path> paths = new HashSet<>();
        private final Map<Port, Double> distances = new HashMap<>();
        private final Set<Port> settled = new HashSet<>();
        private final PriorityQueue<QueueEntry> frontier = new PriorityQueue<>(Comparator.comparingDouble(QueueEntry::distance));
        private final Set<TrackCircuitMarker> receivers = new HashSet<>();
        private final Set<TrackCircuitMarker> transmitters = new HashSet<>();
        private final Set<Span> spans = new HashSet<>();
        private final Set<Gap> gaps = new HashSet<>();
        private QueueEntry paused;
        private TrackCircuitMarker source;
        private Status error;
        private Result result;

        public Search(TrackCircuitMarker receiver, double limit) {
            this.receiver = Objects.requireNonNull(receiver);
            if (!Double.isFinite(limit) || limit <= 0) {
                throw new IllegalArgumentException("Circuit range must be positive and finite");
            }
            this.limit = limit;
            resetWalk(receiver);
        }

        /** Returns null while there is more work. */
        public Result step(Access access, int workLimit) {
            if (result != null) return result;
            if (receiver.kind() != TrackCircuitMarker.Kind.RECEIVER || !hasSide(receiver)) {
                return finish(Status.INVALID_MARKER);
            }

            for (int work = 0; work < workLimit; work++) {
                QueueEntry next = paused != null ? paused : frontier.poll();
                paused = null;
                if (next == null) {
                    return finish(source == null ? Status.NO_TRANSMITTER : Status.READY);
                }
                if (!settled.add(next.port())) continue;
                if (next.distance() > limit + DISTANCE_EPS) return finish(Status.DISTANCE_LIMIT);

                try {
                    visit(access, next);
                } catch (Pending pending) {
                    // Replaying a port is safe: coverage is a set and distances only decrease.
                    settled.remove(next.port());
                    paused = next;
                    return null;
                }
                if (error != null) return finish(error);
            }
            return null;
        }

        private void visit(Access access, QueueEntry next) {
            Port port = next.port();
            Anchor anchor = port.anchor();
            Path path = anchor.path();
            PathLayout layout = layout(access, path);
            if (layout == null) return;

            int index = anchor.sampleIndex();
            Junction junction = layout.junctions.get(index);
            if (junction == null) {
                error = Status.INVALID_MARKER;
                return;
            }

            if (port.equals(new Port(receiver.anchor(), receiver.side())) && !junction.devices.contains(receiver)) {
                error = Status.INVALID_MARKER;
                return;
            }

            for (TrackCircuitMarker device : junction.devices) {
                if (device.side() != port.side()) continue;
                if (device.kind() == TrackCircuitMarker.Kind.RECEIVER) {
                    receivers.add(device);
                } else if (source == null) {
                    // A transmitter within range of the receiver might have other branches beyond its range.
                    source = device;
                    resetWalk(device);
                    return;
                } else {
                    transmitters.add(device);
                    if (transmitters.size() > 1) {
                        error = Status.MULTIPLE_TRANSMITTERS;
                        return;
                    }
                }
            }

            double distance = next.distance();
            if (!junction.insulated) relax(port.opposite(), distance);

            Integer neighbor = port.side() < 0 ? layout.junctions.lowerKey(index) : layout.junctions.higherKey(index);
            if (neighbor != null) {
                int lo = Math.min(index, neighbor);
                int hi = Math.max(index, neighbor);
                double length = layout.segment.distanceBetweenSamples(lo, hi);
                if (source != null) spans.add(new Span(path, lo, hi));
                visitLink(new Port(path.at(neighbor), -port.side()), distance, length);
                if (error != null) return;
            }

            if (port.side() != layout.gapSide(index)) return;
            for (Gap gap : junction.gaps) {
                Anchor neighborAnchor = gap.opposite(anchor);
                PathLayout neighborLayout = layout(access, neighborAnchor.path());
                if (neighborLayout == null) return;
                if (!neighborLayout.hasSample(neighborAnchor)) {
                    error = Status.MISSING_GEOMETRY;
                    return;
                }
                if (source != null) gaps.add(gap);
                visitLink(new Port(neighborAnchor, neighborLayout.gapSide(neighborAnchor.sampleIndex())),
                        distance, gap.length());
                if (error != null) return;
            }
        }

        private PathLayout layout(Access access, Path path) {
            PathLayout existing = layouts.get(path);
            if (existing != null) return existing;

            paths.add(path);
            TrackSingleGeometrySegment segment = access.segment(path);
            if (segment == null || segment.pointsCache.size() < 2) {
                error = Status.MISSING_GEOMETRY;
                return null;
            }
            Collection<Gap> connections = access.gaps(path);
            if (connections == null) {
                error = Status.MISSING_GEOMETRY;
                return null;
            }

            PathLayout layout = new PathLayout(segment);
            for (TrackCircuitMarker marker : access.markers(path)) {
                if (!marker.anchor().path().equals(path) || !layout.hasSample(marker.anchor())) {
                    error = Status.INVALID_MARKER;
                    return null;
                }
                Junction junction = layout.junction(marker.anchor().sampleIndex());
                if (marker.kind() == TrackCircuitMarker.Kind.INSULATOR) {
                    junction.insulated = true;
                } else if (hasSide(marker)) {
                    junction.devices.add(marker);
                } else {
                    error = Status.INVALID_MARKER;
                    return null;
                }
            }

            for (Gap gap : connections) {
                if (!Double.isFinite(gap.length()) || gap.length() < 0
                        || (!gap.first().path().equals(path) && !gap.second().path().equals(path))) {
                    error = Status.MISSING_GEOMETRY;
                    return null;
                }
                if (!addGap(layout, path, gap.first(), gap) || !addGap(layout, path, gap.second(), gap)) return null;
            }

            layouts.put(path, layout);
            return layout;
        }

        private boolean addGap(PathLayout layout, Path path, Anchor end, Gap gap) {
            if (!end.path().equals(path)) return true;
            if (!layout.hasSample(end)) {
                error = Status.MISSING_GEOMETRY;
                return false;
            }

            Junction junction = layout.junction(end.sampleIndex());
            if (junction.insulated && layout.isInterior(end.sampleIndex())) {
                error = Status.AMBIGUOUS_GAP;
                return false;
            }
            junction.gaps.add(gap);
            return true;
        }

        private void visitLink(Port next, double distance, double length) {
            if (!Double.isFinite(length) || length < 0) {
                error = Status.MISSING_GEOMETRY;
                return;
            }
            if (source != null && settled.contains(next)) {
                // The furthest point of this link can lie between its equally reachable ends.
                double furthest = (distance + distances.get(next) + length) / 2.0;
                if (furthest > limit + DISTANCE_EPS) {
                    error = Status.DISTANCE_LIMIT;
                    return;
                }
            }
            relax(next, distance + length);
        }

        private void relax(Port port, double distance) {
            if (distance >= distances.getOrDefault(port, Double.POSITIVE_INFINITY)) return;
            distances.put(port, distance);
            frontier.add(new QueueEntry(port, distance));
        }

        private void resetWalk(TrackCircuitMarker start) {
            frontier.clear();
            distances.clear();
            settled.clear();
            receivers.clear();
            transmitters.clear();
            relax(new Port(start.anchor(), start.side()), 0.0);
        }

        private Result finish(Status status) {
            result = new Result(status, Set.copyOf(receivers), Set.copyOf(transmitters), Set.copyOf(spans),
                    Set.copyOf(gaps), Set.copyOf(paths));
            return result;
        }

        private static boolean hasSide(TrackCircuitMarker marker) {
            return marker.side() == -1 || marker.side() == 1;
        }
    }
}
