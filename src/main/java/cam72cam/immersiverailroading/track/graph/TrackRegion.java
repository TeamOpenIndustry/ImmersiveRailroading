package cam72cam.immersiverailroading.track.graph;

import cam72cam.immersiverailroading.ImmersiveRailroading;
import cam72cam.immersiverailroading.track.graph.TrackCircuitMarker.Anchor;
import cam72cam.immersiverailroading.track.graph.TrackCircuitMarker.Kind;
import cam72cam.immersiverailroading.track.graph.TrackCircuitMarker.Path;
import cam72cam.mod.math.Vec3i;
import cam72cam.mod.world.World;

import java.io.IOException;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.text.SimpleDateFormat;
import java.util.*;

public class TrackRegion {
    private static final int VERSION = 1;
    private static final int CIRCUIT_TRAILER = 0x49524331; // IRC1
    private static final int MARKER_FIXED_BYTES = 5 * Integer.BYTES + Double.BYTES + Byte.BYTES;

    public final long regionPos;// addition, not necessary

    public final Map<Vec3i, TrackMultiGeometrySegment> trackBlocks;// fake final
    private final Map<Path, Set<TrackCircuitMarker>> markersByPath = new HashMap<>();
    private volatile long buildTime;

    private volatile boolean needsWriteToDisk;

    public boolean needsWriteToDisk() {
        return needsWriteToDisk;
    }

    public void markDirty() {
        this.needsWriteToDisk = true;
    }

    public void clearDirty() {
        this.needsWriteToDisk = false;
    }

    public long getBuildTime() {
        return buildTime;
    }

    public TrackRegion(long regionPos) {
        this.regionPos = regionPos;
        this.trackBlocks = new HashMap<>();
    }

    public Vec3i toBlockPos(Vec3i regionBlockPos) {
        int rx = (int) (regionPos >> 32);
        int rz = (int) regionPos;
        return new Vec3i(
                (rx << 9) + regionBlockPos.x,
                regionBlockPos.y,
                (rz << 9) + regionBlockPos.z
        );
    }

    public TrackRegion(long regionPos, ByteBuffer buffer, World world) {
        this.regionPos = regionPos;
        int version = buffer.getInt();
        if (version != VERSION) {
            throw new RuntimeException(String.format("Invalid track block data version %d", version));
        }
        buildTime = buffer.getLong();

        int size = buffer.getInt();
        trackBlocks = new HashMap<>(size);
        for (int i = 0; i < size; i++) {
            int x = buffer.getInt();
            int y = buffer.getInt();
            int z = buffer.getInt();
            Vec3i regionBlockPos = new Vec3i(x, y, z);
            TrackMultiGeometrySegment segment = new TrackMultiGeometrySegment(buffer, world, regionPos, regionBlockPos);
            trackBlocks.put(regionBlockPos, segment);
        }
    }

    private int sizeBytes() {
        int bytes = 0;
        bytes += Integer.BYTES; // version
        bytes += Long.BYTES;    // buildTime
        bytes += Integer.BYTES; // trackBlocks.size()
        for (TrackMultiGeometrySegment value : trackBlocks.values()) {
            bytes += Integer.BYTES * 3; // pos.xyz
            bytes += value.sizeBytes(); // trackBlock.write()
        }

        return bytes;
    }

    public ByteBuffer write() {
        return write(false);
    }

    ByteBuffer writeForDisk() {
        return write(true);
    }

    private ByteBuffer write(boolean includeCircuits) {
        // Could be faster with a CoW, not sure how long this blocking is
        synchronized (trackBlocks) {
            int size = sizeBytes();
            int markerCount = 0;
            if (includeCircuits && !markersByPath.isEmpty()) {
                size += 2 * Integer.BYTES;
                for (Set<TrackCircuitMarker> markers : markersByPath.values()) {
                    markerCount += markers.size();
                    for (TrackCircuitMarker marker : markers) {
                        size += MARKER_FIXED_BYTES + TrackRegionUtil.sizeString(marker.kind().id());
                    }
                }
            }
            ByteBuffer buffer = ByteBuffer.allocate(size);

            buffer.putInt(VERSION);
            buffer.putLong(buildTime);
            buffer.putInt(trackBlocks.size());
            for (Map.Entry<Vec3i, TrackMultiGeometrySegment> entry : trackBlocks.entrySet()) {
                Vec3i pos = entry.getKey();// rel pos in region
                buffer.putInt(pos.x);
                buffer.putInt(pos.y);
                buffer.putInt(pos.z);
                entry.getValue().write(buffer);
            }
            if (markerCount > 0) writeCircuitMarkers(buffer, markerCount);
            return buffer;
        }
    }

    private void writeCircuitMarkers(ByteBuffer buffer, int markerCount) {
        buffer.putInt(CIRCUIT_TRAILER);
        buffer.putInt(markerCount);
        for (Set<TrackCircuitMarker> markers : markersByPath.values()) {
            for (TrackCircuitMarker marker : markers) {
                Anchor anchor = marker.anchor();
                Vec3i parent = TrackRegionUtil.toRegionBlockPos(anchor.trackPos());
                buffer.putInt(parent.x);
                buffer.putInt(parent.y);
                buffer.putInt(parent.z);
                buffer.putInt(anchor.pathIndex());
                buffer.putDouble(anchor.gauge());
                buffer.putInt(anchor.sampleIndex());
                TrackRegionUtil.writeString(marker.kind().id(), buffer);
                buffer.put((byte) marker.side());
            }
        }
    }

    void readCircuitMarkers(ByteBuffer buffer) throws IOException {
        if (!buffer.hasRemaining()) return;

        Map<Path, Set<TrackCircuitMarker>> decoded = new HashMap<>();
        Map<Anchor, EnumSet<Kind>> kindsByAnchor = new HashMap<>();
        try {
            if (buffer.getInt() != CIRCUIT_TRAILER) throw new IOException("Unknown circuit marker trailer");
            int markerCount = buffer.getInt();
            if (markerCount <= 0 || markerCount > buffer.remaining() / (MARKER_FIXED_BYTES + Integer.BYTES + 1)) {
                throw new IOException("Invalid circuit marker count " + markerCount);
            }
            for (int i = 0; i < markerCount; i++) {
                Vec3i parent = new Vec3i(buffer.getInt(), buffer.getInt(), buffer.getInt());
                if (!TrackRegionUtil.toRegionBlockPos(parent).equals(parent)) {
                    throw new IOException("Invalid parent position in circuit marker trailer");
                }
                Anchor anchor = new Anchor(toBlockPos(parent), buffer.getInt(), buffer.getDouble(), buffer.getInt());

                int kindLength = buffer.getInt(buffer.position());
                if (kindLength <= 0 || kindLength > buffer.remaining() - Integer.BYTES - Byte.BYTES) {
                    throw new IOException("Invalid circuit marker type length");
                }
                Kind kind = Kind.fromId(TrackRegionUtil.readString(buffer));
                TrackCircuitMarker marker = new TrackCircuitMarker(anchor, kind, buffer.get());
                if (!kindsByAnchor.computeIfAbsent(anchor, ignored -> EnumSet.noneOf(Kind.class)).add(kind)) {
                    throw new IOException("Duplicate circuit marker at " + anchor);
                }
                decoded.computeIfAbsent(anchor.path(), ignored -> new HashSet<>()).add(marker);
            }
            if (buffer.hasRemaining()) throw new IOException("Unexpected bytes after circuit marker trailer");
        } catch (BufferUnderflowException | IndexOutOfBoundsException | IllegalArgumentException ex) {
            throw new IOException("Invalid circuit marker trailer", ex);
        }
        markersByPath.putAll(decoded);
    }

    Collection<TrackCircuitMarker> circuitMarkers() {
        synchronized (trackBlocks) {
            if (markersByPath.isEmpty()) return List.of();
            List<TrackCircuitMarker> markers = new ArrayList<>();
            for (Set<TrackCircuitMarker> entries : markersByPath.values()) markers.addAll(entries);
            return markers;
        }
    }

    boolean setCircuitMarkers(Path path, Set<TrackCircuitMarker> markers) {
        synchronized (trackBlocks) {
            if (markers.equals(markersByPath.getOrDefault(path, Set.of()))) return false;
            if (markers.isEmpty()) {
                markersByPath.remove(path);
            } else {
                markersByPath.put(path, Set.copyOf(markers));
            }
            markDirty();
            return true;
        }
    }

    boolean removeCircuitMarkers(Vec3i absoluteParent) {
        synchronized (trackBlocks) {
            if (!markersByPath.keySet().removeIf(path -> path.trackPos().equals(absoluteParent))) return false;
            markDirty();
            return true;
        }
    }

    public TrackMultiGeometrySegment getTrackBlock(Vec3i pos) {
        synchronized (trackBlocks) {
            return trackBlocks.get(TrackRegionUtil.toRegionBlockPos(pos));
        }
    }

    public boolean isEmpty() {
        synchronized (trackBlocks) {
            return trackBlocks.isEmpty();
        }
    }

    public boolean removeTrackBlock(Vec3i pos) {
        synchronized (trackBlocks) {
            Vec3i relPos = TrackRegionUtil.toRegionBlockPos(pos);
            TrackMultiGeometrySegment removed = trackBlocks.remove(relPos);
            if (removed == null) {
                return false;
            }
            updateBuildTime(removed);
            needsWriteToDisk = true;
            return true;
        }
    }

    public void setTrackBlock(Vec3i pos, TrackMultiGeometrySegment block) {
        synchronized (trackBlocks) {
            updateBuildTime(block);
            Vec3i relBlockPos = TrackRegionUtil.toRegionBlockPos(pos);
            trackBlocks.put(relBlockPos, block);
            needsWriteToDisk = true;
        }
    }

    public void updateBuildTime(TrackMultiGeometrySegment block) {
        synchronized (trackBlocks) {
            long blockBuildTime = block.getBuildTime();
            if (blockBuildTime < buildTime) {
                ImmersiveRailroading.debug(
                        "Track block at %s has buildTime %s, older than region buildTime %s",
                        block.getAbsPos(),
                        formatBuildTime(blockBuildTime),
                        formatBuildTime(buildTime)
                );
            }
            buildTime = Math.max(blockBuildTime, buildTime);
        }
    }

    private static String formatBuildTime(long buildTime) {
        return String.format(
                "%d (%s)",
                buildTime,
                new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS").format(new Date(buildTime))
        );
    }
}
