package cam72cam.immersiverailroading.net.offline;

import cam72cam.immersiverailroading.track.VecYPR;
import cam72cam.immersiverailroading.track.graph.VehicleData.MapVehicle;
import cam72cam.immersiverailroading.track.graph.VehicleData.Motion;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Legacy map, pose + definition, or opt-in world view with livery and timed motion. */
final class VehicleCodec {
    private static final int BASE = 2 * Long.BYTES + 3 * Double.BYTES + 1;
    private static final int POSE = 3 * Float.BYTES + Short.BYTES;
    private static final int SAMPLE = 3 * Float.BYTES + 3 * Short.BYTES;

    private static byte[] utf8(String text) {
        byte[] bytes = (text == null ? "" : text).getBytes(StandardCharsets.UTF_8);
        if (bytes.length > 65535) throw new IllegalArgumentException("Vehicle identifier too long");
        return bytes;
    }

    static byte[] encode(List<MapVehicle> vehicles, boolean extended, boolean timeline) {
        if (vehicles == null || vehicles.isEmpty()) return new byte[0];
        int bytes = Math.multiplyExact(vehicles.size(), extended ? BASE + POSE : BASE);
        List<byte[]> strings = new ArrayList<>();
        for (var v : vehicles) {
            if (extended) {
                byte[] id = utf8(v.defID());
                strings.add(id);
                bytes = Math.addExact(bytes, id.length);
            }
            if (timeline) {
                byte[] texture = utf8(v.texture());
                strings.add(texture);
                int count = v.motion().poses().size();
                bytes = Math.addExact(bytes, Short.BYTES + texture.length + 1 + (count == 0 ? 0 : Integer.BYTES + count * SAMPLE));
            }
        }
        ByteBuffer out = ByteBuffer.allocate(bytes);
        int index = 0;
        for (var v : vehicles) {
            VecYPR p = v.pos();
            out.putLong(v.id().getMostSignificantBits()).putLong(v.id().getLeastSignificantBits());
            out.putDouble(p.x).putDouble(p.y).putDouble(p.z).put((byte) (v.locomotive() ? 1 : 0));
            if (extended) {
                byte[] id = strings.get(index++);
                out.putFloat(p.getYaw()).putFloat(p.getPitch()).putFloat(p.getRoll());
                out.putShort((short) id.length).put(id);
            }
            if (timeline) {
                byte[] texture = strings.get(index++);
                out.putShort((short) texture.length).put(texture);
                var poses = v.motion().poses();
                out.put((byte) poses.size());
                if (poses.isEmpty()) continue;
                out.putInt(v.motion().firstTick());
                for (var q : poses) {
                    // Relative floats retain sub-block precision even at large world coordinates.
                    out.putFloat((float) (q.x - p.x)).putFloat((float) (q.y - p.y)).putFloat((float) (q.z - p.z));
                    out.putShort(angle(q.getYaw())).putShort(angle(q.getPitch())).putShort(angle(q.getRoll()));
                }
            }
        }
        return out.array();
    }

    private static short angle(float degrees) {
        return (short) Math.round((degrees % 360) * (65536f / 360));
    }

    private static float degrees(ByteBuffer in) {
        return in.getShort() * (360f / 65536);
    }

    private static String readString(ByteBuffer in) {
        if (in.remaining() < Short.BYTES) return null;
        int size = Short.toUnsignedInt(in.getShort());
        if (size > in.remaining()) return null;
        String value = new String(in.array(), in.position(), size, StandardCharsets.UTF_8);
        in.position(in.position() + size);
        return value;
    }

    static List<MapVehicle> decode(byte[] raw, boolean extended, boolean timeline) {
        if (raw == null || raw.length == 0) return List.of();
        ByteBuffer in = ByteBuffer.wrap(raw);
        List<MapVehicle> vehicles = new ArrayList<>();
        while (in.hasRemaining()) {
            if (in.remaining() < (extended ? BASE + POSE : BASE)) return List.of();
            UUID id = new UUID(in.getLong(), in.getLong());
            double x = in.getDouble(), y = in.getDouble(), z = in.getDouble();
            boolean locomotive = in.get() != 0;
            float yaw = 0, pitch = 0, roll = 0;
            String defID = "", texture = "";
            Motion motion = Motion.STILL;
            if (extended) {
                yaw = in.getFloat(); pitch = in.getFloat(); roll = in.getFloat();
                defID = readString(in);
                if (defID == null) return List.of();
            }
            if (timeline) {
                texture = readString(in);
                if (texture == null || !in.hasRemaining()) return List.of();
                int count = Byte.toUnsignedInt(in.get());
                if (count > 0) {
                    if (count > Motion.MAX_POSES || in.remaining() < Integer.BYTES + count * SAMPLE) return List.of();
                    int firstTick = in.getInt();
                    List<VecYPR> poses = new ArrayList<>(count);
                    for (int i = 0; i < count; i++) {
                        poses.add(new VecYPR(x + in.getFloat(), y + in.getFloat(), z + in.getFloat(),
                                degrees(in), degrees(in), degrees(in)));
                    }
                    motion = new Motion(firstTick, poses);
                }
            }
            vehicles.add(new MapVehicle(id, new VecYPR(x, y, z, yaw, pitch, roll), locomotive, defID, texture, motion));
        }
        return vehicles;
    }
}
