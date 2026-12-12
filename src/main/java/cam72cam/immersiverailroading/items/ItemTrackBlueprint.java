package cam72cam.immersiverailroading.items;

import cam72cam.immersiverailroading.IRBlocks;
import cam72cam.immersiverailroading.ImmersiveRailroading;
import cam72cam.immersiverailroading.items.nbt.RailSettings;
import cam72cam.immersiverailroading.library.GuiText;
import cam72cam.immersiverailroading.library.GuiTypes;
import cam72cam.immersiverailroading.library.Permissions;
import cam72cam.immersiverailroading.library.TrackDirection;
import cam72cam.immersiverailroading.library.TrackItems;
import cam72cam.immersiverailroading.registry.DefinitionManager;
import cam72cam.immersiverailroading.registry.TrackDefinition;
import cam72cam.immersiverailroading.tile.TileRailPreview;
import cam72cam.immersiverailroading.util.*;
import cam72cam.mod.entity.Player;
import cam72cam.mod.item.*;
import cam72cam.mod.math.Vec3d;
import cam72cam.mod.math.Vec3i;
import cam72cam.mod.serialization.TagField;
import cam72cam.mod.util.Facing;
import cam72cam.mod.world.World;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static cam72cam.immersiverailroading.util.TrackSnapUtil.applySnapAndAdjust;

public class ItemTrackBlueprint extends CustomItem {
	public ItemTrackBlueprint() {
		super(ImmersiveRailroading.MODID, "item_rail");

		Fuzzy steel = Fuzzy.STEEL_INGOT;
		IRFuzzy.registerSteelRecipe(this, 3,
				steel, null, steel,
				steel, Fuzzy.PAPER, steel,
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
	public void onClickAir(Player player, World world, Player.Hand hand) {
		if (hand != Player.Hand.PRIMARY) return;

		ItemStack snappedStack = player.getHeldItem(hand).copy();
		boolean preview = RailSettings.from(snappedStack).isPreview;
		TrackSnapUtil.SnappedResult result = applySnapAndAdjust(player, world, null, null, snappedStack, true, preview);
		if (result == null) {
			if (world.isClient) GuiTypes.RAIL.open(player);
		} else if (world.isServer && player.hasPermission(Permissions.BUILD_TRACK)) {
			placeTrack(player, world, snappedStack, preview, result);
		}
	}
	
	@Override
    public ClickResult onClickBlock(Player player, World world, Vec3i pos, Player.Hand hand, Facing facing, Vec3d hit) {
		ItemStack stack = player.getHeldItem(hand);
		RailSettings stackInfo = RailSettings.from(stack);

		if (world.isServer && hand == Player.Hand.SECONDARY) {
			ItemStack blockinfo = world.getItemStack(pos);
			if (player.isCrouching()) {
				stackInfo = stackInfo.with(b -> b.railBedFill = blockinfo);
			} else {
				stackInfo = stackInfo.with(b -> b.railBed = blockinfo);
			}
			stackInfo.write(stack);
			return ClickResult.ACCEPTED;
		}

		ItemStack snappedStack = stack.copy();
		TrackSnapUtil.SnappedResult result = applySnapAndAdjust(player, world, pos, hit, snappedStack, true, stackInfo.isPreview);
		return placeTrack(player, world, snappedStack, stackInfo.isPreview, result);
	}

	private ClickResult placeTrack(Player player, World world, ItemStack snappedStack, boolean preview,
								   TrackSnapUtil.SnappedResult result) {
		Vec3i pos = result.pos();
		Vec3d hit = result.hit();
		float yaw = result.yaw();
		boolean snapped = result.succeeded();

		if (preview) { //TODO: TilePreview RailBase not get offset in so many cases
			if(!BlockUtil.canBeReplaced(world, pos, false)) return ClickResult.REJECTED;

			world.setBlock(pos, IRBlocks.BLOCK_RAIL_PREVIEW);
			TileRailPreview te = world.getBlockEntity(pos, TileRailPreview.class);
			if (te != null) {
				PlacementInfo placementInfo = new PlacementInfo(snappedStack, yaw, new Vec3d(hit.x, Math.floor(hit.y), hit.z), true, snapped);
				// For TilePreview, to update offset properly we need to use Vec3i PlacementInfo, TilePreview will handle offset itself!
				te.setup(snappedStack, placementInfo);
			}
			return ClickResult.ACCEPTED;
		}

		PlacementInfo placementInfo = new PlacementInfo(snappedStack, yaw, new Vec3d(hit.x, Math.floor(hit.y), hit.z), true, snapped);
		placementInfo = placementInfo.offset(RailSettings.from(snappedStack).nearPointData.offset());

		RailInfo info = new RailInfo(snappedStack, placementInfo, null);
		info.build(player, pos);
		return ClickResult.ACCEPTED;
    }

	@Override
	public List<String> getTooltip(ItemStack stack) {
		List<String> tooltip = new ArrayList<>();
        RailSettings settings = RailSettings.from(stack);
		TrackDefinition track = DefinitionManager.getTrack(settings.track);

		String indented = "    - %s";

		tooltip.add(GuiText.TRACK_TYPE.toString(""));
		tooltip.add(String.format(indented, GuiText.TRACK_TYPE.toString(settings.type)));
		tooltip.add(String.format(indented, GuiText.TRACK_LENGTH.toString(settings.length)));
		tooltip.add(String.format(indented, GuiText.TRACK_GAUGE.toString(settings.gauge)));
		// TODO move checks for if applicable to enum
		if (settings.type.hasQuarters()) {
			tooltip.add(String.format(indented, GuiText.TRACK_QUARTERS.toString(settings.degrees)));
		}
		if (settings.type.hasCurvosity()) {
			tooltip.add(String.format(indented, GuiText.TRACK_CURVOSITY.toString(String.format("%.2f", settings.curvosity))));
		}

		tooltip.add(GuiText.SELECTOR_TRACK.toString(""));
		tooltip.add(String.format(indented, track.name));
		if (track.modelerName != null) {
			tooltip.add("    " + String.format(indented, track.modelerName));
		}
		if (track.packName != null) {
			tooltip.add("    " + String.format(indented, track.packName));
		}
		if (!settings.railBed.isEmpty()) {
			tooltip.add(String.format(indented, GuiText.TRACK_RAIL_BED.toString(settings.railBed.getDisplayName())));
		}
		if (!settings.railBedFill.isEmpty()) {
			tooltip.add(String.format(indented, GuiText.TRACK_RAIL_BED_FILL.toString(settings.railBedFill.getDisplayName())));
		}

		if (settings.nearPointData.posType() == settings.farPointData.posType()) {
			//The same type on both ends
			tooltip.add(GuiText.TRACK_POSITION.toString(settings.nearPointData.posType()));
		} else {
			tooltip.add(GuiText.TRACK_POSITION_NEAR.toString(settings.nearPointData.posType()));
			tooltip.add(GuiText.TRACK_POSITION_FAR.toString(settings.farPointData.posType()));
		}

		if (settings.type.hasSmoothing()) {
			tooltip.add(String.format(indented, GuiText.TRACK_SMOOTHING.toString(settings.smoothing)));
		}
		if (settings.type.hasDirection()) {
			tooltip.add(String.format(indented, GuiText.TRACK_DIRECTION.toString(settings.direction)));
		}

		if (settings.isPreview) {
			tooltip.add(GuiText.TRACK_PLACE_BLUEPRINT_TRUE.toString());
		}

		return tooltip;



        /*return Arrays.asList(
		);*/
	}

	public static class Data extends ItemDataSerializer {
		// 0 for original gui, 1 for TrackExtraGui, 2 for TrackEndPointGui
		@TagField
		public int guiOpenType;

		@TagField
		public boolean unlockGuiTurnDegree;

		@TagField
		public int multiSwitchBranchSelected;

		public Data(ItemStack stack) {
			super(stack);
		}

		public static void writeTo(ItemStack stack, int targetGuiOpenType, boolean unlockGuiTurnDegree, int multiSwitchBranchSelected) {
			ItemTrackBlueprint.Data data = new ItemTrackBlueprint.Data(stack);
			data.guiOpenType = targetGuiOpenType;
			data.unlockGuiTurnDegree = unlockGuiTurnDegree;
			data.multiSwitchBranchSelected = multiSwitchBranchSelected;
			data.write();
		}
	}

}
