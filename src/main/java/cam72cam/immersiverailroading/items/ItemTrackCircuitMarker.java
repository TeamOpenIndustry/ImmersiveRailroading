package cam72cam.immersiverailroading.items;

import cam72cam.immersiverailroading.IRItems;
import cam72cam.immersiverailroading.ImmersiveRailroading;
import cam72cam.immersiverailroading.library.Permissions;
import cam72cam.immersiverailroading.track.graph.TrackCircuitMarker;
import cam72cam.immersiverailroading.track.graph.TrackCircuitMarker.Anchor;
import cam72cam.immersiverailroading.track.graph.TrackCircuitMarker.Kind;
import cam72cam.immersiverailroading.track.graph.TrackCircuitNetwork;
import cam72cam.immersiverailroading.track.graph.WorldData;
import cam72cam.immersiverailroading.util.BlockUtil;
import cam72cam.immersiverailroading.util.TrackSnapUtil;
import cam72cam.mod.entity.Player;
import cam72cam.mod.item.ClickResult;
import cam72cam.mod.item.CreativeTab;
import cam72cam.mod.item.CustomItem;
import cam72cam.mod.item.IInventory;
import cam72cam.mod.item.ItemStack;
import cam72cam.mod.math.Vec3d;
import cam72cam.mod.math.Vec3i;
import cam72cam.mod.resource.TransferContext;
import cam72cam.mod.text.PlayerMessage;
import cam72cam.mod.util.Facing;
import cam72cam.mod.world.World;

import java.util.List;
import java.util.Locale;

public class ItemTrackCircuitMarker extends CustomItem {
    public static final double PLACEMENT_RADIUS = TrackSnapUtil.TRACK_AIM_RADIUS;
    private static final double REMOVAL_RADIUS = 0.35;
    private static final String CHAT_KEY = "chat.immersiverailroading:track_circuit.";

    private final Kind kind;

    public ItemTrackCircuitMarker(Kind kind) {
        super(ImmersiveRailroading.MODID, "item_track_circuit_" + kind.id());
        this.kind = kind;
    }

    @Override
    public List<CreativeTab> getCreativeTabs() {
        return List.of(ItemTabs.MAIN_TAB);
    }

    @Override
    public ClickResult onClickBlock(Player player, World world, Vec3i pos, Player.Hand hand, Facing facing, Vec3d hit) {
        boolean rail = BlockUtil.isIRRail(world, pos);
        if (rail && world.isClient) {
            return player.hasPermission(Permissions.AUGMENT_TRACK) ? ClickResult.ACCEPTED : ClickResult.REJECTED;
        }
        Anchor anchor = TrackSnapUtil.getAimedTrackSample(player, world, pos, hit.add(pos), PLACEMENT_RADIUS);
        if (!rail && anchor == null) return ClickResult.PASS;
        return useMarker(player, world, hand, anchor);
    }

    @Override
    public void onClickAir(Player player, World world, Player.Hand hand) {
        if (!world.isServer) return;
        Anchor anchor = TrackSnapUtil.getAimedTrackSample(player, world, null, null, PLACEMENT_RADIUS);
        if (anchor != null) useMarker(player, world, hand, anchor);
    }

    private ClickResult useMarker(Player player, World world, Player.Hand hand, Anchor anchor) {
        if (!player.hasPermission(Permissions.AUGMENT_TRACK)) return ClickResult.REJECTED;
        if (world.isClient) return ClickResult.ACCEPTED;

        WorldData data = WorldData.get(world);
        if (data == null || anchor == null) {
            player.sendActionBarMessage(PlayerMessage.translate(CHAT_KEY + "no_sample"));
            return ClickResult.REJECTED;
        }

        if (!data.syncCircuitAttachments(anchor.path())) {
            player.sendActionBarMessage(PlayerMessage.translate(CHAT_KEY + "unavailable"));
            return ClickResult.REJECTED;
        }

        TrackCircuitMarker existing = data.getCircuitMarker(anchor, kind);
        if (existing != null) {
            if (kind == Kind.RECEIVER) {
                WorldData.TrackCircuitState state = data.getTrackCircuitState(existing);
                TrackCircuitNetwork.Status topology = data.getTrackCircuitTopologyStatus(existing);
                String message = state == WorldData.TrackCircuitState.UNKNOWN && topology != null
                        && topology != TrackCircuitNetwork.Status.READY
                        ? "diagnostic." + topology.name().toLowerCase(Locale.ROOT)
                        : "status." + state.name().toLowerCase(Locale.ROOT);
                player.sendActionBarMessage(PlayerMessage.translate(CHAT_KEY + message));
                return ClickResult.ACCEPTED;
            }
            player.sendActionBarMessage(PlayerMessage.translate(CHAT_KEY + "already_placed"));
            return ClickResult.REJECTED;
        }

        int side = kind == Kind.INSULATOR ? 0 : TrackSnapUtil.getCircuitSampleSide(data, anchor, player.getYawHead());
        if ((side == 0 && kind != Kind.INSULATOR) || !data.placeCircuitMarker(new TrackCircuitMarker(anchor, kind, side))) {
            player.sendActionBarMessage(PlayerMessage.translate(CHAT_KEY + "unavailable"));
            return ClickResult.REJECTED;
        }
        if (!player.isCreative()) {
            player.getHeldItem(hand).shrink(1);
        }
        player.sendActionBarMessage(PlayerMessage.translate(CHAT_KEY + "placed"));
        return ClickResult.ACCEPTED;
    }

    public static boolean isMarker(ItemStack stack) {
        return stack.is(IRItems.ITEM_TRACK_CIRCUIT_RECEIVER)
                || stack.is(IRItems.ITEM_TRACK_CIRCUIT_TRANSMITTER)
                || stack.is(IRItems.ITEM_TRACK_CIRCUIT_INSULATOR);
    }

    static ClickResult removeAimedMarker(Player player, World world, Vec3i block, Vec3d hit) {
        WorldData data = WorldData.get(world);
        if (data == null) return ClickResult.PASS;
        Anchor anchor = TrackSnapUtil.getAimedTrackSample(player, world, block, hit, REMOVAL_RADIUS,
                data::hasCircuitMarker);
        if (anchor == null) return ClickResult.PASS;
        Vec3d position = data.getCircuitSamplePosition(anchor);
        if (position == null) return ClickResult.PASS;
        return finishRemoval(player, world, new Vec3i(position), data.tryRemoveCircuitMarker(anchor));
    }

    static ClickResult removeMarker(Player player, World world, Vec3i pos, Vec3d hit) {
        WorldData data = WorldData.get(world);
        if (data == null) return ClickResult.PASS;
        return finishRemoval(player, world, pos, data.tryRemoveNearestCircuitMarker(pos, hit, REMOVAL_RADIUS));
    }

    private static ClickResult finishRemoval(Player player, World world, Vec3i pos, WorldData.CircuitMarkerRemoval removal) {
        if (removal == null) return ClickResult.PASS;
        if (!removal.removed()) {
            player.sendActionBarMessage(PlayerMessage.translate(CHAT_KEY + "diagnostic.missing_geometry"));
            return ClickResult.REJECTED;
        }

        if (!player.isCreative()) {
            ItemTrackCircuitMarker item = switch (removal.marker().kind()) {
                case RECEIVER -> IRItems.ITEM_TRACK_CIRCUIT_RECEIVER;
                case TRANSMITTER -> IRItems.ITEM_TRACK_CIRCUIT_TRANSMITTER;
                case INSULATOR -> IRItems.ITEM_TRACK_CIRCUIT_INSULATOR;
            };
            ItemStack stack = new ItemStack(item, 1);
            IInventory inventory = player.getInventory();
            for (int slot = 0; slot < inventory.getSlotCount() && !stack.isEmpty(); slot++) {
                stack = inventory.insert(slot, stack, TransferContext.EXECUTE);
            }
            if (!stack.isEmpty()) {
                world.dropItem(stack, pos);
            }
        }
        player.sendActionBarMessage(PlayerMessage.translate(CHAT_KEY + "removed"));
        return ClickResult.ACCEPTED;
    }
}
