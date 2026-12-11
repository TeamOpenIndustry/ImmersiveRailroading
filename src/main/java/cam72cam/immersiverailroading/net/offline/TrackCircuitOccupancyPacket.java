package cam72cam.immersiverailroading.net.offline;

import cam72cam.immersiverailroading.track.graph.WorldData;
import cam72cam.immersiverailroading.track.graph.WorldData.CircuitLine;
import cam72cam.mod.math.Vec3d;
import cam72cam.mod.net.Packet;
import cam72cam.mod.serialization.TagField;
import cam72cam.mod.world.World;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

public class TrackCircuitOccupancyPacket extends Packet {
    public static final int MAX_LINES = 640;

    @TagField
    private String dimension;

    public TrackCircuitOccupancyPacket() {}

    public TrackCircuitOccupancyPacket(World world, List<CircuitLine> lines) {
        dimension = world.getStringId();
        raw = Codec.encode(lines);
    }

    @Override
    protected void handle() {
        World world = getWorld();
        if (world == null || !world.isClient || !world.getStringId().equals(dimension)) return;
        List<CircuitLine> lines = Codec.decode(raw);
        if (lines != null) WorldData.getOrCreate(world).updateClientOccupiedCircuitLines(lines);
    }

    static final class Codec {
        private static final int LINE_BYTES = 6 * Double.BYTES;

        static byte[] encode(List<CircuitLine> lines) {
            if (lines.size() > MAX_LINES) throw new IllegalArgumentException("Too many occupied circuit lines");
            ByteBuffer buffer = ByteBuffer.allocate(lines.size() * LINE_BYTES);
            for (CircuitLine line : lines) {
                Vec3d start = line.start();
                Vec3d end = line.end();
                buffer.putDouble(start.x).putDouble(start.y).putDouble(start.z);
                buffer.putDouble(end.x).putDouble(end.y).putDouble(end.z);
            }
            return buffer.array();
        }

        static List<CircuitLine> decode(byte[] raw) {
            if (raw == null || raw.length % LINE_BYTES != 0 || raw.length / LINE_BYTES > MAX_LINES) return null;
            ByteBuffer buffer = ByteBuffer.wrap(raw);
            List<CircuitLine> lines = new ArrayList<>(raw.length / LINE_BYTES);
            while (buffer.hasRemaining()) {
                Vec3d start = new Vec3d(buffer.getDouble(), buffer.getDouble(), buffer.getDouble());
                Vec3d end = new Vec3d(buffer.getDouble(), buffer.getDouble(), buffer.getDouble());
                if (!finite(start) || !finite(end)) return null;
                lines.add(new CircuitLine(start, end));
            }
            return lines;
        }

        private static boolean finite(Vec3d vector) {
            return Double.isFinite(vector.x) && Double.isFinite(vector.y) && Double.isFinite(vector.z);
        }
    }
}
