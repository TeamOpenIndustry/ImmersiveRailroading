package cam72cam.immersiverailroading.track;

import cam72cam.immersiverailroading.Config;
import cam72cam.immersiverailroading.IRBlocks;
import cam72cam.immersiverailroading.blocks.BlockRailBase;
import cam72cam.immersiverailroading.tile.TileRail;
import cam72cam.immersiverailroading.tile.TileRailBase;
import cam72cam.immersiverailroading.tile.TileRailGag;
import cam72cam.immersiverailroading.util.BlockUtil;
import cam72cam.mod.math.Vec3i;
import cam72cam.mod.math.Plane;
import cam72cam.mod.serialization.TagCompound;
import cam72cam.mod.util.Facing;
import cam72cam.mod.util.SingleCache;
import cam72cam.mod.world.World;

public abstract class TrackBase {
	public BuilderBase builder;

	protected Vec3i rel;
	private float bedHeight;
	private float railHeight;
	private Plane bedFace;
	//Override default value
	private boolean scaleModel = true;

	protected BlockRailBase block;

	private boolean flexible = false;

	private Vec3i parent;

	// Another block of this track occupies the support position (stacked bed or table deck).
	public boolean solidNotRequired;

	public TrackBase(BuilderBase builder, Vec3i rel, BlockRailBase block) {
		this.builder = builder;
		this.rel = rel;
		this.block = block;
	}

	private final SingleCache<Vec3i, Vec3i> downCache = new SingleCache<>(pos -> getBedFillPos(pos, getBedFace()));
	public boolean isDownSolid(boolean countFill) {
		return isDownSolid(builder.world, getPos(), countFill);
	}

	private boolean isDownSolid(World world, Vec3i trackPos, boolean countFill) {
		Vec3i pos = downCache.get(trackPos);
		return
            // Config to bypass solid block requirement
            !Config.ConfigDamage.requireSolidBlocks ||
            solidNotRequired ||
            // Valid block beneath
            world.isTopSolid(pos) ||
            // BlockType below is replaceable and we will replace it with something
            countFill && (BlockUtil.canBeReplaced(world, pos, false) && !builder.info.settings.railBedFill.isEmpty()) ||
            // BlockType below is an IR Rail
            BlockUtil.isIRRail(world, pos);
	}

	public boolean isOverTileRail() {
		return isOverTileRail(builder.world, getPos());
	}

	private boolean isOverTileRail(World world, Vec3i pos) {
		return this instanceof TrackGag && world.getBlockEntity(pos, TileRail.class) != null;
	}

	public boolean canPlaceTrack() {
		return canPlaceTrack(builder.world, getPos());
	}

	public boolean canPlaceTrack(World world, Vec3i pos) {
		return isDownSolid(world, pos, true)
				&& (BlockUtil.canBeReplaced(world, pos, flexible || builder.overrideFlexible) || isOverTileRail(world, pos));
	}

	public void tryPlaceBedFill() {
		Vec3i bedFillPos = getBedFillPos();
		if (!builder.info.settings.railBedFill.isEmpty() && BlockUtil.canBeReplaced(builder.world, bedFillPos, false)) {
			builder.world.setBlock(bedFillPos, builder.info.settings.railBedFill);
		}
	}

	public TileRailBase placeTrack(boolean actuallyPlace) {
		Vec3i pos = getPos();

		if (!actuallyPlace) {
			TileRailGag tr = (TileRailGag) IRBlocks.BLOCK_RAIL_GAG.createBlockEntity(builder.world, pos);
			if (parent != null) {
				tr.setParent(parent);
			} else {
				tr.setParent(builder.getParentPos());
			}
			tr.setRailHeight(getRailHeight());
			tr.setBedHeight(getBedHeight());
			tr.setSnowLayers(tr.getMinSnowLayers());
			tr.setBedFace(getBedFace());
			tr.setScaleModel(isScaleModel());
			return tr;
		}

		TagCompound replaced = null;
		int hasSnow = 0;
		TileRailBase te = null;
		if (!builder.world.isAir(pos)) {
			if (builder.world.isBlock(pos, IRBlocks.BLOCK_RAIL_GAG)) {
				te = builder.world.getBlockEntity(pos, TileRailBase.class);
				if (te != null) {
					replaced = te.getData();
				}
			} else {
				hasSnow = builder.world.getSnowLevel(pos);
				builder.world.breakBlock(pos);
			}
		}
		
        if (te != null) {
            te.setWillBeReplaced(true);
        }
        builder.world.setBlock(pos, block);
        if (te != null) {
            te.setWillBeReplaced(false);
        }

		TileRailBase tr = builder.world.getBlockEntity(pos, TileRailBase.class);
		tr.setReplaced(replaced);
		if (parent != null) {
			tr.setParent(parent);
		} else {
			tr.setParent(builder.getParentPos());
		}
		tr.setRailHeight(getRailHeight());
		tr.setBedHeight(getBedHeight());
		tr.setSnowLayers(tr.getMinSnowLayers());
		tr.setBedFace(getBedFace());
		tr.setScaleModel(isScaleModel());
		for (int i = 0; i < hasSnow; i++) {
			tr.handleSnowTick();
		}
		return tr;
	}

	private static Vec3i getBedFillPos(Vec3i pos, Plane bedFace) {
		if(bedFace != null) {
			Facing facing = Facing.fromNormal(bedFace.normal);
			Vec3i axis = new Vec3i(facing.getXMultiplier(), facing.getYMultiplier(), facing.getZMultiplier());
			return pos.add(axis);
		} else {
			return pos.down();
		}
	}

	Vec3i getRelativeBedFillPos() {
		return getBedFillPos(rel, getBedFace());
	}

	public Vec3i getBedFillPos() {
		return getBedFillPos(getPos(), getBedFace());
	}

	private final SingleCache<Vec3i, Vec3i> posCache = new SingleCache<>(pos -> pos.add(rel));
	public Vec3i getPos() {
		return posCache.get(builder.pos);
	}

	public void setHeight(float height) {
		setBedHeight(height);
		setRailHeight(height);
	}

	public void setBedHeight(float height) {
		this.bedHeight = height;
	}
	public float getBedHeight() {
		return bedHeight;
	}
	public void setRailHeight(float height) {
		this.railHeight = height;
	}
	public float getRailHeight() {
		return railHeight;
	}

	public void setBedFace(Plane bedFace) {
		this.bedFace = bedFace;
	}
	public Plane getBedFace	() {
		return bedFace;
	}

	public void setScaleModel(boolean scaleModel) {
		this.scaleModel = scaleModel;
	}
	public boolean isScaleModel() {
		return scaleModel;
	}

	public void setFlexible() {
		this.flexible  = true;
	}

	public boolean isFlexible() {
		return this.flexible;
	}

	public void overrideParent(Vec3i blockPos) {
		this.parent = blockPos;
	}
}
