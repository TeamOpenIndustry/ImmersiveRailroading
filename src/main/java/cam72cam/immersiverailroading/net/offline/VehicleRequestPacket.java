package cam72cam.immersiverailroading.net.offline;

import cam72cam.immersiverailroading.track.graph.WorldData;
import cam72cam.mod.net.Packet;
import cam72cam.mod.serialization.TagField;
import cam72cam.mod.world.World;

public class VehicleRequestPacket extends Packet {
    @TagField
    private World world;
    @TagField
    private int minX, minZ, maxX, maxZ;

    // Absent on older clients: reply with the original fixed-size map format.
    @TagField
    private int view;
    @TagField
    private boolean timeline;
    static final int MAP = 1, WORLD = 2;

    public VehicleRequestPacket() {}

    public VehicleRequestPacket(World world, int minX, int minZ, int maxX, int maxZ) {
        this(world, minX, minZ, maxX, maxZ, false);
    }

    public VehicleRequestPacket(World world, int minX, int minZ, int maxX, int maxZ, boolean worldView) {
        this.view = worldView ? WORLD : MAP;
        this.timeline = worldView;
        this.world = world;
        this.minX = minX;
        this.minZ = minZ;
        this.maxX = maxX;
        this.maxZ = maxZ;
    }

    @Override
    protected void handle() {
        if (world == null || world != getPlayer().getWorld()) return;
        WorldData data = WorldData.get(world);
        if (data != null && world.isServer) {
            new VehicleSyncPacket(world, data.getVehicles().findMapVehicles(minX, minZ, maxX, maxZ), view, timeline && view == WORLD)
                    .sendToPlayer(getPlayer());
        }
    }
}