package cam72cam.immersiverailroading.track.graph;

import cam72cam.mod.math.Vec3i;

import java.util.Objects;

public record TrackCircuitMarker(Anchor anchor, Kind kind, int side) {
    public enum Kind {
        RECEIVER("receiver"), TRANSMITTER("transmitter"), INSULATOR("insulator");

        private final String id;

        Kind(String id) {
            this.id = id;
        }

        public String id() {
            return id;
        }

        static Kind fromId(String id) {
            for (Kind kind : values()) {
                if (kind.id.equals(id)) return kind;
            }
            throw new IllegalArgumentException("Unknown track circuit marker: " + id);
        }
    }

    public TrackCircuitMarker {
        Objects.requireNonNull(anchor);
        Objects.requireNonNull(kind);
        if (kind == Kind.INSULATOR ? side != 0 : side != -1 && side != 1) {
            throw new IllegalArgumentException("Invalid track circuit marker side");
        }
    }

    public record Path(Vec3i trackPos, int pathIndex, double gauge) {
        public Path {
            Objects.requireNonNull(trackPos);
            if (pathIndex < 0 || !Double.isFinite(gauge) || gauge <= 0) {
                throw new IllegalArgumentException("Invalid track circuit path");
            }
        }

        public Anchor at(int sampleIndex) {
            return new Anchor(trackPos, pathIndex, gauge, sampleIndex);
        }
    }

    public record Anchor(Vec3i trackPos, int pathIndex, double gauge, int sampleIndex) {
        public Anchor {
            Objects.requireNonNull(trackPos);
            if (pathIndex < 0 || sampleIndex < 0 || !Double.isFinite(gauge) || gauge <= 0) {
                throw new IllegalArgumentException("Invalid track circuit anchor");
            }
        }

        public Path path() {
            return new Path(trackPos, pathIndex, gauge);
        }
    }
}
