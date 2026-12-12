package cam72cam.immersiverailroading.net.offline;

import cam72cam.immersiverailroading.track.graph.TrackCircuitMarker;
import cam72cam.immersiverailroading.track.graph.WorldData;
import cam72cam.immersiverailroading.track.graph.WorldData.CircuitMarkerView;
import cam72cam.immersiverailroading.track.graph.WorldData.TrackCircuitState;
import cam72cam.mod.math.Vec3d;
import cam72cam.mod.math.Vec3i;
import cam72cam.mod.net.Packet;
import cam72cam.mod.serialization.TagField;
import cam72cam.mod.world.World;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

public class TrackCircuitMarkersPacket extends Packet {
    public static final int MAX_MARKERS = Codec.MAX_MARKERS;
    @TagField
    private String dimension;

    public TrackCircuitMarkersPacket() {}

    public TrackCircuitMarkersPacket(World world, List<CircuitMarkerView> markers) {
        dimension = world.getStringId();
        raw = Codec.encode(markers);
    }

    @Override
    protected void handle() {
        World world = getWorld();
        if (world == null || !world.isClient || !world.getStringId().equals(dimension)) return;
        List<CircuitMarkerView> markers = Codec.decode(raw);
        if (markers != null) WorldData.getOrCreate(world).updateClientCircuitMarkers(markers);
    }

    static final class Codec {
        static final int MAX_MARKERS = 384;
        private static final int ENTRY_BYTES = Integer.BYTES * 5 + Double.BYTES * 4 + Float.BYTES * 3 + 3;
        private static final TrackCircuitMarker.Kind[] KINDS = TrackCircuitMarker.Kind.values();
        private static final TrackCircuitState[] STATES = TrackCircuitState.values();

        static byte[] encode(List<CircuitMarkerView> markers) {
            if (markers.size() > MAX_MARKERS) throw new IllegalArgumentException("Too many circuit markers");
            ByteBuffer buffer = ByteBuffer.allocate(markers.size() * ENTRY_BYTES);
            for (CircuitMarkerView view : markers) {
                TrackCircuitMarker marker = view.marker();
                TrackCircuitMarker.Anchor anchor = marker.anchor();
                buffer.putInt(anchor.trackPos().x).putInt(anchor.trackPos().y).putInt(anchor.trackPos().z);
                buffer.putInt(anchor.pathIndex()).putInt(anchor.sampleIndex()).putDouble(anchor.gauge());
                buffer.put((byte) marker.kind().ordinal()).put((byte) marker.side()).put((byte) view.state().ordinal());
                buffer.putDouble(view.position().x).putDouble(view.position().y).putDouble(view.position().z);
                buffer.putFloat((float) view.direction().x).putFloat((float) view.direction().y).putFloat((float) view.direction().z);
            }
            return buffer.array();
        }

        static List<CircuitMarkerView> decode(byte[] raw) {
            if (raw == null || raw.length % ENTRY_BYTES != 0 || raw.length / ENTRY_BYTES > MAX_MARKERS) return null;
            ByteBuffer buffer = ByteBuffer.wrap(raw);
            List<CircuitMarkerView> markers = new ArrayList<>(raw.length / ENTRY_BYTES);
            try {
                while (buffer.hasRemaining()) {
                    Vec3i owner = new Vec3i(buffer.getInt(), buffer.getInt(), buffer.getInt());
                    int path = buffer.getInt();
                    int sample = buffer.getInt();
                    TrackCircuitMarker.Anchor anchor = new TrackCircuitMarker.Anchor(owner, path, buffer.getDouble(), sample);
                    int kind = buffer.get();
                    int side = buffer.get();
                    int state = buffer.get();
                    if (kind < 0 || kind >= KINDS.length || state < 0 || state >= STATES.length) return null;
                    TrackCircuitMarker marker = new TrackCircuitMarker(anchor, KINDS[kind], side);
                    Vec3d position = new Vec3d(buffer.getDouble(), buffer.getDouble(), buffer.getDouble());
                    Vec3d direction = new Vec3d(buffer.getFloat(), buffer.getFloat(), buffer.getFloat());
                    if (!finite(position) || !finite(direction)) return null;
                    markers.add(new CircuitMarkerView(marker, position, direction, STATES[state]));
                }
            } catch (IllegalArgumentException ex) {
                return null;
            }
            return markers;
        }

        private static boolean finite(Vec3d vector) {
            return Double.isFinite(vector.x) && Double.isFinite(vector.y) && Double.isFinite(vector.z);
        }
    }
}
