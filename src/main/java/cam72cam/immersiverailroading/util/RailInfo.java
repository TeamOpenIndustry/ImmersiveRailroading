package cam72cam.immersiverailroading.util;

import cam72cam.immersiverailroading.Config;
import cam72cam.immersiverailroading.Config.ConfigDamage;
import cam72cam.immersiverailroading.IRItems;
import cam72cam.immersiverailroading.items.ItemRail;
import cam72cam.immersiverailroading.items.nbt.RailSettings;
import cam72cam.immersiverailroading.library.*;
import cam72cam.immersiverailroading.model.TrackModel;
import cam72cam.immersiverailroading.registry.DefinitionManager;
import cam72cam.immersiverailroading.registry.TrackDefinition;
import cam72cam.mod.util.collection.ExpireableMap;
import cam72cam.immersiverailroading.track.*;
import cam72cam.mod.serialization.*;
import cam72cam.mod.entity.Player;
import cam72cam.mod.item.ItemStack;
import cam72cam.mod.math.Vec3d;
import cam72cam.mod.math.Vec3i;
import cam72cam.mod.world.World;

import java.util.*;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;

@TagMapped(RailInfo.TagMapper.class)
public class RailInfo {
	public final RailSettings settings;
	public final PlacementInfo placementInfo;
	public final PlacementInfo customInfo;

	// The switch root supplies the active route for both pathing and rendering.
	public final SwitchState switchState;
	public final SwitchState switchForced;
	public final double tablePos;

	public final String uniqueID;
	public final boolean itemHeld;

	// 0 = normal or continuation section, 1 = switch main, 2 and up = diverging routes
	public final int switchBranchIndex;

	// multi switch info
	public final MultiSwitchInfo multiSwitchInfo;

	public RailInfo(RailSettings settings, PlacementInfo placementInfo, PlacementInfo customInfo, SwitchState switchState, SwitchState switchForced, double tablePos, MultiSwitchInfo multiSwitchInfo) {
		this(settings, placementInfo, customInfo, switchState, switchForced, tablePos, false, 0, multiSwitchInfo);
	}

	public RailInfo(RailSettings settings, PlacementInfo placementInfo, PlacementInfo customInfo, SwitchState switchState, SwitchState switchForced, double tablePos, boolean itemHeld, MultiSwitchInfo multiSwitchInfo) {
		this(settings, placementInfo, customInfo, switchState, switchForced, tablePos, itemHeld, 0, multiSwitchInfo);
	}

	public RailInfo(RailSettings settings, PlacementInfo placementInfo, PlacementInfo customInfo, SwitchState switchState, SwitchState switchForced, double tablePos, boolean itemHeld, int switchBranchIndex, MultiSwitchInfo multiSwitchInfo) {
		if (customInfo == null) {
			customInfo = placementInfo;
			//#1566: Use customInfo to adjust slope height
			if (settings.type == TrackItems.SLOPE) {
				customInfo = customInfo.offset(new Vec3i(0,1,0));
			}
		}

		this.settings = settings;
		this.placementInfo = placementInfo;
		this.customInfo = customInfo;
		this.switchState = switchState;
		this.switchForced = switchForced;
		this.tablePos = tablePos;
		this.itemHeld = itemHeld;
		this.switchBranchIndex = switchBranchIndex;
		this.multiSwitchInfo = multiSwitchInfo;
		this.uniqueID = generateID();
	}
	private String generateID() {
		Object[] props = new Object [] {
				this.settings.type,
				this.settings.pickType,
				this.settings.length,
				this.settings.degrees,
				this.settings.curvosity,
				this.settings.nearPointData,
				this.settings.farPointData,
				this.settings.trackFaceTransSetting,
				this.settings.railBlockPlacementSetting.railPosition(),
				this.settings.railBed,
				this.settings.gauge,
				this.settings.track,
				this.settings.smoothing,
				this.settings.isGradeCrossing,
				this.switchState,
				this.switchForced,
				this.tablePos,
				this.placementInfo.yaw,
				this.placementInfo.direction,
				this.customInfo.yaw,
				this.customInfo.direction,
				this.switchBranchIndex
		};
		String id = Arrays.toString(props);
		if (!placementInfo.placementPosition.equals(customInfo.placementPosition)
				|| this.settings.nearPointData.posType() != TrackPositionType.FIXED
				|| this.settings.farPointData.posType() != TrackPositionType.FIXED) {
			id += placementInfo.placementPosition.subtract(customInfo.placementPosition);
		}
		if (placementInfo.control != null) {
			id += placementInfo.control;
		}
		if (customInfo.control != null) {
			id += customInfo.control;
		}
		if (settings.type == TrackItems.TURNTABLE) {
			id += Config.ConfigBalance.AnglePlacementSegmentation;
			id += getTableCenter().subtract(placementInfo.placementPosition);
		}
		if (settings.type == TrackItems.TRANSFERTABLE) {
			id += ":" + settings.transfertableEntryCount + ":" + settings.transfertableEntrySpacing;
		}
		if (settings.type.isTable()) {
			// Table footprints are cached relative to the builder, not the placement point.
			id += placementInfo.placementPosition;
			id += this.itemHeld;
		}
		if(this.settings.rollAndOffsetInfo != null){
			id += this.settings.rollAndOffsetInfo;
        }
		if(this.settings.pickRollAndOffsetInfo != null){
			id += this.settings.pickRollAndOffsetInfo;
		}
		if(this.multiSwitchInfo != null) {
			id += this.multiSwitchInfo;
		}
		return id;
	}

	public RailInfo(ItemStack stack, PlacementInfo placementInfo, PlacementInfo customInfo) {
		this(RailSettings.from(stack), placementInfo, customInfo, MultiSwitchInfo.from(stack));
	}

	public RailInfo(RailSettings settings, PlacementInfo placementInfo, PlacementInfo customInfo, MultiSwitchInfo multiSwitchInfo) {
		this(settings, placementInfo, customInfo, SwitchState.NONE, SwitchState.NONE, 0, multiSwitchInfo);
	}

	public ItemStack getRailBed(int heightAboveParent) {
		// The upper table layer is only for track lookup and wrench hits, including the rim.
		return heightAboveParent == 1 && settings.type.isTable() ? ItemStack.EMPTY : settings.railBed;
	}

	/** Deck center relative to the builder origin (or the parent block after placement). */
	public Vec3d getTableCenter() {
		Vec3d origin = placementInfo.placementPosition;
		if (settings.type == TrackItems.TURNTABLE) {
			Vec3d pivot = origin.add(VecUtil.fromYaw(settings.length, placementInfo.yaw));
			if (settings.nearPointData.posType() != TrackPositionType.FIXED) {
				return pivot.add(0, 1, 0);
			}
			// Ignore trigonometric roundoff at exact block boundaries, including negative coordinates.
			return new Vec3d(Math.floor(pivot.x + 1e-9) + 0.5, pivot.y + 1, Math.floor(pivot.z + 1e-9) + 0.5);
		}
		return origin.add(new Vec3d(-tablePos, 1, (settings.length - 1) / 2d).rotateYaw(placementInfo.yaw));
	}

	public float getTableYaw() {
		return settings.type == TrackItems.TURNTABLE ? placementInfo.yaw - (float) tablePos : placementInfo.yaw;
	}

	public RailInfo withSettings(Consumer<RailSettings.Mutable> mod) {
		return with(b -> b.settings = b.settings.with(mod));
	}

	public RailInfo offset(Vec3i offset) {
		return with(b -> {
			b.placementInfo = placementInfo.offset(offset);
			b.customInfo = b.customInfo != null ? b.customInfo.offset(offset) : null;
		});
	}

	public static class Mutable {
		@TagField("settings")
		public RailSettings settings;
		@TagField("placement")
		public PlacementInfo placementInfo;
		@TagField("custom")
		public PlacementInfo customInfo;
		@TagField("switchState")
		public SwitchState switchState;
		@TagField("switchForced")
		public SwitchState switchForced;
		@TagField("tablePos")
		public double tablePos;
		@TagField("switchBranchIndex")
		public int switchBranchIndex;
		@TagField("multiSwitchInfo")
		public MultiSwitchInfo multiSwitchInfo;

		// Not serialized
		public boolean itemHeld;

		private Mutable(RailInfo info) {
			this.settings = info.settings;
			this.placementInfo = info.placementInfo;
			this.customInfo = info.customInfo;
			this.switchState = info.switchState;
			this.switchForced = info.switchForced;
			this.tablePos = info.tablePos;
			this.itemHeld = info.itemHeld;
			this.switchBranchIndex = info.switchBranchIndex;
			this.multiSwitchInfo = info.multiSwitchInfo;
		}

		private Mutable(TagCompound data) throws SerializationException {
			// Defaults
			tablePos = 0;
			itemHeld = false;
			multiSwitchInfo = null;

			TagSerializer.deserialize(data, this);
		}

		public RailInfo immutable() {
			return new RailInfo(
					settings,
					placementInfo,
					customInfo,
					switchState,
					switchForced,
					tablePos,
					itemHeld,
					switchBranchIndex,
					multiSwitchInfo
			);
		}
	}

	public RailInfo with(Consumer<Mutable> mod) {
		Mutable mut = new Mutable(this);
		mod.accept(mut);
		return mut.immutable();
	}


	// Use the placed main geometry without rebuilding the entire switch for every path lookup.
	private RailInfo switchMain;
	public RailInfo getSwitchMain() {
		if (switchMain == null) {
			TrackItems shape = settings.type == TrackItems.MULTISWITCH && multiSwitchInfo != null
					? multiSwitchInfo.realShapeType() : TrackItems.STRAIGHT;
			switchMain = withSettings(m -> m.type = shape != null ? shape : TrackItems.STRAIGHT);
		}
		return switchMain;
	}

	public ExpireableMap<Vec3i, BuilderBase> builders = new ExpireableMap<>();
	public BuilderBase getBuilder(World world, Vec3i pos) {
		BuilderBase builder = builders.get(pos);
		if (builder == null) {
			builder = constructBuilder(world, pos);
			builders.put(pos, builder);
		}
		return builder;
	}
	private BuilderBase constructBuilder(World world, Vec3i pos) {
		switch (settings.type) {
		case STRAIGHT:
			return new BuilderStraight(this, world, pos);
		case CROSSING:
			return new BuilderCrossing(this, world, pos);
		case SLOPE:
			return new BuilderSlope(this, world, pos);
		case TURN:
			return new BuilderTurn(this, world, pos);
		case TURN_V2:
			return new BuilderTurnV2(this, world, pos);
		case CUBICPARABOLA:
			return new BuilderCubicParabola(this,world,pos);
		case SWITCH:
			return new BuilderSwitch(this, world, pos);
		case TURNTABLE:
			return new BuilderTurnTable(this, world, pos);
		case TRANSFERTABLE:
			return new BuilderTransferTable(this, world, pos);
		case CUSTOM:
			return new BuilderCubicCurve(this, world, pos);
		case MULTISWITCH:
			return new BuilderMultiSwitch(this, world, pos);
		}
		return null;
	}

	public BuilderBase getBuilder(World world) {
		return getBuilder(world, Vec3i.ZERO);
	}

    private class MaterialManager {
		private final Function<ItemStack, Boolean> material;
		private final int count;
		private final ItemStack[] examples;
		private final boolean isDrop;

		MaterialManager(boolean isDrop, int count, Function<ItemStack, Boolean> material, ItemStack... examples) {
			this.material = material;
			this.count = count;
			this.examples = examples;
			this.isDrop = isDrop;
		}

		public MaterialManager(int count, Function<ItemStack, Boolean> material, List<ItemStack> examples) {
			this(true, count, material, examples.toArray(new ItemStack[0]));
		}

		private boolean checkMaterials(Player player) {
			int found = 0;
			for (int i = 0; i < player.getInventory().getSlotCount(); i++) {
				ItemStack stack = player.getInventory().get(i);
				if (material.apply(stack) && (!stack.is(IRItems.ITEM_RAIL) || new ItemRail.Data(stack).gauge == settings.gauge)) {
					found += stack.getCount();
				}
			}

			if (found < count) {
				String example = Arrays.stream(examples).map(ItemStack::getDisplayName).limit(5).collect(Collectors.joining(" | "));
				if (examples.length > 3) {
					example = example + ", ... ";
				}
				player.sendMessage(ChatText.BUILD_MISSING.getMessage(count - found, example));
				return false;
			}
			return true;
		}

		private List<ItemStack> useMaterials(Player player) {
			List<ItemStack> drops = new ArrayList<>();
			int required = this.count;
			for (int i = 0; i < player.getInventory().getSlotCount(); i++) {
				ItemStack stack = player.getInventory().get(i);
				if (material.apply(stack) && (!stack.is(IRItems.ITEM_RAIL) || new ItemRail.Data(stack).gauge == settings.gauge)) {
					if (required > stack.getCount()) {
						required -= stack.getCount();
						ItemStack copy = stack.copy();
						copy.setCount(stack.getCount());
						drops.add(copy);
						stack.setCount(0);
						player.getInventory().set(i, stack);
					} else if (required != 0) {
						ItemStack copy = stack.copy();
						copy.setCount(required);
						drops.add(copy);
						stack.setCount(stack.getCount() - required);
						player.getInventory().set(i, stack);
						required = 0;
					}
				}
			}
			return this.isDrop ? drops : Collections.emptyList();
		}
	}

	public boolean build(Player player, Vec3i pos) {
		return this.build(player, pos, true) != null;
	}

	public List<ItemStack> build(Player player, Vec3i pos, boolean placeTrack) {
		if (placeTrack && !settings.supportsBlockPathing(multiSwitchInfo)) return null;
		BuilderBase builder = getBuilder(player.getWorld(), pos);

		if (!player.hasPermission(Permissions.BUILD_TRACK)) {
			return null;
		}

		if (player.isCreative() && ConfigDamage.creativePlacementClearsBlocks && placeTrack) {
			if (player.getWorld().isServer) {
				builder.clearArea();
			}
		}

		if (!placeTrack || (placeTrack && builder.canBuild())) {
			if (player.getWorld().isServer) {
				if (player.isCreative() && placeTrack) {
					builder.build();
					return Collections.emptyList();
				}

				// Survival check

				TrackDefinition def = getDefinition();

				List<MaterialManager> materials = new ArrayList<>();

				if (!settings.railBed.isEmpty()) {
					materials.add(new MaterialManager(true, builder.costBed(), settings.railBed::is, settings.railBed));
				}
				if (!settings.railBedFill.isEmpty()) {
					materials.add(new MaterialManager(false, builder.costFill(), settings.railBedFill::is, settings.railBedFill));
				}

				List<TrackDefinition.TrackMaterial> tieParts = def.materials.get(TrackComponent.TIE);
				List<TrackDefinition.TrackMaterial> railParts = def.materials.get(TrackComponent.RAIL);
				List<TrackDefinition.TrackMaterial> bedParts = def.materials.get(TrackComponent.BED);

				if (tieParts != null) {
					for (TrackDefinition.TrackMaterial tiePart : tieParts) {
						materials.add(new MaterialManager((int) Math.ceil(builder.costTies() * tiePart.cost), tiePart::matches, tiePart.examples(settings.gauge)));
					}
				}
				if (railParts != null) {
					for (TrackDefinition.TrackMaterial railPart : railParts) {
						materials.add(new MaterialManager((int) Math.ceil(builder.costRails() * railPart.cost), railPart::matches, railPart.examples(settings.gauge)));
					}
				}
				if (bedParts != null) {
					for (TrackDefinition.TrackMaterial bedPart : bedParts) {
						materials.add(new MaterialManager((int) Math.ceil(builder.costBed() * bedPart.cost), bedPart::matches, bedPart.examples(settings.gauge)));
					}
				}

				boolean isOk = true;
				for (MaterialManager material : materials) {
					isOk = isOk & material.checkMaterials(player);
				}
				if (!isOk) {
					return null;
				}

				List<ItemStack> drops = new ArrayList<>();

				for (MaterialManager material : materials) {
					drops.addAll(material.useMaterials(player));
				}

				builder.setDrops(drops);
				if (placeTrack) builder.build();
				return drops;
			}
		}
		return null;
	}

	public TrackDefinition getDefinition() {
		return DefinitionManager.getTrack(settings.track);
	}

	public TrackModel getTrackModel() {
		return DefinitionManager.getTrack(settings.track, settings.gauge.value());
	}

	private double trackHeight = -1;
	public double getTrackHeight() {
		if (trackHeight == -1) {
			TrackModel model = getTrackModel();
			trackHeight = model.getHeight();
		}
		return trackHeight;
	}

	public static class TagMapper implements cam72cam.mod.serialization.TagMapper<RailInfo> {
		@Override
		public TagAccessor<RailInfo> apply(Class<RailInfo> type, String fieldName, TagField tag) {
			return new TagAccessor<>(
					(d, o) -> {
						if (o == null) {
							d.remove(fieldName);
							return;
						}
						TagCompound info = new TagCompound();
						TagSerializer.serialize(info, new Mutable(o));
						d.set(fieldName, info);
					},
					(d, w) -> d.hasKey(fieldName) ? new Mutable(d.get(fieldName)).immutable() : legacy(d)
			);
		}

		private static RailInfo legacy(TagCompound nbt) {
			// LEGACY
			// TODO REMOVE 2.0

			if (!nbt.hasKey("type") || !nbt.hasKey("turnQuarters")) {
				return null;
			}

			TrackItems type = TrackItems.valueOf(nbt.getString("type"));
			int length = nbt.getInteger("length");
			int quarters = nbt.getInteger("turnQuarters");
			ItemStack railBed = new ItemStack(nbt.get("railBed"));
			Gauge gauge = Gauge.from(nbt.getDouble("gauge"));

			if (type == TrackItems.SWITCH) {
				quarters = 4;
			}

			TagCompound newPositionFormat = new TagCompound();
			newPositionFormat.setDouble("x", nbt.getDouble("placementPositionX"));
			newPositionFormat.setDouble("y", nbt.getDouble("placementPositionY"));
			newPositionFormat.setDouble("z", nbt.getDouble("placementPositionZ"));
			nbt.set("placementPosition", newPositionFormat);

			PlacementInfo placementInfo = new PlacementInfo(nbt);
			placementInfo = new PlacementInfo(placementInfo.placementPosition, placementInfo.direction, placementInfo.yaw, null);

			SwitchState switchState = SwitchState.values()[nbt.getInteger("switchState")];
			SwitchState switchForced = SwitchState.values()[nbt.getInteger("switchForced")];
			double tablePos = nbt.getDouble("tablePos");

			RailSettings settings = new RailSettings(
					gauge,
					"default",
					type, type,
					length,
					quarters / 4F * 90,
					1,
					type == TrackItems.SLOPE ? TrackSmoothing.NEITHER : TrackSmoothing.BOTH ,
					new EndPointData(0), new EndPointData(10),
					RollAndOffsetInfo.getDefault(), RollAndOffsetInfo.getDefault(),
					TrackDirection.NONE,
					new TrackFaceTransSetting(),
					railBed, cam72cam.mod.item.ItemStack.EMPTY,
					false,
					false,
					1, 1,
					new RailBlockPlacementSetting()
			);
			return new RailInfo(settings, placementInfo, null, switchState, switchForced, tablePos, null);
		}
	}

	public static class SubInfosMapper implements cam72cam.mod.serialization.TagMapper<List<RailInfo>> {
		@Override
		public TagAccessor<List<RailInfo>> apply(Class<List<RailInfo>> type, String fieldName, TagField tag) {
			return new TagAccessor<>(
					(nbt, infos) -> {
						if(infos != null && !infos.isEmpty()) {
							TagCompound infoNBT = new TagCompound();
							infoNBT.setInteger("count", infos.size());
							for (int i = 0; i < infos.size(); i++) {
								TagCompound infoTag = new TagCompound();
                                try {
                                    TagSerializer.serialize(infoTag, new Mutable(infos.get(i)));
									infoNBT.set("subinfo_" + i, infoTag);
                                } catch (SerializationException e) {
                                    throw new RuntimeException(e);
                                }
                            }
							nbt.set(fieldName, infoNBT);
						} else {
							nbt.remove(fieldName);
						}
					},
					(nbt, world) -> {
						List<RailInfo> infos = new ArrayList<>();
						if (nbt.hasKey(fieldName)) {
							TagCompound infoNBT = nbt.get(fieldName);
							int count = infoNBT.getInteger("count");
							for (int i = 0; i < count; i++) {
                                try {
                                    infos.add(new Mutable(infoNBT.get("subinfo_" + i)).immutable());
                                } catch (SerializationException e) {
                                    throw new RuntimeException(e);
                                }
                            }
						}
						return infos;
					}
			);
		}
	}
}
