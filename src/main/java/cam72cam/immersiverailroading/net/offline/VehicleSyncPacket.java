package cam72cam.immersiverailroading.net.offline;

import cam72cam.immersiverailroading.track.graph.VehicleData.MapVehicle;
import cam72cam.immersiverailroading.track.graph.WorldData;
import cam72cam.mod.net.Packet;
import cam72cam.mod.serialization.TagField;
import cam72cam.mod.world.World;

import java.util.List;

public class VehicleSyncPacket extends Packet {
    @TagField
    private World world;
    @TagField
    private int view;
    @TagField
    private boolean timeline;

    public VehicleSyncPacket() {}

    public VehicleSyncPacket(World world, List<MapVehicle> vehicles) {
        this(world, vehicles, VehicleRequestPacket.MAP, false);
    }

    VehicleSyncPacket(World world, List<MapVehicle> vehicles, int view, boolean timeline) {
        this.world = world;
        this.view = view;
        this.timeline = timeline;
        this.raw = VehicleCodec.encode(vehicles, view != 0, timeline);
    }

    @Override
    protected void handle() {
        if (world == null || !world.isClient || world != getWorld()) return;
        WorldData data = WorldData.get(world);
        if (data == null) return;
        var vehicles = VehicleCodec.decode(raw, view != 0, timeline);
        if (view == VehicleRequestPacket.WORLD) data.getVehicles().updateViewVehicles(vehicles);
        else data.getVehicles().updateMapVehicles(vehicles);
    }
}
