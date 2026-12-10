package cam72cam.immersiverailroading.items;

import cam72cam.immersiverailroading.IRItems;
import cam72cam.immersiverailroading.ImmersiveRailroading;
import cam72cam.immersiverailroading.library.Augment;
import cam72cam.immersiverailroading.library.Gauge;
import cam72cam.immersiverailroading.library.Permissions;
import cam72cam.immersiverailroading.library.TrackItems;
import cam72cam.immersiverailroading.multiblock.MultiblockRegistry;
import cam72cam.immersiverailroading.tile.TileRail;
import cam72cam.immersiverailroading.tile.TileRailBase;
import cam72cam.immersiverailroading.util.BlockUtil;
import cam72cam.immersiverailroading.util.IRFuzzy;
import cam72cam.mod.entity.Player;
import cam72cam.mod.item.*;
import cam72cam.mod.math.Vec3d;
import cam72cam.mod.math.Vec3i;
import cam72cam.mod.util.Facing;
import cam72cam.mod.world.World;

import java.util.Collections;
import java.util.List;

public class ItemLargeWrench extends CustomItem {
	public ItemLargeWrench() {
		super(ImmersiveRailroading.MODID, "item_large_wrench");

		Fuzzy steel = Fuzzy.STEEL_INGOT;
		IRFuzzy.registerSteelRecipe(this, 3,
				null, steel, null,
				steel, steel, steel,
				steel, null, steel);
	}

	@Override
	public int getStackSize() {
		return 1;
	}

	@Override
	public List<CreativeTab> getCreativeTabs() {
		return Collections.singletonList(ItemTabs.MAIN_TAB);
	}


	@Override
	public ClickResult onClickBlock(Player player, World world, Vec3i pos, Player.Hand hand, Facing facing, Vec3d hit) {
		boolean rail = BlockUtil.isIRRail(world, pos);
		boolean removeCircuitMarker = player.isCrouching() && player.hasPermission(Permissions.AUGMENT_TRACK);
		if (world.isServer && removeCircuitMarker) {
			ClickResult circuitResult = rail ? ItemTrackCircuitMarker.removeMarker(player, world, pos, hit)
					: ItemTrackCircuitMarker.removeAimedMarker(player, world, pos, hit.add(pos));
			if (circuitResult != ClickResult.PASS) return circuitResult;
		}
		if (rail) {
			TileRailBase te = world.getBlockEntity(pos, TileRailBase.class);
			if (te != null) {
				Augment augment = te.getAugment();
				if (augment != null) {
					if (world.isServer || !removeCircuitMarker) {
						te.setAugment(null);
					}

					if(world.isServer && player.hasPermission(Permissions.AUGMENT_TRACK)) {
						ItemStack stack = new ItemStack(IRItems.ITEM_AUGMENT, 1);
						ItemRailAugment.Data data = new ItemRailAugment.Data(stack);
						data.augment = augment;
						data.gauge = Gauge.from(te.getTrackGauges()[0]);
						data.write();
						world.dropItem(stack, pos);
					}
					return ClickResult.ACCEPTED;
				}
				if (world.isServer) {
					while (te != null) {
						TileRail parent = te.getParentTile();
						if (parent != null) {
							if (te == parent && parent.info.settings.type.isTable()
									&& !parent.info.settings.railBlockPlacementSetting.placeRailGag()) {
								parent.cycleTablePosition(player.isCrouching());
								return ClickResult.ACCEPTED;
							}
							if (parent.info.settings.type == TrackItems.TURNTABLE) {
								parent.clickOnTurnTable(hit.add(pos));
								break;
							} else if (parent.info.settings.type == TrackItems.TRANSFERTABLE){
								parent.clickOnTransferTable(hit.add(pos));
								break;
							}
						}
						te = te.getReplacedTile();
					}
				}
			}
		} else if (player.hasPermission(Permissions.MACHINIST)) {
			for (String key : MultiblockRegistry.keys()) {
				if (MultiblockRegistry.get(key).tryCreate(world, pos)) {
					return ClickResult.ACCEPTED;
				}
			}
		}
		return ClickResult.PASS;
	}

	@Override
	public void onClickAir(Player player, World world, Player.Hand hand) {
		if (world.isServer && player.isCrouching() && player.hasPermission(Permissions.AUGMENT_TRACK)) {
			ItemTrackCircuitMarker.removeAimedMarker(player, world, null, null);
		}
	}

}
