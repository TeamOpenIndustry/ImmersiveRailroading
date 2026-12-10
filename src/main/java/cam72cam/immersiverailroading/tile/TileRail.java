package cam72cam.immersiverailroading.tile;

import cam72cam.immersiverailroading.Config;
import cam72cam.immersiverailroading.ConfigGraphics;
import cam72cam.immersiverailroading.IRBlocks;
import cam72cam.immersiverailroading.ImmersiveRailroading;
import cam72cam.immersiverailroading.entity.EntityCoupleableRollingStock;
import cam72cam.immersiverailroading.entity.physics.Simulation;
import cam72cam.immersiverailroading.library.SwitchState;
import cam72cam.immersiverailroading.library.TrackItems;
import cam72cam.immersiverailroading.registry.DefinitionManager;
import cam72cam.immersiverailroading.track.TrackBase;
import cam72cam.immersiverailroading.track.graph.TrackCircuitMarker.Attachment;
import cam72cam.immersiverailroading.track.graph.TrackCircuitMarker.Kind;
import cam72cam.immersiverailroading.track.graph.TrackMultiGeometrySegment;
import cam72cam.immersiverailroading.track.graph.WorldData;
import cam72cam.immersiverailroading.util.MathUtil;
import cam72cam.immersiverailroading.util.RailInfo;
import cam72cam.mod.entity.boundingbox.IBoundingBox;
import cam72cam.mod.item.ItemStack;
import cam72cam.mod.math.Rotation;
import cam72cam.mod.math.Vec3d;
import cam72cam.mod.math.Vec3i;
import cam72cam.mod.serialization.TagCompound;
import cam72cam.mod.serialization.TagField;
import cam72cam.mod.serialization.TagMapper;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class TileRail extends TileRailBase {
	private static final int CIRCUIT_SYNC_RETRY_TICKS = 20;
	@TagField(value = "circuitAttachments", mapper = CircuitAttachmentsMapper.class)
	private Set<Attachment> circuitAttachments = Set.of();
	private long nextCircuitSyncTick = Long.MAX_VALUE;

	@TagField("info")
	public RailInfo info;

	@TagField(value = "subInfos", mapper = RailInfo.subInfosMapper.class)
	public List<RailInfo> subInfos;

	@TagField(value = "subInfoPos", mapper = Vec3iListMapper.class)
	public List<Vec3i> subInfoPos;

	@TagField("buildTimeMs")
	private long buildTimeMs = 0;

	@TagField("tableIndex")
	private int tableIndex;

	@TagField(value = "drops", typeHint = ItemStack.class, mapper = DropsMapper.class)
	private List<ItemStack> drops;

	private IBoundingBox boundingBox;
	@Override
    public IBoundingBox getRenderBoundingBox() {
		if (info == null) {
			return IBoundingBox.ORIGIN;
		}
		if (boundingBox == null) {
			int length = (int) info.settings.getValidSize();
			if (info.settings.type == TrackItems.CUSTOM && !info.customInfo.placementPosition.equals(info.placementInfo.placementPosition)) {
				length = (int) info.customInfo.placementPosition.distanceTo(info.placementInfo.placementPosition);
			}
			if (info.settings.type == TrackItems.TRANSFERTABLE) {
				//It is rectangular and length&width may differ a lot
				length = Math.max(info.settings.length, info.settings.transfertableEntrySpacing * info.settings.transfertableEntryCount);
			}
			boundingBox = IBoundingBox.ORIGIN.grow(new Vec3d(length, length, length));
		}
		return boundingBox;
	}
	
	@Override
	public double getRenderDistance() {
		return ConfigGraphics.TrackRenderDistance;
	}

	public void setSwitchState(SwitchState state) {
		if (state != info.switchState) {
			info = info.with(b -> b.switchState = state);
			this.markDirty();

			TileRail parent = getParentTileWithoutDamage();
			if(parent != null) {
				parent.info = parent.info.with(b -> b.switchState = state);
				boolean updatePlacementInfo = false;
				if(parent.subInfos != null && !parent.subInfos.isEmpty()) {
					if(!info.placementInfo.placementPosition.equals(parent.subInfos.get(info.switchBranchIndex - 2).placementInfo.placementPosition)) {
						updatePlacementInfo = true;
					}
					parent.subInfos.set(info.switchBranchIndex - 2, info);
				}
				long currentTime = System.currentTimeMillis();
				parent.setBuildTimeMs(currentTime);
				parent.markAllDirty();
				if(updatePlacementInfo) { //todo we need better solution
					WorldData.get(getWorld()).setTrackBlock(parent.getPos(), new TrackMultiGeometrySegment(parent, getWorld()));
				} else {
					WorldData.get(getWorld()).updateSwitchState(parent.getPos(), state, false, currentTime);
				}
			}
		}
	}

	public void setTurnTablePosition(float angle) {

		angle = ((angle % 360) + 360) % 360;
		int slotsPerCircle = Config.ConfigBalance.AnglePlacementSegmentation * 4;
		// 0 -> slotsPerCircle
		int dest = Math.round((angle / (360f / slotsPerCircle)));

		// This is probably stupidly overcomplicated, but it works...
		int delta = MathUtil.deltaMod(tableIndex, dest, slotsPerCircle);
		int deltaOpp = MathUtil.deltaMod(tableIndex + slotsPerCircle/2, dest, slotsPerCircle);
		if (Math.abs(MathUtil.deltaMod(0, delta + slotsPerCircle, slotsPerCircle)) < Math.abs(MathUtil.deltaMod(0, deltaOpp + slotsPerCircle, slotsPerCircle))) {
			dest = (tableIndex + delta) % slotsPerCircle;
		} else {
			dest = (tableIndex + deltaOpp) % slotsPerCircle;
		}

		// Force 180
		if (dest == tableIndex) {
			dest = dest + slotsPerCircle/2;
		}

		// Normalize
		dest = (dest + slotsPerCircle) % slotsPerCircle;

		this.tableIndex = dest;
	}

	public void clickOnTransferTable(TileRail parent, Vec3i pos){
		int halfGauge = (int) Math.floor((parent.info.settings.gauge.value() * 1.1 + 0.5) / 2);
		int width = parent.info.settings.transfertableEntrySpacing * (parent.info.settings.transfertableEntryCount - 1) + halfGauge + 2;
		Vec3i mainOffset = new Vec3i(-width / 2, 1, parent.info.settings.length/2)
				             .rotate(Rotation.from(parent.info.placementInfo.facing()));

		Vec3i offset = pos.subtract(parent.getPos().subtract(mainOffset)).rotate(Rotation.from(parent.info.placementInfo.facing().getOpposite()));

		this.tableIndex = MathUtil.clamp(Math.round(Math.abs((float) offset.x) / this.info.settings.transfertableEntrySpacing), 0, info.settings.transfertableEntryCount - 1);
	}

	public void cycleTablePosition(boolean backwards) {
		int count = info.settings.type == TrackItems.TURNTABLE
				? Config.ConfigBalance.AnglePlacementSegmentation * 4
				: info.settings.transfertableEntryCount;
		tableIndex = Math.floorMod(tableIndex + (backwards ? -1 : 1), Math.max(1, count));
		markDirty();
	}

	public void setBuildTimeMs(long buildTimeMs) {
		this.buildTimeMs = buildTimeMs;
	}

	public long getBuildTimeMs() {
		return buildTimeMs;
	}

	public Set<Attachment> getCircuitAttachments() {
		return circuitAttachments;
	}

	public void setCircuitAttachments(Set<Attachment> attachments) {
		if (getWorld() == null || !getWorld().isServer) {
			throw new IllegalStateException("Track circuit attachments can only be changed on the server");
		}
		if (circuitAttachments.equals(attachments)) return;
		circuitAttachments = Set.copyOf(attachments);
		markDirty();
	}

	private void syncCircuitAttachments() {
		if (nextCircuitSyncTick == Long.MAX_VALUE || !getWorld().isServer) return;
		long tick = getWorld().getTicks();
		if (tick < nextCircuitSyncTick) return;

		WorldData data = WorldData.get(getWorld());
		if (info != null && data != null && data.syncCircuitAttachments(this)) {
			nextCircuitSyncTick = Long.MAX_VALUE;
		} else {
			nextCircuitSyncTick = tick + CIRCUIT_SYNC_RETRY_TICKS;
		}
	}

	@Override
	public void update() {
		super.update();

		if(getWorld().isServer && info != null && info.settings.type.isTable()){
			boolean shouldUpdate = false;
			if (info.settings.type == TrackItems.TURNTABLE) {
				int slotsPerCircle = Config.ConfigBalance.AnglePlacementSegmentation * 4;
				float desiredPosition = (360f / slotsPerCircle) * tableIndex;
				double speed = Config.ConfigBalance.TurnTableSpeed;
				if (desiredPosition != info.tablePos) {
					if (Math.abs(desiredPosition - info.tablePos) < speed) {
						info = info.with(b -> b.tablePos = desiredPosition);
					} else {
						// Again, this math is horrific and is probably wayyyyy overcomplicated
						double dp = MathUtil.deltaAngle(info.tablePos + speed, desiredPosition);
						double dn = MathUtil.deltaAngle(info.tablePos - speed, desiredPosition);
						dp = MathUtil.deltaAngle(0, dp + 360);
						dn = MathUtil.deltaAngle(0, dn + 360);
						double delta = Math.abs(dp) < Math.abs(dn) ? speed : -speed;
						info = info.with(b -> b.tablePos = (((b.tablePos + delta) % 360) + 360) % 360);
					}
					shouldUpdate = true;
				}
			} else {
				//Must be transfer table
				float desiredPosition = tableIndex * info.settings.transfertableEntrySpacing;
				double speed = Config.ConfigBalance.TransferTableSpeed;
				if (desiredPosition != info.tablePos) {
					if (Math.abs(desiredPosition - info.tablePos) < speed * 2) {
						info = info.with(b -> b.tablePos = desiredPosition);
					} else {
						double delta = desiredPosition - info.tablePos < 0 ? -speed : speed;
						info = info.with(b -> b.tablePos += delta);
					}
					shouldUpdate = true;
				}
			}

			if(shouldUpdate){
				this.markDirty();
				int maxRange = Math.max(info.settings.length, info.settings.transfertableEntrySpacing * info.settings.transfertableEntryCount);
				List<EntityCoupleableRollingStock> ents = getWorld().getEntities((EntityCoupleableRollingStock stock) -> stock.getPosition().distanceTo(new Vec3d(getPos())) < maxRange, EntityCoupleableRollingStock.class);
				for(EntityCoupleableRollingStock stock : ents) {
					stock.states.forEach(state -> state.dirty = true);
					stock.onMovingTableUntilTick = getWorld().getTicks() + 5;
					Simulation.forceQuickUpdates = true;
				}

				long currentTime = System.currentTimeMillis();
				setBuildTimeMs(currentTime);
				WorldData.get(getWorld()).updateTablePos(getPos(), info.tablePos, true, currentTime);
			}
		}

		// convert old info
		TileRail parent = getParentTileWithoutDamage();
		if(getWorld().isServer && info != null && info.settings.type == TrackItems.SWITCH) {
			if(info.switchBranchIndex == 0) info = info.with(mutable -> mutable.switchBranchIndex = 1);
		}
		if(getWorld().isServer && info != null && parent != null
				&& (info.settings.type == TrackItems.TURN || info.settings.type == TrackItems.CUSTOM) // legacy switch branch only
				&& parent.info.settings.type == TrackItems.SWITCH
		) {
			if(info.switchBranchIndex > 1) {
				WorldData data = WorldData.get(getWorld());
				if (data != null && data.getTrackBlockEnsured(getPos()) != null) {
					data.removeTrackBlock(getPos());
					data.setTrackBlock(parent.getPos(), new TrackMultiGeometrySegment(parent, getWorld()));
				}
			}

			if(parent.subInfos == null) {
				parent.subInfos = new ArrayList<>();
				parent.subInfoPos = new ArrayList<>();
			}
			if(parent.subInfos.isEmpty()) {
				Vec3d parentFirstPos = new Vec3d(parent.getPos()).add(parent.info.placementInfo.placementPosition);
				Vec3d firstPos = new Vec3d(getPos()).add(info.placementInfo.placementPosition);
				if(parentFirstPos.distanceTo(firstPos) < 0.25 * info.settings.gauge.scale()) {
					parent.subInfos.add(info);
					parent.subInfoPos.add(getPos());
					if(info.switchBranchIndex == 0) info = info.with(mutable -> mutable.switchBranchIndex = 2);
					WorldData.get(getWorld()).setTrackBlock(parent.getPos(), new TrackMultiGeometrySegment(parent, getWorld()));
				}
			}
		}

		if(getWorld().isServer && info != null && parent != null && info.settings.type.canRoll() && parent.info.settings.type == TrackItems.MULTISWITCH) {
			if(info.switchBranchIndex > 1) {
				WorldData data = WorldData.get(getWorld());
				if (data != null && data.getTrackBlockEnsured(getPos()) != null) {
					data.removeTrackBlock(getPos());
					data.setTrackBlock(parent.getPos(), new TrackMultiGeometrySegment(parent, getWorld()));
				}
			}
		}

		syncCircuitAttachments();
	}

	private static class DropsMapper implements TagMapper<List<ItemStack>> {
		@Override
		public TagAccessor<List<ItemStack>> apply(Class<List<ItemStack>> type, String fieldName, TagField tag) {
			return new TagAccessor<>(
					(nbt, drops) -> {
						// TODO replace with standard List serializer
						if (drops != null && !drops.isEmpty()) {
							TagCompound dropNBT = new TagCompound();
							dropNBT.setInteger("count", drops.size());
							for (int i = 0; i < drops.size(); i++) {
								dropNBT.set("drop_" + i, drops.get(i).toTag());
							}
							nbt.set("drops", dropNBT);
						}
					},
					nbt -> {
						List<ItemStack> drops = new ArrayList<>();
						if (nbt.hasKey("drops")) {
							TagCompound dropNBT = nbt.get("drops");
							int count = dropNBT.getInteger("count");
							for (int i = 0; i < count; i++) {
								drops.add(new ItemStack(dropNBT.get("drop_" + i)));
							}
						}
						return drops;
					}
			);
		}
	}

	public void setDrops(List<ItemStack> drops) {
		this.drops = drops;
	}
	public List<ItemStack> getDrops () {
		return this.drops;
	}
	public void spawnDrops() {
		spawnDrops(new Vec3d(this.getPos()));
	}

	public void spawnDrops(Vec3d pos) {
		if (getWorld().isServer) {
			if (drops != null && !drops.isEmpty()) {
				for(ItemStack drop : drops) {
					getWorld().dropItem(drop, pos);
				}
				drops = new ArrayList<>();
			}
		}
	}

	private List<TrackBase> tracks;
	public double percentFloating() {
		int floating = 0;
		int total = 0;

		if (info.settings == null) {
			return 0;
		}

		if (tracks == null) {
			if(info.settings.type == TrackItems.SWITCH) {
				tracks = info.withSettings(mutable -> mutable.type = TrackItems.STRAIGHT).getBuilder(getWorld(), new Vec3i(info.placementInfo.placementPosition).add(getPos())).getTracksForFloating();
			} else if(info.settings.type == TrackItems.MULTISWITCH) {
				tracks = info.withSettings(mutable -> mutable.type = info.multiSwitchInfo.realShapeType()).getBuilder(getWorld(), new Vec3i(info.placementInfo.placementPosition).add(getPos())).getTracksForFloating();
			} else {
				tracks = info.getBuilder(getWorld(), new Vec3i(info.placementInfo.placementPosition).add(getPos())).getTracksForFloating();
			}
			// This is just terrible
			Vec3i offset = getPos().subtract(tracks.get(0).getPos());
			if(info.settings.type == TrackItems.SWITCH) {
				tracks = info.withSettings(mutable -> mutable.type = TrackItems.STRAIGHT).getBuilder(getWorld(), new Vec3i(info.placementInfo.placementPosition).add(getPos().add(offset))).getTracksForFloating();
			} else if(info.settings.type == TrackItems.MULTISWITCH) {
				tracks = info.withSettings(mutable -> mutable.type = info.multiSwitchInfo.realShapeType()).getBuilder(getWorld(), new Vec3i(info.placementInfo.placementPosition).add(getPos().add(offset))).getTracksForFloating();
			} else {
				tracks = info.getBuilder(getWorld(), new Vec3i(info.placementInfo.placementPosition).add(getPos())).getTracksForFloating();
			}
		}


		for (TrackBase track : tracks) {
			Vec3i tpos = track.getPos();
			total++;

			if (!getWorld().isBlockLoaded(tpos) || !((getWorld().isBlock(tpos, IRBlocks.BLOCK_RAIL) || getWorld().isBlock(tpos, IRBlocks.BLOCK_RAIL_GAG)))) {
				return 0;
			}
			if (!track.isDownSolid(false)) {
				floating++;
			}
		}
		return floating / (double)total;
	}

	public void markAllDirty() {
		if (info.settings == null) {
			return;
		}
		percentFloating(); // initialize track cache

		for (TrackBase track : tracks) {
			Vec3i tpos = track.getPos();
			TileRailBase be = getWorld().getBlockEntity(tpos, TileRailBase.class);
			if (be != null) {
				be.railBedCache = info.settings.railBed;
				be.cachedGauge = info.settings.gauge.value();
				be.markDirty();
			}
		}
	}

	@Override
	public double[] getTrackGauges() {
		if (info == null) {
			return new double[]{0};
		}
		return new double[]{info.settings.gauge.value()};
	}


	@Override
	public void onBreak() {
		WorldData data = WorldData.get(getWorld());
		if (data != null && getWorld().isServer) data.removeCircuitAttachments(this);
		this.spawnDrops();
		super.onBreak();
		if (data != null) data.removeTrackBlock(getPos());
	}

    @Override
    public boolean clacks() {
		if (info == null) {
			return false;
		}
		return DefinitionManager.getTrack(info.settings.track).clack;
    }

	@Override
	public float getBumpiness() {
		if (info == null) {
			return 1;
		}
		return DefinitionManager.getTrack(info.settings.track).bumpiness;
	}

	@Override
	public boolean isCog() {
		if (info == null) {
			return false;
		}
		return DefinitionManager.getTrack(info.settings.track).cog;
	}

	@Override
	public ItemStack getRenderRailBed() {
		if (info == null) {
			return null;
		}
		return info.settings.railBed;
	}

	@Override
	public void load(TagCompound nbt) {
		super.load(nbt);
		nextCircuitSyncTick = getWorld() == null || getWorld().isServer ? 0 : Long.MAX_VALUE;
		if (getWorld() == null) {
			ImmersiveRailroading.error("Can't get umc world while loading TileRail at %s!", getPos());
			return;
		}
		if (getWorld().isServer) {
			if(info != null && info.switchBranchIndex <= 1 && WorldData.get(getWorld()) != null && WorldData.get(getWorld()).getTrackBlockEnsured(getPos()) == null) {
				if(buildTimeMs == 0) setBuildTimeMs(System.currentTimeMillis());
				TrackMultiGeometrySegment trackBlock = new TrackMultiGeometrySegment(this, getWorld());
				WorldData.get(getWorld()).setTrackBlock(getPos(), trackBlock);
			}
		}
	}

	private static class CircuitAttachmentsMapper implements TagMapper<Set<Attachment>> {
		@Override
		public TagAccessor<Set<Attachment>> apply(Class<Set<Attachment>> type, String fieldName, TagField tag) {
			return new TagAccessor<Set<Attachment>>(
					(nbt, attachments) -> {
						if (attachments.isEmpty()) {
							nbt.remove(fieldName);
							return;
						}
						nbt.setList(fieldName, List.copyOf(attachments), attachment -> new TagCompound()
								.setDouble("gauge", attachment.gauge())
								.setInteger("sampleIndex", attachment.sampleIndex())
								.setString("kind", attachment.kind().id())
								.setInteger("side", attachment.side()));
					},
					nbt -> {
						List<TagCompound> entries = nbt.getList(fieldName, entry -> entry);
						if (entries == null || entries.isEmpty()) return Set.of();

						Set<Attachment> attachments = new HashSet<>();
						for (TagCompound entry : entries) {
							Double gauge = entry.getDouble("gauge");
							Integer sampleIndex = entry.getInteger("sampleIndex");
							Integer side = entry.getInteger("side");
							try {
								if (gauge == null || sampleIndex == null || side == null) {
									throw new IllegalArgumentException("Missing attachment data");
								}
								attachments.add(new Attachment(gauge, sampleIndex, Kind.fromId(entry.getString("kind")), side));
							} catch (IllegalArgumentException ex) {
								ImmersiveRailroading.warn("Invalid circuit attachment in %s: %s", fieldName, ex.getMessage());
							}
						}
						return Set.copyOf(attachments);
					}
			) {
				@Override
				public boolean applyIfMissing() {
					return true;
				}
			};
		}
	}

	public static class Vec3iListMapper implements cam72cam.mod.serialization.TagMapper<List<Vec3i>> {
		public TagAccessor<List<Vec3i>> apply(Class<List<Vec3i>> t, String fieldname, TagField tag) {
			return new TagAccessor<>(
					(nbt, list) -> {
						if(list == null){
							nbt.remove(fieldname);
							return;
						}
						TagCompound vec3iListTag = new TagCompound();
						for (int i = 0; i < list.size(); i++) {
							vec3iListTag.setVec3i(i + "", list.get(i));
						}
						vec3iListTag.setInteger("amount", list.size());
						nbt.set(fieldname,vec3iListTag);
					},
					nbt -> {
						if(!nbt.hasKey(fieldname)){
							return null;
						}
						TagCompound vec3iListTag = nbt.get(fieldname);
						int amount = vec3iListTag.getInteger("amount");
						List<Vec3i> list = new ArrayList<>();
						for (int i = 0; i < amount; i++) {
							list.add(vec3iListTag.getVec3i(i + ""));
						}
						return list;
					}
			);
		}
	}
}
