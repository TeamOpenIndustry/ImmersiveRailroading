package cam72cam.immersiverailroading.track.graph;

import cam72cam.immersiverailroading.ImmersiveRailroading;
import cam72cam.immersiverailroading.track.graph.TrackCircuitMarker.Anchor;
import cam72cam.immersiverailroading.track.graph.TrackCircuitMarker.Attachment;
import cam72cam.immersiverailroading.track.graph.TrackCircuitMarker.Kind;
import cam72cam.mod.math.Vec3i;
import cam72cam.mod.serialization.TagCompound;
import cam72cam.mod.serialization.TagField;
import cam72cam.mod.serialization.TagMapper;

import java.io.IOException;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Persistent forms of a circuit marker in a region file and on its owning tile. */
public final class TrackCircuitMarkerCodec {
    private static final int REGION_TRAILER = 0x49524331; // IRC1
    private static final int REGION_HEADER_BYTES = 2 * Integer.BYTES;
    private static final int REGION_FIXED_ENTRY_BYTES = 5 * Integer.BYTES + Double.BYTES + Byte.BYTES;

    private TrackCircuitMarkerCodec() {}

    static int regionSizeBytes(List<TrackCircuitMarker> markers) {
        if (markers.isEmpty()) return 0;
        int size = REGION_HEADER_BYTES;
        for (TrackCircuitMarker marker : markers) {
            size += REGION_FIXED_ENTRY_BYTES + TrackRegionUtil.sizeString(marker.kind().id());
        }
        return size;
    }

    static void writeRegionMarkers(ByteBuffer buffer, List<TrackCircuitMarker> markers) {
        if (markers.isEmpty()) return;
        buffer.putInt(REGION_TRAILER);
        buffer.putInt(markers.size());
        for (TrackCircuitMarker marker : markers) {
            Anchor anchor = marker.anchor();
            Vec3i parent = TrackRegionUtil.toRegionBlockPos(anchor.trackPos());
            buffer.putInt(parent.x).putInt(parent.y).putInt(parent.z);
            buffer.putInt(anchor.pathIndex()).putDouble(anchor.gauge()).putInt(anchor.sampleIndex());
            TrackRegionUtil.writeString(marker.kind().id(), buffer);
            buffer.put((byte) marker.side());
        }
    }

    static List<TrackCircuitMarker> readRegionMarkers(ByteBuffer buffer, long regionPos) throws IOException {
        if (!buffer.hasRemaining()) return List.of();

        try {
            if (buffer.getInt() != REGION_TRAILER) throw new IOException("Unknown circuit marker trailer");
            int count = buffer.getInt();
            int minEntryBytes = REGION_FIXED_ENTRY_BYTES + Integer.BYTES + 1;
            if (count <= 0 || count > buffer.remaining() / minEntryBytes) {
                throw new IOException("Invalid circuit marker count " + count);
            }

            List<TrackCircuitMarker> markers = new ArrayList<>();
            Map<Anchor, EnumSet<Kind>> kindsByAnchor = new HashMap<>();
            for (int i = 0; i < count; i++) {
                TrackCircuitMarker marker = readRegionMarker(buffer, regionPos);
                EnumSet<Kind> kinds = kindsByAnchor.computeIfAbsent(marker.anchor(), ignored -> EnumSet.noneOf(Kind.class));
                if (!kinds.add(marker.kind())) {
                    throw new IOException("Duplicate circuit marker at " + marker.anchor());
                }
                markers.add(marker);
            }
            if (buffer.hasRemaining()) throw new IOException("Unexpected bytes after circuit marker trailer");
            return markers;
        } catch (BufferUnderflowException | IndexOutOfBoundsException | IllegalArgumentException ex) {
            throw new IOException("Invalid circuit marker trailer", ex);
        }
    }

    private static TrackCircuitMarker readRegionMarker(ByteBuffer buffer, long regionPos) throws IOException {
        Vec3i parent = new Vec3i(buffer.getInt(), buffer.getInt(), buffer.getInt());
        if (!TrackRegionUtil.toRegionBlockPos(parent).equals(parent)) {
            throw new IOException("Invalid parent position in circuit marker trailer");
        }
        Anchor anchor = new Anchor(TrackRegionUtil.toBlockPos(regionPos, parent),
                buffer.getInt(), buffer.getDouble(), buffer.getInt());

        int kindLength = buffer.getInt(buffer.position());
        if (kindLength <= 0 || kindLength > buffer.remaining() - Integer.BYTES - Byte.BYTES) {
            throw new IOException("Invalid circuit marker type length");
        }
        Kind kind = Kind.fromId(TrackRegionUtil.readString(buffer));
        return new TrackCircuitMarker(anchor, kind, buffer.get());
    }

    private static TagCompound writeAttachment(Attachment attachment) {
        return new TagCompound()
                .setDouble("gauge", attachment.gauge())
                .setInteger("sampleIndex", attachment.sampleIndex())
                .setString("kind", attachment.kind().id())
                .setInteger("side", attachment.side());
    }

    private static Attachment readAttachment(TagCompound entry) {
        Double gauge = entry.getDouble("gauge");
        Integer sampleIndex = entry.getInteger("sampleIndex");
        Integer side = entry.getInteger("side");
        if (gauge == null || sampleIndex == null || side == null) {
            throw new IllegalArgumentException("Missing attachment data");
        }
        return new Attachment(gauge, sampleIndex, Kind.fromId(entry.getString("kind")), side);
    }

    public static final class AttachmentsMapper implements TagMapper<Set<Attachment>> {
        @Override
        public TagAccessor<Set<Attachment>> apply(Class<Set<Attachment>> type, String fieldName, TagField tag) {
            return new TagAccessor<Set<Attachment>>(
                    (nbt, attachments) -> {
                        if (attachments.isEmpty()) {
                            nbt.remove(fieldName);
                        } else {
                            nbt.setList(fieldName, List.copyOf(attachments), TrackCircuitMarkerCodec::writeAttachment);
                        }
                    },
                    nbt -> {
                        List<TagCompound> entries = nbt.getList(fieldName, entry -> entry);
                        if (entries == null || entries.isEmpty()) return Set.of();

                        Set<Attachment> attachments = new HashSet<>();
                        for (TagCompound entry : entries) {
                            try {
                                attachments.add(readAttachment(entry));
                            } catch (IllegalArgumentException ex) {
                                ImmersiveRailroading.warn("Invalid circuit attachment in %s: %s", fieldName, ex.getMessage());
                            }
                        }
                        return Set.copyOf(attachments);
                    }
            ) {
                @Override
                public boolean applyIfMissing() {
                    return true;
                }
            };
        }
    }
}
