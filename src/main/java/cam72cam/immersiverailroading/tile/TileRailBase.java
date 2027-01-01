package cam72cam.immersiverailroading.tile;

import cam72cam.immersiverailroading.Config;
import cam72cam.immersiverailroading.Config.ConfigBalance;
import cam72cam.immersiverailroading.Config.ConfigDebug;
import cam72cam.immersiverailroading.IRBlocks;
import cam72cam.immersiverailroading.IRItems;
import cam72cam.immersiverailroading.ImmersiveRailroading;
import cam72cam.immersiverailroading.entity.*;
import cam72cam.immersiverailroading.entity.EntityCoupleableRollingStock.CouplerType;
import cam72cam.immersiverailroading.entity.physics.SimulationState;
import cam72cam.immersiverailroading.items.ItemRailAugment;
import cam72cam.immersiverailroading.items.ItemTrackBlueprint;
import cam72cam.immersiverailroading.items.ItemTrackExchanger;
import cam72cam.immersiverailroading.library.*;
import cam72cam.immersiverailroading.model.part.Door;
import cam72cam.immersiverailroading.physics.MovementTrack;
import cam72cam.immersiverailroading.thirdparty.trackapi.BlockEntityTrackTickable;
import cam72cam.immersiverailroading.thirdparty.trackapi.IRPathingData;
import cam72cam.immersiverailroading.track.IIterableTrack;
import cam72cam.immersiverailroading.util.*;
import cam72cam.mod.block.IRedstoneProvider;
import cam72cam.mod.entity.Player;
import cam72cam.mod.entity.boundingbox.IBoundingBox;
import cam72cam.mod.entity.sync.TagSync;
import cam72cam.mod.fluid.FluidTank;
import cam72cam.mod.fluid.ITank;
import cam72cam.mod.item.*;
import cam72cam.mod.math.Vec3d;
import cam72cam.mod.math.Vec3i;
import cam72cam.mod.math.Plane;
import cam72cam.mod.resource.TransferContext;
import cam72cam.mod.serialization.TagField;
import cam72cam.mod.sound.Audio;
import cam72cam.mod.sound.SoundCategory;
import cam72cam.mod.sound.StandardSound;
import cam72cam.mod.text.PlayerMessage;
import cam72cam.mod.util.Facing;
import cam72cam.mod.serialization.TagCompound;
import cam72cam.immersiverailroading.thirdparty.trackapi.ITrack;
import cam72cam.mod.util.SingleCache;
import org.apache.commons.lang3.ArrayUtils;

import java.util.*;
import java.util.function.Predicate;

public class TileRailBase extends BlockEntityTrackTickable implements IRedstoneProvider {
	@TagField("parent")
	private Vec3i parent;
	@TagField("height")
	private float bedHeight = 0;
	@TagField("railHeight")
	private float railHeight = 0;
	@TagField(value = "bedFace")
	private Plane bedFace;
	@TagField("scaleBedFill")
	private boolean scaleModel = true;
	@TagField("augment")
	private Augment augment;
	@Deprecated
	@TagField("augmentFilterID")
	private String augmentFilterID;
	@TagField("positive_filter")
	private String positive = "";
	@TagField("negative_filter")
	private String negative = "";
	private Predicate<EntityRollingStock> compiledFilter;
	@TagField("actuator_filter")
	private String actuatorFilter = "";
	@TagField("snowLayers")
	private int snowLayers = 0;
	@TagField("flexible")
	protected boolean flexible = false;
	private boolean willBeReplaced = false;
	@TagField("replaced")
	private TagCompound replaced;
	private boolean skipNextRefresh = false;
	// A gag may be rendered before (or without) its parent chunk. Null means legacy data;
	// an empty stack is an explicit choice of no ballast.
	@TagField("renderBed")
	public ItemStack railBedCache;
	private final FluidTank bufferTank = new FluidTank(null, 1000);
	private final IInventory emptyInventory = new ItemStackHandler(0);
	private int redstoneLevel = 0;
	@TagField("redstoneMode")
	private StockDetectorMode detectorMode;
	@TagField("controlMode")
	private LocoControlMode controlMode;
	@TagField("couplerMod")
	private CouplerAugmentMode couplerMode;
	@TagField("redstoneSensitivity")
	private RedstoneMode redstoneMode;
	private int ticksExisted;
	public boolean blockUpdate;
	private Gauge augmentGauge;
	@Deprecated
	@TagField("stockTag")
	private String stockTag;
	private EntityMoveableRollingStock overhead;
	@TagField("pushPull")
	private boolean pushPull = true;
	@TagField("powered")
	@TagSync
	private boolean isPowered = true;

	public void setBedHeight(float height) {
		this.bedHeight = height;
	}
	public float getBedHeight() {
		if (this.replaced != null && this.replaced.hasKey("height")) {
			float replacedHeight = this.replaced.getFloat("height");
			return Math.min(this.bedHeight, replacedHeight);
		}
		return this.bedHeight;
	}

	public void setBedFace(Plane bedFace) { this.bedFace = bedFace; }
	public Plane getBedFace() {
		if (this.replaced != null && this.replaced.hasKey("bedFace")) {// TODO
			TagCompound bedFace = replaced.get("bedFace");
			return new Plane(bedFace.getVec3d("normal"), bedFace.getDouble("d"));
		}
		return this.bedFace;
	}

	public double getRenderGauge() {
		double gauge = 0;
		TileRail parent = this.getParentTile();
		if (parent != null && parent.info != null) {
			gauge = parent.info.settings.gauge.value();
		}
		if (this.getParentReplaced() != null && getWorld() != null) {
			parent = getWorld().getBlockEntity(this.getParentReplaced(), TileRail.class);
            if (parent != null && parent.info != null) {
                gauge = Math.min(gauge, parent.info.settings.gauge.value());
            }
		}
		return gauge;
	}

	public void setRailHeight(float height) {
		this.railHeight = height;
	}
	public float getRailHeight() {
		return this.railHeight;
	}

	public void setScaleModel(boolean scaleModel) {
		this.scaleModel = scaleModel;
	}
	public boolean isScaleModel() {
		return scaleModel;
	}
	
	public void setAugment(Augment augment) {
		if (this.augment == Augment.FLUID_LOADER || this.augment == Augment.FLUID_UNLOADER) {
			//Clear buffer tank
			this.bufferTank.setCapacity(0);
			this.bufferTank.setCapacity(1000);
		}

		this.augment = augment;
		Augment.Properties properties = new Augment.Properties("", "","",
															   CouplerAugmentMode.ENGAGED,
															   LocoControlMode.THROTTLE,
															   RedstoneMode.ENABLED,
															   true,
															   StockDetectorMode.SIMPLE);
		if (getParentTile() != null) {
			augmentGauge = getParentTile().info.settings.gauge;
			if (ConfigDebug.defaultAugmentComputer && augment != null) {
				switch (augment) {
					case DETECTOR:
						properties.stockDetectorMode = StockDetectorMode.COMPUTER;
						break;
					case LOCO_CONTROL:
						properties.locoControlMode = LocoControlMode.COMPUTER;
						break;
				}
			}
		}
		setAugmentProperties(properties);
		this.markDirty();
	}

	public void setAugmentProperties(Augment.Properties properties) {
		this.positive = properties.positiveFilter;
		this.negative = properties.negativeFilter;
		this.actuatorFilter = properties.doorActuatorFilter;
		this.couplerMode = properties.couplerAugmentMode;
		this.controlMode = properties.locoControlMode;
		this.redstoneMode = properties.redstoneMode;
		this.pushPull = properties.pushpull;
		this.detectorMode = properties.stockDetectorMode;

		this.compileFilter();
		this.markDirty();
	}

	public void compileFilter() {
		Predicate<EntityRollingStock> positive;
		Predicate<EntityRollingStock> negative;
		try {
			positive = StockFilterCompiler.compile(this.positive, true);
			negative = StockFilterCompiler.compile(this.negative, false);
		} catch (Exception e) {
			if (getWorld().isServer) {
				getWorld().getEntities(Player.class).stream()
						  .filter(player -> player.getPosition().distanceTo(new Vec3d(this.getPos())) < 20)
						  .forEach(player -> player.asPlayer().sendMessage(
								  PlayerMessage.translate(ChatText.AUGMENT_FILTER_FAIL.getRaw(),
														  this.getPos().x, this.getPos().y, this.getPos().z)));
			}
			compiledFilter = _ -> true;
			return;
		}
		positive = positive.and(negative.negate());
		compiledFilter = positive;
	}

	public Augment getAugment() {
		return this.augment;
	}

	public Augment.Properties getAugmentProperties() {
		return new Augment.Properties(positive, negative, actuatorFilter, couplerMode, controlMode, redstoneMode, pushPull, detectorMode);
	}

	public int getSnowLayers() {
		return this.snowLayers;
	}

	public void setSnowLayers(int snowLayers) {
		int min = getMinSnowLayers();
		this.snowLayers = Math.max(snowLayers, min);
		this.markDirty();
	}

	public int getMinSnowLayers() {
		float bed = getBedHeight();
		if (bed >= 0) {
			return Math.min((int) Math.floor(bed * 8), 7);
		} else {
			return 7;
		}
	}

	public float getFullHeight() {
		float bedHeight = this.bedHeight;
		float snowHeight = this.snowLayers / 8.0f;
		if(bedHeight >= 0) {
			return Math.max(Math.max(0.001f, bedHeight), snowHeight);
		} else { // Inverted tile
			return bedHeight;
		}
	}
	
	public void handleSnowTick() {
		if (this.snowLayers < (ConfigBalance.deepSnow ? 8 : getMinSnowLayers() + 1)) {
			this.snowLayers += 1;
			this.markDirty();
		}
	}

	private final SingleCache<Vec3i, Vec3i> parentCache = new SingleCache<>(parent -> parent.add(getPos()));
	public Vec3i getParent() {
		if (parent == null) {
			if (ticksExisted > 60 && getWorld().isServer) {
				ImmersiveRailroading.warn("Invalid block without parent");
				// Might be null during init
				// TODO Provide a method to check if loading finished
				getWorld().setToAir(getPos());
			}
			return null;
		}
		// Assume if pos changes (piston? WE?) the TE is re-initialized
		return parentCache.get(parent);
	}
	public void setParent(Vec3i pos) {
		this.parent = pos.subtract(this.getPos());
		railBedCache = null;
	}

	public Vec3i getParentWithoutDamage() {
		if (parent == null) {
			return null;
		}
		return parentCache.get(parent);
	}
	
	public boolean isFlexible() {
		return this.flexible || !(this instanceof TileRail);
	}
	
	private void refreshRenderBed(TileRail owner) {
		if (owner == null || owner.info.settings == null) return;
		ItemStack bed = owner.info.getRailBed(getPos().y - owner.getPos().y);
		if (bed != null && !bed.equals(railBedCache)) {
			railBedCache = bed;
			markDirty();
		}
	}

	public ItemStack getRenderRailBed() {
		if (railBedCache == null && getParent() != null && getWorld().isBlockLoaded(getParent())) {
			TileRail pt = this.getParentTile();
			if (pt != null) {
				railBedCache = pt.info.getRailBed(getPos().y - pt.getPos().y);
			}
		}
		return railBedCache;
	}
	
	@Override
	public void writeUpdate(TagCompound nbt) {
		// Keep the update channel for older clients. Never look up another chunk here.
		if (railBedCache != null) {
			nbt.setStack("renderBed", railBedCache);
		}
	}
	@Override
	public void readUpdate(TagCompound nbt) {
		if (nbt.hasKey("renderBed")) {
			this.railBedCache = new ItemStack(nbt.get("renderBed"));
		}
	}
	
	@Override
	public void load(TagCompound nbt) {
		tiles = null;
		if (!nbt.hasKey("renderBed")) railBedCache = null;
		int version = 0;
		if (nbt.hasKey("version")) {
			version = nbt.getInteger("version");
		}
		switch(version) {
		case 0:
			//NOP
		case 1:
			parent = parent.subtract(getPos());
		case 2:
			// Nothing in base
		case 3:
			if (!nbt.hasKey("railHeight")) {
				railHeight = bedHeight;
			}
		case 4:
			if (this instanceof TileRail tr) {
                if (tr.info.settings.type == TrackItems.SLOPE && tr.info.customInfo != null && tr.info.customInfo.placementPosition != null) {
					// Force to 1 block offset
					tr.info = tr.info.with(mod -> {
						Vec3d placement = mod.customInfo.placementPosition;
						Vec3d control = mod.customInfo.control;
						mod.customInfo = new PlacementInfo(
								new Vec3d(placement.x, mod.placementInfo.placementPosition.y+1, placement.z),
								mod.customInfo.direction,
								mod.customInfo.yaw,
								control == null ? null : new Vec3d(control.x, mod.placementInfo.placementPosition.y+1, control.z)
						);
					});
				}
			}
		case 5:
			StringBuilder builder = new StringBuilder();
			if (this.stockTag != null && !this.stockTag.isEmpty()) {
				//Migrate old stockTag to nametag
				String tag = "nametag:" + stockTag;
				builder.append(tag);
			}
			if (this.augmentFilterID != null && !this.augmentFilterID.isEmpty()) {
				//Migrate old augmentFilterID to stock
				String stockName = augmentFilterID.split("/")[2]
						//remove suffix
						.replace(".json", "")
						.replace(".caml", "");
				String tag = "stock:" + stockName;
				if (!builder.isEmpty()) {
					tag = " && " + tag;
				}
				builder.append(tag);
			}
			//Make sure we only add it once
			if (!positive.contains(builder.toString())) {
				if (!this.positive.isEmpty()) {
					builder.insert(0, " && ");
				}
				positive += builder.toString();
			}
		case 6:
			if (this instanceof TileRail tr && tr.info != null && tr.info.settings.type.isTable()) {
				// Older builders used the nearest cardinal direction even when the saved yaw was oblique.
				float yaw = (float) MathUtil.trueModulus(180 - tr.info.placementInfo.facing().getAngle(), 360);
				tr.info = tr.info.with(m -> {
					m.placementInfo = m.placementInfo.withYaw(yaw);
					if (m.settings.type == TrackItems.TURNTABLE) {
						// The old pivot was always the parent block, regardless of the saved placement offset.
						Vec3d origin = new Vec3d(0.5, 0, 0.5).subtract(VecUtil.fromYaw(m.settings.length, yaw));
						m.placementInfo = m.placementInfo.offset(origin.subtract(m.placementInfo.placementPosition));
					}
				});
			}
		}
		if(ConfigDebug.convertNegativeBedHeight && bedHeight < 0) {
			bedHeight = 0.001f;
		}
		this.compileFilter();
	}
	@Override
	public void save(TagCompound nbt) {
		nbt.setInteger("version", 7);
	}

	public TileRail getParentTile() {
		if (this.getParent() == null) {
			return null;
		}
		TileRail te = getWorld().getBlockEntity(this.getParent(), TileRail.class);
		if (te == null || te.info == null) {
			return null;
		}
		return te;
	}
	public void setReplaced(TagCompound replaced) {
		this.replaced = replaced;
		tiles = null;
	}
	public TagCompound getReplaced() {
		return replaced;
	}

	void removeReplacedGags(Vec3i owner) {
		// Splice only this owner's gags out of the saved chain. Keep the other tags intact.
		Vec3i relative = owner.subtract(getPos());
		TagCompound previous = null;
		boolean changed = false;
		for (TagCompound layer = replaced; layer != null; ) {
			TagCompound data = layer.hasKey("instanceData") ? layer.get("instanceData") : layer;
			TagCompound next = data.get("replaced");
			// Older absolute parents may still need rebasing after a structure move.
			Integer version = data.getInteger("version");
			if (version != null && version >= 2 && relative.equals(data.getVec3i("parent"))) {
				if (previous == null) replaced = next;
				else previous.set("replaced", next);
				changed = true;
			} else {
				previous = data;
			}
			layer = next;
		}
		if (changed) {
			tiles = null;
			markDirty();
		}
	}

	public TileRail getParentTileWithoutDamage() {
		Vec3i parent = this.getParentWithoutDamage();
		if (parent == null) {
			return null;
		}
		TileRail te = getWorld().getBlockEntity(parent, TileRail.class);
		if (te == null || te.info == null) {
			return null;
		}
		return te;
	}

	public TileRailBase getReplacedTile() {
		if (replaced == null) return null;

		// A replaced gag always occupies this block. Structure moves only relocate the outer tile.
		Vec3i pos = getPos();
		Integer x = replaced.getInteger("x");
		Integer y = replaced.getInteger("y");
		Integer z = replaced.getInteger("z");
		if (x != null && y != null && z != null && (x != pos.x || y != pos.y || z != pos.z)) {
			TagCompound data = replaced.hasKey("instanceData") ? replaced.get("instanceData") : replaced;
			Integer version = data.getInteger("version");
			// Before version 2 the parent was absolute. Preserve its offset until load() converts it.
			if ((version == null || version < 2) && data.hasKey("parent")) {
				data.setVec3i("parent", data.getVec3i("parent").subtract(x, y, z).add(pos));
			}
			replaced.setInteger("x", pos.x);
			replaced.setInteger("y", pos.y);
			replaced.setInteger("z", pos.z);
		}
		return (TileRailBase) getWorld().reconstituteBlockEntity(replaced);
	}

	/* TODO HACKS
	@Override
	public boolean shouldRefresh(net.minecraft.world.World world, net.minecraft.util.math.BlockPos pos, net.minecraft.block.state.IBlockState oldState, net.minecraft.block.state.IBlockState newState) {
		// This works around a hack where Chunk does a removeTileEntity directly after calling breakBlock
		// We have already removed the original TE and are replacing it with one which goes with a new block 
		if (this.skipNextRefresh ) {
			return false;
		}
		return super.shouldRefresh(world, pos, oldState, newState);
	}
	*/
	
	// Called before flex track replacement
	public void setWillBeReplaced(boolean value) {
		this.willBeReplaced = value;
	}
	// Called duing flex track replacement
	public boolean getWillBeReplaced() {
		return this.willBeReplaced;
	}

	/**
	 * @param relativeSnowLevel Relative to the snow level of getMinSnowLayers
	 * */
	public void cleanSnow(int relativeSnowLevel) {
		int min = getMinSnowLayers();
		if (relativeSnowLevel < 0) {
			relativeSnowLevel = 0;
		}
		int absTarget = Math.min(relativeSnowLevel + min, 8);
		int absCurrent = this.getSnowLayers();

		if (absCurrent > absTarget) {
			this.setSnowLayers(absTarget);
            int snowDown = absCurrent - absTarget;

			for (int i = 1; i <= 3; i++) {
				Facing[] horiz = Facing.values().clone();
				if (Math.random() > 0.5) {
					ArrayUtils.reverse(horiz);
				}
				for (Facing facing : horiz) {
					Vec3i ph = getWorld().getPrecipitationHeight(getPos().offset(facing, i));
					for (int j = 0; j < 3; j++) {
						if (getWorld().isAir(ph) && !ITrack.isRail(getWorld(), ph.down())) {
							getWorld().setSnowLevel(ph, snowDown);
							return;
						}
						int currSnow = getWorld().getSnowLevel(ph);
						if (currSnow > 0 && currSnow < 8) {
							int toAdd = Math.min(8 - currSnow, snowDown);
							getWorld().setSnowLevel(ph, currSnow + toAdd);
							snowDown -= toAdd;
							if (snowDown <= 0) {
								return;
							}
						}
						ph = ph.down();
					}
				}
			}
		}
	}

	// Support single gauge only for now
	protected Double cachedGauge = null;

	@Override
	public double[] getTrackGauges() {//TODO Not really finished yet!
		if (cachedGauge == null && getParent() != null) {
			TileRail parent = this.getParentTile();
			if (parent != null) {
				cachedGauge = parent.info.settings.gauge.value();
			}
		}

		return new double[]{cachedGauge != null ? cachedGauge : 0};
	}

	@Override
	public void getNextPosition(IRPathingData inputData, Vec3d motion, double gauge) {
		double distanceMetersSq = motion.lengthSquared();
		double maxDistance = 0.25;
		if (distanceMetersSq * 0.9 > maxDistance * maxDistance) {
			// 0.9 forces at least one iteration + scaling
			MovementTrack.iterativePathing(getWorld(), inputData, this, getTrackGauges()[0], motion, maxDistance);
			return;
		}
		getNextPositionShort(inputData, motion, gauge);
	}

	private TileRail getPathingTile() {
		TileRail tile = this instanceof TileRail rail ? rail : getParentTile();
		// Only first sections are part of the switch. Later CUSTOM sections have their own path.
		if (tile != null && tile.info.switchBranchIndex > 1) {
			TileRail root = tile.getParentTileWithoutDamage();
			if (root != null && !root.subInfos.isEmpty()) return root;
		}
		return tile;
	}

	private Collection<TileRail> tiles = null;
	public void getNextPositionShort(IRPathingData currentPosition, Vec3d motion, double gauge) {
		if (getReplaced() == null) {
			TileRail tile = getPathingTile();
			if (tile != null) MovementTrack.nextPositionDirect(getWorld(), currentPosition, tile, motion, gauge);
			return;
		}
		// The stack identifies overlapping tracks, never the active branch of a switch.
		if (tiles == null) {
			Map<Vec3i, TileRail> tileMap = new HashMap<>();
			for (TileRailBase current = this; current != null; current = current.getReplacedTile()) {
				TileRail tile = current.getPathingTile();
				TileRail parent = tile;
				while (parent != null && !parent.getPos().equals(parent.getParent())) {
					parent = parent.getParentTile();
				}
				if (parent != null) {
					// A switch's continuation sections must compete with its first sections at the join.
					tileMap.putIfAbsent(parent.info.settings.type.isSwitch() ? tile.getPos() : parent.getPos(), tile);
				}
			}
			tiles = tileMap.values();
		}
		if (tiles.size() == 1) {
			MovementTrack.nextPositionDirect(getWorld(), currentPosition, tiles.iterator().next(), motion, gauge);
			return;
		}

		IRPathingData nextPos = currentPosition;
		Vec3d predictedPos = currentPosition.getUMCPos().add(motion);
		boolean overlapsSwitch = tiles.stream().anyMatch(tile -> tile.info.settings.type.isSwitch());
		double bestDistance = Double.POSITIVE_INFINITY;
		for (TileRail tile : tiles) {
			IRPathingData potential = currentPosition.clone();
			RailInfo route = SwitchUtil.getRoute(tile, currentPosition.getUMCPos(), motion);
			MovementTrack.advanceAlongTrack(getWorld(), potential, tile, motion, route);
			double distance = potential.getUMCPos().distanceToSquared(predictedPos);
			if (overlapsSwitch && route.settings.type.canRoll()) {
				// Direct movement extrapolates beyond endpoints. Don't let an approaching
				// straight continue through the points instead of taking the open branch.
				IIterableTrack track = (IIterableTrack) route.getBuilder(getWorld());
				distance = track.switchRouteDistanceSquared(route, predictedPos.subtract(tile.getPos()), motion, false);
			}
			if (currentPosition.getUMCPos().equals(nextPos.getUMCPos()) || distance < bestDistance) {
				bestDistance = distance;
				nextPos = potential;
			}
		}
		currentPosition.advanceTo(nextPos);
	}

	/*
	 * Capabilities tie ins
	 */

	public <T extends EntityRollingStock> T getStockNearBy(Class<T> type){
		if (overhead == null) {
			return null;
		}
		if(!canInteractWith(overhead)) {
			return null;
		}

		return overhead.as(type);
	}

	public boolean canInteractWith(EntityRollingStock stock) {
        return compiledFilter == null || compiledFilter.test(stock);
    }

	private boolean canOperate() {
        return switch (this.redstoneMode) {
            case ENABLED -> true;
            case REQUIRED -> isPowered;
            case INVERTED -> !isPowered;
            default -> false;
        };
	}

	@Override
	public IInventory getInventory(Facing side) {
		if (this.getAugment() != null) {
			switch (this.getAugment()) {
				case ITEM_LOADER:
				case ITEM_UNLOADER:
					if (canOperate()) {
						Freight freight = getStockNearBy(Freight.class);
						if (freight != null && !freight.isDead()) {
							return freight.cargoItems;
						}
					}
					// placeholder for connections
					return this.emptyInventory;
			}
		}
		return null;
	}

	@Override
	public ITank getTank(Facing side) {
		if (this.getAugment() != null) {
			switch (this.getAugment()) {
				case FLUID_LOADER:
				case FLUID_UNLOADER:
					if (canOperate()) {
						return this.bufferTank;
					}
			}
		}
		return null;
	}

	@Override
	public boolean shouldTickOnClient() {
		return false;
	}

	@Override
	public void update() {
		ticksExisted += 1;

		// Backfill old saves when the owner becomes available.
		// Spread the initial checks across ticks; never load the owner chunk for this.
		if (railBedCache == null && this instanceof TileRailGag
				&& ticksExisted % 20 == Math.floorMod(getPos().hashCode(), 20)) {
			Vec3i owner = getParentWithoutDamage();
			if (owner != null && getWorld().isBlockLoaded(owner)) {
				refreshRenderBed(getParentTileWithoutDamage());
			}
		}

		if (ConfigBalance.snowAccumulateRate > 0 && ((int) (Math.random() * ConfigBalance.snowAccumulateRate * 10) == 0)) {
			if (getWorld().isSnowing(getPos()) && getWorld().canSeeSky(getPos().up())) {
				this.handleSnowTick();
			}
		}
		if (ConfigBalance.snowMeltRate != 0 && this.snowLayers > getMinSnowLayers()) {
			if ((int) (Math.random() * ConfigBalance.snowMeltRate * 10) == 0) {
				if (!getWorld().isSnowing(getPos())) {
					this.setSnowLayers(this.snowLayers -= 1);
				}
			}
		}

		if (ticksExisted > 5 && blockUpdate || (ticksExisted % (20 * 5) == 0 && ticksExisted > (20 * 20))) {
			// Double check every 5 seconds that the master is not gone
			// Won't fire on first due to incr above
			blockUpdate = false;

			if (this.getParent() == null || !getWorld().isBlockLoaded(this.getParent())) {
				return;
			}

			TileRail owner = this.getParentTile();
			if (owner == null) {
				// Fire update event
				if (IRBlocks.BLOCK_RAIL_GAG.tryBreak(getWorld(), getPos(), null)) {
					getWorld().breakBlock(getPos());
				}
				return;
			} else {
				augmentGauge = owner.info.settings.gauge;
				if (this instanceof TileRailGag) refreshRenderBed(owner);
			}
			
			if (Config.ConfigDamage.requireSolidBlocks && this instanceof TileRail && getWorld().isBlock(getPos(), IRBlocks.BLOCK_RAIL)) {
				double floating = ((TileRail)this).percentFloating();
				if (floating > ConfigBalance.trackFloatingPercent) {
					if (this.tryBreak(null)) {
						getWorld().breakBlock(getPos());
					}
					return;
				}
			}
		}
		
		if (this.augment == null) {
			return;
		}

		if (overhead != null && ticksExisted % 5 == 0) {
			SimulationState state = overhead.getCurrentState();
			if (state == null || !state.trackToUpdate.contains(getPos())) {
				overhead = null;
			}
		}

		if (this.ticksExisted % 20 == 0) {
			switch (augment) {
				case ITEM_LOADER:
				case ITEM_UNLOADER:
				case FLUID_LOADER:
				case FLUID_UNLOADER:
					// Fire off update event (looking at you ImmersiveEngineering)
					this.markDirty();
			}
		}

		if (!canOperate()) {
			return;
		}

		try {
			switch (this.augment) {
				case ITEM_LOADER:
					if (pushPull) {
						Freight freight = this.getStockNearBy(Freight.class);
						if (freight == null) {
							break;
						}
						for (Facing side : Facing.values()) {
							Vec3i pos = getPos().offset(side);
							if (BlockUtil.isIRRail(getWorld(), pos)) {
								// Can't transfer to another rail augment directly
								continue;
							}
							IInventory inventory = getWorld().getInventory(pos);
							if (inventory != null) {
								inventory.transferAllTo(freight.cargoItems);
							}
						}
					}
					break;
				case ITEM_UNLOADER:
					if (pushPull) {
						Freight freight = this.getStockNearBy(Freight.class);
						if (freight == null) {
							break;
						}
						for (Facing side : Facing.values()) {
							Vec3i pos = getPos().offset(side);
							if (BlockUtil.isIRRail(getWorld(), pos)) {
								// Can't transfer to another rail augment directly
								continue;
							}
							IInventory inventory = getWorld().getInventory(pos);
							if (inventory != null) {
								inventory.transferAllFrom(freight.cargoItems);
							}
						}
					}
					break;
				case FLUID_LOADER:
					if (pushPull) {
						FreightTank stock = this.getStockNearBy(FreightTank.class);
						if (stock == null) {
							break;
						}
						stock.theTank.drain(this.bufferTank, 300, TransferContext.EXECUTE);

						for (Facing side : Facing.values()) {
							Vec3i pos = getPos().offset(side);
							if (BlockUtil.isIRRail(getWorld(), pos)) {
								// Can't transfer to another rail augment directly
								continue;
							}
							List<ITank> tanks = getWorld().getTank(pos);
							if (tanks != null) {
								tanks.forEach(tank -> this.bufferTank.drain(tank, 100, TransferContext.EXECUTE));
							}
						}
					}
					break;
				case FLUID_UNLOADER:
					if (pushPull) {
						FreightTank stock = this.getStockNearBy(FreightTank.class);
						if (stock == null) {
							break;
						}
						stock.theTank.fill(this.bufferTank, 300, TransferContext.EXECUTE);

						for (Facing side : Facing.values()) {
							Vec3i pos = getPos().offset(side);
							if (BlockUtil.isIRRail(getWorld(), pos)) {
								// Can't transfer to another rail augment directly
								continue;
							}
							List<ITank> tanks = getWorld().getTank(pos);
							if (tanks != null) {
								tanks.forEach(tank -> this.bufferTank.fill(tank, 100, TransferContext.EXECUTE));
							}
						}
					}
					break;
				case WATER_TROUGH:
					/*
					if (this.augmentTank == null) {
						this.createAugmentTank();
					}
					Tender tender = this.getStockNearBy(Tender.class, fluid_cap);
					if (tender != null) {
						transferAllFluid(this.augmentTank, tender.getCapability(fluid_cap, null), waterPressureFromSpeed(tender.getCurrentSpeed().metric()));
					} else if (this.ticksExisted % 20 == 0) {
						balanceTanks();
					freight.cargoItems}
                	*/
					break;
				case LOCO_CONTROL: {
					Locomotive loco = this.getStockNearBy(Locomotive.class);
					if (loco != null) {
						int power = getWorld().getRedstone(getPos());

						switch (controlMode) {
							case THROTTLE:
								loco.setThrottle(power / 15f);
								break;
							case REVERSER:
								loco.setReverser((power / 14f - 0.5f) * 2);
								break;
							case BRAKE:
								loco.setTrainBrake(power / 15f);
								break;
							case HORN:
								loco.setHorn(40, power / 15f);
								break;
							case BELL:
								loco.setBell(10 * power);
								break;
							case COMPUTER:
								//NOP
								break;
						}
					}
				}
				break;
				case DETECTOR: {
					EntityMoveableRollingStock stock = this.getStockNearBy(EntityMoveableRollingStock.class);
					int currentRedstone = redstoneLevel;
					int newRedstone = 0;

					switch (this.detectorMode) {
						case SIMPLE:
							newRedstone = stock != null ? 15 : 0;
							break;
						case SPEED:
							newRedstone =
									stock != null ? (int) Math.floor(Math.abs(stock.getCurrentSpeed().metric()) / 10)
									              : 0;
							break;
						case PASSENGERS:
							newRedstone = stock != null ? Math.min(15, stock.getPassengerCount()) : 0;
							break;
						case CARGO:
							if (stock instanceof Freight) {
								newRedstone = ((Freight) stock).getPercentCargoFull() * 15 / 100;
							}
							break;
						case LIQUID:
							if (stock instanceof FreightTank) {
								newRedstone = ((FreightTank) stock).getPercentLiquidFull() * 15 / 100;
							}
							break;
					}


					if (newRedstone != currentRedstone) {
						this.redstoneLevel = newRedstone;
						this.markDirty(); //TODO overkill
					}
				}
				break;
				case COUPLER: {
					EntityCoupleableRollingStock stock = this.getStockNearBy(EntityCoupleableRollingStock.class);
					if (stock != null) {
						switch (couplerMode) {
							case ENGAGED:
								for (CouplerType coupler : CouplerType.values()) {
									stock.setCouplerEngaged(coupler, true);
								}
								break;
							case DISENGAGED:
								for (CouplerType coupler : CouplerType.values()) {
									stock.setCouplerEngaged(coupler, false);
								}
								break;
						}
						break;
					}
				}
				break;
				case ACTUATOR: {
					EntityRollingStock stock = this.getStockNearBy(EntityRollingStock.class);
					if (stock != null) {
						float value = getWorld().getRedstone(getPos()) / 15f;
						if (actuatorFilter == null || actuatorFilter.isEmpty()) {
							for (Door d : stock.getDefinition().getModel().getDoors()) {
								if (d.type == Door.Types.EXTERNAL) {
									stock.setControlPosition(d, value);
								}
							}
						} else {
							String[] cgs = actuatorFilter.split(",");
							for (String cg : cgs) {
								cg = cg.trim();
								if (cg.isEmpty()) continue;
								for (Door<?> d : stock.getDefinition().getModel().getDoors()) {
									if (d.controlGroup.equals(cg)) {
										stock.setControlPosition(d, value);
									}
								}
							}
						}
					}
				}
				break;
				default:
					break;
			}
		} catch (Exception ex) {
			ImmersiveRailroading.catching(ex);
		}
	}

	@Override
	public int getStrongPower(Facing facing) {
		return ConfigDebug.detectorOutputStrongCharging && getAugment() == Augment.DETECTOR ? this.redstoneLevel : 0;
	}

	@Override
	public int getWeakPower(Facing facing) {
		return getAugment() == Augment.DETECTOR ? this.redstoneLevel : 0;
	}

	public Vec3i getParentReplaced() {
		if (this.replaced == null) {
			return null;
		}
		if (!this.replaced.hasKey("parent")) {
			return null;
		}
		return new Vec3i(this.replaced.getLong("parent")).add(getPos());
	}

	/**
	 * @return the newly applied state
	 */
	public SwitchState cycleSwitchForced() {
		TileRail tileSwitch = this.findSwitchParent();
		SwitchState newForcedState = SwitchState.NONE;

		if (tileSwitch != null) {
			int branches = tileSwitch.info.settings.type == TrackItems.SWITCH ? 1 : tileSwitch.subInfos.size();
			newForcedState = SwitchState.values()[(tileSwitch.info.switchForced.ordinal() + 1) % (branches + 2)];
			setSwitchForced(newForcedState);
		}

		return newForcedState;
	}

	public void setSwitchForced(SwitchState newForcedState) {
		TileRail tileSwitch = this.findSwitchParent();

		if (tileSwitch != null && newForcedState != tileSwitch.info.switchForced) {
			// A key can be used on a gag, but the forced state belongs to the root.
			tileSwitch.info = tileSwitch.info.with(b -> {
				b.switchForced = newForcedState;
				b.switchState = newForcedState == SwitchState.NONE ? SwitchUtil.getRedstoneState(tileSwitch) : newForcedState;
			});
			tileSwitch.markDirty();
		}
	}

	public boolean isSwitchForced() {
		TileRail tileSwitch = this.findSwitchParent();
		if (tileSwitch != null) {
			return tileSwitch.info.switchForced != SwitchState.NONE;
		} else {
			return false;
		}
	}

	/** Finds a parent of <code>this</code> whose type is TrackItems.SWITCH. Returns null if one doesn't exist
	 * @return parent Rail where parent.info.settings.type.equals(TrackItems.SWITCH) is true, if such a parent exists; null otherwise
	 */
	public TileRail findSwitchParent() {
		return findSwitchParent(this);
	}

	/** Finds a parent of <code>cur</code> whose type is TrackItems.SWITCH. Returns null if one doesn't exist
	 * @param cur RailBase whose parents are to be traversed
	 * @return parent Rail where parent.info.settings.type.equals(TrackItems.SWITCH) is true, if such a parent exists; null otherwise
	 */
	public TileRail findSwitchParent(TileRailBase cur) {
		if (cur == null) {
			return null;
		}

		if (cur instanceof TileRail curTR && curTR.info != null) {
            if (curTR.info.settings.type.isSwitch()) {
				return curTR;
			}
		}

		TileRail parent = cur.getParentTileWithoutDamage();
		// Prevent infinite recursion
		if (parent == null || cur.getPos().equals(parent.getPos())) {
			return null;
		}

		return findSwitchParent(parent);
	}

	/* NEW STUFF */

	private final SingleCache<Double, IBoundingBox> boundingBox =
			new SingleCache<>(height -> {
				//TODO: OBB
				if (height >= 0) {
					return IBoundingBox.ORIGIN.expand(new Vec3d(1, height, 1));
				}

				return IBoundingBox.ORIGIN
						.expand(new Vec3d(1, 1 + height, 1))
						.offset(new Vec3d(0, -height, 0));
			});

	@Override
	public IBoundingBox getBoundingBox() {
		if (this instanceof TileRailGag && (getParent() == null || !getWorld().isBlockLoaded(getParent()))) {
			// Accessing TEs (parent) in chunks that are currently loading can cause problems
			return boundingBox.get((double) getFullHeight());
		}
		return boundingBox.get(getFullHeight() * (getTrackGauges()[0] / Gauge.STANDARD));
	}

	@Override
	public void onBreak() {
		if (this instanceof TileRail) {
			((TileRail) this).spawnDrops();
		}
		if (this.augment != null && this.augmentGauge != null) {
			ItemStack stack = new ItemStack(IRItems.ITEM_AUGMENT, 1);
			ItemRailAugment.Data data = new ItemRailAugment.Data(stack);
			data.augment = this.augment;
			data.gauge = this.augmentGauge;
			data.write();
			getWorld().dropItem(stack, getPos());
		}

		breakParentIfExists();
	}

	@Override
	public boolean onClick(Player player, Player.Hand hand, Facing facing, Vec3d hit) {
		if (this.getWorld().isClient && this.augment != null
				&& player.hasPermission(Permissions.AUGMENT_TRACK)
				&& !player.getHeldItem(Player.Hand.PRIMARY).is(IRItems.ITEM_ROLLING_STOCK)) {
			//If player is trying to remove this augment, don't open gui
			if (!player.getHeldItem(Player.Hand.PRIMARY).is(IRItems.ITEM_LARGE_WRENCH)
					&& !player.getHeldItem(Player.Hand.SECONDARY).is(IRItems.ITEM_LARGE_WRENCH)) {
				GuiTypes.RAIL_AUGMENT.open(player, this.getPos());
				return true;
			}
		}

		ItemStack stack = player.getHeldItem(hand);
		if (stack.is(IRItems.ITEM_TRACK_EXCHANGER) && player.hasPermission(Permissions.EXCHANGE_TRACK)) {
			TileRail tileRail = this.getParentTile();
			ItemTrackExchanger.Data stackData = new ItemTrackExchanger.Data(stack);
			String track = stackData.track;
			ItemStack railBed = stackData.railBed;
			Gauge gauge = stackData.gauge;
			if (!track.equals(tileRail.info.settings.track) || !railBed.equals(tileRail.info.settings.railBed) || !gauge.equals(tileRail.info.settings.gauge)) {
				RailInfo info = tileRail.info.withSettings(b -> {
					b.track = track;
					b.railBed = railBed;
					b.gauge = gauge;
				});
				Audio.playSound(getWorld(), getPos(), StandardSound.BLOCK_ANVIL_PLACE, SoundCategory.BLOCKS, 0.3f, 0.2f);
				if (!player.isCreative()) {
					List<ItemStack> drops = tileRail.getDrops();
					List<ItemStack> newDrops = info.build(player, tileRail.getPos(), false);
					if (newDrops != null) { //cancel if player doesn't have all required items
						tileRail.info = info;

						if (drops != null) {
							for (ItemStack drop : drops) {
								getWorld().dropItem(drop, player.getPosition());
							}
						}
						tileRail.setDrops(newDrops);
						tileRail.markAllDirty();
					}
				} else {
					tileRail.info = info;
					tileRail.markAllDirty();
				}

				if(tileRail.info.switchBranchIndex > 1) { // also update parent if is switch
					TileRail switchParent = tileRail.getParentTileWithoutDamage();
					if (switchParent != null) {
						switchParent.updateSwitchBranch(tileRail);
						switchParent.markDirty();
					}
				}
			}
			return true;
		}

		if (stack.is(Fuzzy.SNOW_LAYER)) {
			if (this.getWorld().isServer) {
				this.handleSnowTick();
			}
			return true;
		}
		if (stack.is(Fuzzy.SNOW_BLOCK)) {
			if (this.getWorld().isServer) {
				for (int i = 0; i < 8; i ++) {
					this.handleSnowTick();
				}
			}
			return true;
		}
		if (stack.isValidTool(ToolType.SHOVEL)) {
			if (this.getWorld().isServer) {
				this.cleanSnow(0);
				this.setSnowLayers(0);
				stack.damageItem(1, player);
			}
			return true;
		}
		return false;
	}

	@Override
	public ItemStack onPick() {
		ItemStack stack = new ItemStack(IRItems.ITEM_TRACK_BLUEPRINT, 1);
		ItemTrackBlueprint.Data.writeTo(stack, 0, true, 0);

		TileRail parent = this.getParentTile();
		if (parent == null) {
			return stack;
		}

		if (parent.info.settings.rollAndOffsetInfo != null) { // newer data
			parent.info.settings.with(mutable -> {
				mutable.rollAndOffsetInfo = mutable.pickRollAndOffsetInfo;
				mutable.type = mutable.pickType;
			}).write(stack);
			if (parent.info.multiSwitchInfo != null) {
				parent.info.multiSwitchInfo.withoutBranchCustomInfo().write(stack);
			}
		} else { // older data
			parent.info.settings.with(mutable -> mutable.type = mutable.pickType).write(stack);
		}

		return stack;
	}

	@Override
	public void onNeighborChange(Vec3i neighbor) {
		if (getWorld().isClient) {
			return;
		}

		blockUpdate = true;
		isPowered = getWorld().getRedstone(getPos()) > 0;

		TileRail previous = null;
		for (TileRailBase te = this; te != null; te = te.getReplacedTile()) {
			TileRail root = te.findSwitchParent();
			if (root != null && root != previous && root.info.switchForced == SwitchState.NONE) {
				root.setSwitchState(SwitchUtil.getRedstoneState(root));
			}
			previous = root;
		}
	}

	private void breakParentIfExists() {
		TileRail parent = getParentTile();
		if (parent != null && !parent.getPos().equals(getPos()) && !getWillBeReplaced()) {
			parent.spawnDrops();
			// Breaking a child must also restore any track covered by its parent.
			if (parent.tryBreak(null)) {
				getWorld().setToAir(parent.getPos());
			}
		}
	}

	@Override
	public boolean tryBreak(Player player) {
		if (player != null && !player.hasPermission(Permissions.BREAK_TRACK)) {
			return false;
		}
		try {
			TileRailBase rail = this;
			if (rail.getReplaced() != null) {
				TileRail switchParent = findSwitchParent();
				// new object here is important
				TileRailGag newGag = (TileRailGag) rail.getReplacedTile();
				while (newGag != null) {
					// Only do replacement if parent still exists
					TileRail owner = newGag.getParentTileWithoutDamage();
					if (owner != null && canRestoreGag(owner)
							&& (switchParent == null || owner.findSwitchParent() != switchParent)) {
						if (getWorld().isBlock(getPos(), IRBlocks.BLOCK_RAIL)) {
							getWorld().setBlock(getPos(), IRBlocks.BLOCK_RAIL_GAG);
							getWorld().setBlockEntity(getPos(), newGag);
						} else {
							getWorld().setBlockEntity(getPos(), newGag);
							rail.breakParentIfExists();
						}
						return false;
					}
					newGag = (TileRailGag) newGag.getReplacedTile();
				}
			}
		} catch (StackOverflowError ex) {
			ImmersiveRailroading.error("Invalid recursive rail block at %s", getPos());
			ImmersiveRailroading.catching(ex);
			getWorld().setToAir(getPos());
		}
		return true;
	}

	private static boolean canRestoreGag(TileRail owner) {
		// Old table and crossing builders placed gags regardless of the setting.
		TrackItems type = owner.info.settings.type;
		if (type.isTable() || type == TrackItems.CROSSING) {
			return true;
		}
		return owner.info.settings.railBlockPlacementSetting.placeRailGag();
	}

    public boolean clacks() {
		return getParent() != null && getParentTile().clacks();
    }

	public float getBumpiness() {
		return getParent() != null ? getParentTile().getBumpiness() : 1;
	}

	public boolean isCog() {
		return getParentTile() != null ? getParentTile().isCog() : false;
	}

	public int getTicksExisted() {
		return ticksExisted;
	}

    public void stockOverhead(EntityMoveableRollingStock stock) {
		this.overhead = stock;
    }
}
