package cam72cam.immersiverailroading.net.offline;

import cam72cam.immersiverailroading.library.SwitchState;
import cam72cam.immersiverailroading.track.graph.TrackMultiGeometrySegment;
import cam72cam.immersiverailroading.track.graph.TrackRegionUtil;
import cam72cam.immersiverailroading.track.graph.WorldData;
import cam72cam.mod.math.Vec3i;
import cam72cam.mod.net.Packet;
import cam72cam.mod.serialization.TagField;
import cam72cam.mod.world.World;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

public class TrackRegionDeltaPacket extends Packet {
    @TagField
    private World world;
    @TagField
    private long id;

    public TrackRegionDeltaPacket() {
        // Reflection
    }

    public TrackRegionDeltaPacket(World world, long id, List<DeltaOp> ops) {
        this.world = world;
        this.id = id;
        this.raw = encode(ops);
    }

    @Override
    protected void handle() {
        WorldData data = WorldData.getOrCreate(world);
        if (data == null) return;

        if (raw == null || raw.length == 0) return;

        // Full snapshots establish the client region before deltas can update it.
        if (!data.hasRegion(id)) return;

        List<DeltaOp> ops = decode(raw, world, id);
        for (DeltaOp op : ops) {
            Vec3i absPos = TrackRegionUtil.toBlockPos(id, op.regionBlockPos);
            switch (op.kind) {
                case PUT -> data.setTrackBlock(absPos, op.block);
                case REMOVE -> data.removeTrackBlock(absPos);
                case SWITCH_STATE -> data.clientApplySwitchStateDelta(id, op.regionBlockPos, op.switchState, op.offline, op.currentTime);
            }
        }
    }

    private static byte[] encode(List<DeltaOp> ops) {
        int size = Integer.BYTES;
        for (DeltaOp op : ops) {
            size += Byte.BYTES + 3 * Integer.BYTES;
            size += switch (op.kind) {
                case PUT -> op.block.sizeBytes();
                case REMOVE -> 0;
                case SWITCH_STATE -> Integer.BYTES + Byte.BYTES + Long.BYTES;
            };
        }
        ByteBuffer buf = ByteBuffer.allocate(size);
        buf.putInt(ops.size());
        for (DeltaOp op : ops) {
            buf.put((byte) op.kind.ordinal());
            buf.putInt(op.regionBlockPos.x);
            buf.putInt(op.regionBlockPos.y);
            buf.putInt(op.regionBlockPos.z);
            switch (op.kind) {
                case PUT -> op.block.write(buf);
                case REMOVE -> {}
                case SWITCH_STATE -> {
                    buf.putInt(op.switchState.ordinal());
                    buf.put((byte) (op.offline ? 1 : 0));
                    buf.putLong(op.currentTime);
                }
            }
        }
        return buf.array();
    }

    private static List<DeltaOp> decode(byte[] raw, World world, long regionId) {
        ByteBuffer buf = ByteBuffer.wrap(raw);
        int count = buf.getInt();
        List<DeltaOp> ops = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            DeltaOp.Kind kind = DeltaOp.Kind.values()[buf.get() & 0xFF];
            Vec3i pos = new Vec3i(buf.getInt(), buf.getInt(), buf.getInt());
            ops.add(switch (kind) {
                case PUT -> DeltaOp.put(pos, new TrackMultiGeometrySegment(buf, world, regionId, pos));
                case REMOVE -> DeltaOp.remove(pos);
                case SWITCH_STATE -> {
                    SwitchState state = SwitchState.values()[buf.getInt()];
                    boolean offline = buf.get() != 0;
                    yield DeltaOp.switchState(pos, state, offline, buf.getLong());
                }
            });
        }
        return ops;
    }

    public record DeltaOp(Kind kind, Vec3i regionBlockPos, TrackMultiGeometrySegment block,
                          SwitchState switchState, boolean offline, long currentTime) {
        // Ordinals are stored in the delta payload.
        public enum Kind { PUT, REMOVE, SWITCH_STATE }

        public static DeltaOp put(Vec3i regionBlockPos, TrackMultiGeometrySegment block) {
            return new DeltaOp(Kind.PUT, regionBlockPos, block, null, false, 0);
        }

        public static DeltaOp remove(Vec3i regionBlockPos) {
            return new DeltaOp(Kind.REMOVE, regionBlockPos, null, null, false, 0);
        }

        public static DeltaOp switchState(Vec3i regionBlockPos, SwitchState state, boolean offline, long currentTime) {
            return new DeltaOp(Kind.SWITCH_STATE, regionBlockPos, null, state, offline, currentTime);
        }
    }
}
