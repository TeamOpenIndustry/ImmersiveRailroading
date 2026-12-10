package cam72cam.immersiverailroading.tile;

import cam72cam.immersiverailroading.Config;
import cam72cam.immersiverailroading.IRItems;
import cam72cam.immersiverailroading.items.ItemTrackBlueprint;
import cam72cam.immersiverailroading.items.nbt.RailSettings;
import cam72cam.immersiverailroading.library.GuiTypes;
import cam72cam.immersiverailroading.library.TrackDirection;
import cam72cam.immersiverailroading.library.TrackItems;
import cam72cam.immersiverailroading.net.PreviewRenderPacket;
import cam72cam.immersiverailroading.track.IIterableTrack;
import cam72cam.immersiverailroading.util.MultiSwitchBranch;
import cam72cam.immersiverailroading.util.MultiSwitchInfo;
import cam72cam.immersiverailroading.util.PlacementInfo;
import cam72cam.immersiverailroading.util.RailInfo;
import cam72cam.mod.block.BlockEntityTickable;
import cam72cam.mod.entity.Player;
import cam72cam.mod.entity.boundingbox.IBoundingBox;
import cam72cam.mod.item.ItemStack;
import cam72cam.mod.math.Vec3d;
import cam72cam.mod.serialization.TagCompound;
import cam72cam.mod.serialization.TagField;
import cam72cam.mod.util.Facing;

import java.util.ArrayList;
import java.util.List;

public class TileRailPreview extends BlockEntityTickable {
	private int ticksAlive;
	private RailInfo info;
	private boolean shouldBreakDirect = true;

	@TagField
	private ItemStack item;
	@TagField
	private PlacementInfo placementInfo;
	@TagField
	private PlacementInfo customInfo;

	public ItemStack getItem() {
		return this.item;
	}
	
	public void setup(ItemStack stack, PlacementInfo info) {
		this.item = stack.copy();
		this.placementInfo = info;
		this.markDirty();
	}

	public void setItem(ItemStack stack, Player player) {
		this.item = stack.copy();
		RailSettings settings = RailSettings.from(item);

		if (settings.direction != TrackDirection.NONE) {
			this.placementInfo = this.placementInfo.withDirection(settings.direction);
		}

		info = null;
		if (!settings.isPreview && buildTrack(player)) {
			if (canRemoveAfterBuild()) {
				getWorld().breakBlock(getPos());
			}
			return;
		}
		this.markDirty();
	}

	@Override
	public void load(TagCompound nbt) {
		info = null;
	}

	public void setCustomInfo(PlacementInfo info) {
		this.customInfo = info;
		if (customInfo != null) {
			int selectedOrder = new ItemTrackBlueprint.Data(item).multiSwitchBranchSelected;
			RailSettings settings;
			boolean isMultiSwitchMain = false;

			if (selectedOrder == 0) {
				settings = RailSettings.from(item);
				if (settings.type == TrackItems.MULTISWITCH) {
					MultiSwitchInfo multiSwitchInfo = MultiSwitchInfo.from(item);
					TrackItems realType = multiSwitchInfo.realShapeType() != null ? multiSwitchInfo.realShapeType() : TrackItems.STRAIGHT;
					settings = settings.with(mutable -> mutable.type = realType);
					isMultiSwitchMain = true;
				}
			} else {
				MultiSwitchInfo multiSwitchInfo = MultiSwitchInfo.from(item);
				if (multiSwitchInfo.multiSwitchBranches() != null && selectedOrder <= multiSwitchInfo.multiSwitchBranches().size()) {
					settings = multiSwitchInfo.multiSwitchBranches().get(selectedOrder - 1).settings();
				} else {
					return;
				}
			}

			if (settings.type == TrackItems.TURN || settings.type == TrackItems.TURN_V2
					|| settings.type == TrackItems.STRAIGHT
					|| settings.type == TrackItems.SLOPE) {
				Vec3d placeOffset = new Vec3d(
						customInfo.placementPosition.x - placementInfo.placementPosition.x,
						0,
						customInfo.placementPosition.z - placementInfo.placementPosition.z
				);
				float yaw = settings.type == TrackItems.TURN || settings.type == TrackItems.TURN_V2
						? placementInfo.yaw + ((settings.direction == TrackDirection.LEFT ? -1 : 1) * (Math.abs(settings.degrees) / 2)) //Calculate arc direction for turn
						: placementInfo.yaw; //Simply use its yaw
				Vec3d unit = new Vec3d(0, 0, 1).rotateYaw(yaw);
				int shadowLength = (int) Math.round(placeOffset.dotProduct(unit));
				int length;

				switch (settings.type) {
					case TURN:
					case TURN_V2:
						//Transform it back to radius
						double sin = Math.sin(Math.toRadians(settings.degrees / 2));
						length = sin != 0d
								? Math.max(1, (int) ((shadowLength / 2d) / sin)) + 1
								: 2;
						break;
					case STRAIGHT:
					case SLOPE:
					default:
						length = Math.max(0, shadowLength) + 1;
						break;
				}
				settings = settings.with(b -> b.length = length);
			}

			if (selectedOrder == 0) {
				RailSettings toWrite = isMultiSwitchMain
						? settings.with(mutable -> mutable.type = TrackItems.MULTISWITCH)
						: settings;
				toWrite.write(item);
			} else {
				MultiSwitchInfo.Mutable multiSwitchInfo = MultiSwitchInfo.from(item).mutable();
				if (multiSwitchInfo.multiSwitchBranches != null && selectedOrder <= multiSwitchInfo.multiSwitchBranches.size()) {
					MultiSwitchBranch branch = multiSwitchInfo.multiSwitchBranches.get(selectedOrder - 1);
					RailSettings finalSettings = settings;
					PlacementInfo finalCustomInfo = this.customInfo;
					multiSwitchInfo.multiSwitchBranches.set(selectedOrder - 1, branch.with(m -> {
						m.settings = finalSettings;
						m.customInfo = finalCustomInfo;
					}));
					multiSwitchInfo.immutable().write(item);
				}
			}
		}
		this.markDirty();
	}
	
	public void setPlacementInfo(PlacementInfo info) {
		this.placementInfo = info;
		this.markDirty();
	}
	
	@Override
	public boolean onClick(Player player, Player.Hand hand, Facing facing, Vec3d hit) {
		if (player.isCrouching()) {
			if (getWorld().isServer) {
				this.setPlacementInfo(new PlacementInfo(this.getItem(), player.getRotationYawHead(), hit, true, false));
			}
			return false;
		} else if (getWorld().isClient && !player.getHeldItem(hand).is(IRItems.ITEM_GOLDEN_SPIKE)) {
			GuiTypes.RAIL_PREVIEW.open(player, getPos());
			return true;
		}
		return false;
	}

	@Override
	public ItemStack onPick() {
		if (item == null) {
			return ItemStack.EMPTY;
		}
		ItemStack picked = item.copy();
		MultiSwitchInfo multiSwitchInfo = MultiSwitchInfo.from(picked);
		MultiSwitchInfo pickedInfo = multiSwitchInfo.withoutBranchCustomInfo();
		if (pickedInfo != multiSwitchInfo) {
			pickedInfo.write(picked);
		}
		return picked;
	}

	@Override
	public IBoundingBox getBoundingBox() {
		// Won't be a lot of these in world, extra allocations are fine
		return IBoundingBox.ORIGIN.expand(new Vec3d(1, 0.125, 1));
	}

	@Override
	public IBoundingBox getRenderBoundingBox() {
		return IBoundingBox.INFINITE;// TODO: return real bounding of curve
	}

	public RailInfo getRailInfo() {// Not only for render, but also for build!
		if (getWorld() != null && item != null && (info == null || info.settings == null)) {
			offsetPosition();
		}
		return info;
	}

	public Vec3d getOriginPlacementInfoPos() {
		return placementInfo.placementPosition;
	}

	@Override
	public void markDirty() {
		super.markDirty();
		offsetPosition();
        if (isMulti() && getWorld().isServer) {
			new PreviewRenderPacket(this).sendToAll();
		}
	}

	private void offsetPosition() {
		RailSettings settings = RailSettings.from(item);
		PlacementInfo placementInfoOffset = placementInfo.offset(settings.nearPointData.offset());
		PlacementInfo customInfoOffset = customInfo == null ? null : customInfo.offset(settings.farPointData.offset());

		MultiSwitchInfo multiSwitchInfo = MultiSwitchInfo.from(item);
		List<MultiSwitchBranch> branches = multiSwitchInfo.multiSwitchBranches();
		if (branches != null && !branches.isEmpty()) {
			List<MultiSwitchBranch> offsetBranches = new ArrayList<>(branches.size());
			for (MultiSwitchBranch branch : branches) {
				RailSettings branchSettings = branch.settings();
				Vec3d farOffset = branchSettings != null && branchSettings.farPointData != null
						? branchSettings.farPointData.offset()
						: Vec3d.ZERO;
				PlacementInfo branchCustom = branch.customInfo();
				PlacementInfo branchCustomOffset = branchCustom == null ? null : branchCustom.offset(farOffset);
				offsetBranches.add(branch.with(m -> m.customInfo = branchCustomOffset));
			}
			multiSwitchInfo = multiSwitchInfo.with(m -> m.multiSwitchBranches = offsetBranches);
		}

		// Found edge case: when placementInfo.placementPosition.y == -1, offset + bedThickness is 1, track is not flat,
		// built tracks will be broken, so we change isAboveRails here. TODO: do we have a better way to avoid unexpected breaking?
		if (Math.abs(settings.nearPointData.offset().y + settings.trackFaceTransSetting.bedThickness() - 1) < 1e-4 &&
				((customInfoOffset != null && customInfoOffset.placementPosition.y != placementInfoOffset.placementPosition.y) ||
						(customInfoOffset == null && settings.type == TrackItems.SLOPE))) {
			shouldBreakDirect = false;
		} else {
			shouldBreakDirect = true;
		}

		info = new RailInfo(item, placementInfoOffset, customInfoOffset);
		MultiSwitchInfo finalMultiSwitchInfo = multiSwitchInfo;
		info = info.with(m -> m.multiSwitchInfo = finalMultiSwitchInfo);
	}

	public boolean isMulti() {
		if (getRailInfo().getBuilder(getWorld()) instanceof IIterableTrack) {
			return ((IIterableTrack) getRailInfo().getBuilder(getWorld())).getSubBuilders() != null;
		}
		return false;
	}

	@Override
	public void update() {
		if (getWorld().isServer && isMulti()) {
			getWorld().keepLoaded(getPos());

			if (this.ticksAlive % 20 == 0) {
				new PreviewRenderPacket(this).sendToAll();
			}
			this.ticksAlive ++;
		}
	}

	@Override
	public boolean tryBreak(Player entityPlayer) {
		if (entityPlayer != null && entityPlayer.isCrouching()) {
			return buildTrack(entityPlayer) && canRemoveAfterBuild();
		}
		new PreviewRenderPacket(this.getWorld(), this.getPos()).sendToAll();
		return true;
	}

	private boolean buildTrack(Player player) {
		RailInfo railInfo = getRailInfo();
		if (railInfo == null || !railInfo.build(player, getPos())) {
			return false;
		}
		new PreviewRenderPacket(getWorld(), getPos()).sendToAll();
		return true;
	}

	private boolean canRemoveAfterBuild() {
		return placementInfo.placementPosition.y < 0 && shouldBreakDirect && Config.ConfigDebug.breakTilePreview
				&& getWorld().getBlockEntity(getPos(), TileRailPreview.class) == this;
	}
}
