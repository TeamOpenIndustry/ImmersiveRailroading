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

        public static Kind fromId(String id) {
            for (Kind kind : values()) {
                if (kind.id.equals(id)) return kind;
            }
            throw new IllegalArgumentException("Unknown track circuit marker: " + id);
        }
    }

    public TrackCircuitMarker {
        Objects.requireNonNull(anchor);
        validateSide(kind, side);
    }

    public Attachment attachment() {
        return new Attachment(anchor.gauge(), anchor.sampleIndex(), kind, side);
    }

    private static void validateSide(Kind kind, int side) {
        Objects.requireNonNull(kind);
        if (kind == Kind.INSULATOR ? side != 0 : side != -1 && side != 1) {
            throw new IllegalArgumentException("Invalid track circuit marker side");
        }
    }

    /** A placement on an owning TileRail, indexed in its single track geometry. */
    public record Attachment(double gauge, int sampleIndex, Kind kind, int side) {
        public Attachment {
            if (!Double.isFinite(gauge) || gauge <= 0 || sampleIndex < 0) {
                throw new IllegalArgumentException("Invalid track circuit attachment");
            }
            validateSide(kind, side);
        }

        public TrackCircuitMarker at(Vec3i parent, int pathIndex) {
            return new TrackCircuitMarker(new Anchor(parent, pathIndex, gauge, sampleIndex), kind, side);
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
