package cam72cam.immersiverailroading.track;

import cam72cam.immersiverailroading.Config;
import cam72cam.immersiverailroading.library.Gauge;
import cam72cam.immersiverailroading.library.TrackModelPart;
import cam72cam.immersiverailroading.util.BlockUtil;
import cam72cam.immersiverailroading.util.RailInfo;
import cam72cam.immersiverailroading.util.VecUtil;
import cam72cam.mod.math.Vec3d;
import cam72cam.mod.math.Vec3i;
import cam72cam.mod.world.World;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class BuilderTransferTable extends BuilderBase {
    public BuilderTransferTable(RailInfo info, World world, Vec3i pos) {
        super(info.withSettings(b -> b.length = Math.min(info.settings.length, BuilderTransferTable.maxLength(info.settings.gauge))), world, pos);

        int halfGauge = (int) Math.floor((info.settings.gauge.value() * 1.1 + 0.5) / 2);
        int width = info.settings.transfertableEntrySpacing * (info.settings.transfertableEntryCount - 1) + halfGauge + 2;
        int groundY = (int) Math.floor(info.placementInfo.placementPosition.y);
        float yaw = info.placementInfo.yaw;
        Vec3i mainPos = new Vec3i(new Vec3d(-width / 2, groundY, info.settings.length / 2)
                .rotateYaw(yaw).add(0.5, 0, 0.5));
        Set<Vec3i> footprint = footprint(width, halfGauge, info.settings.length, yaw, groundY);

        this.setParentPos(mainPos);
        TrackRail main = new TrackRail(this, mainPos);
        tracks.add(main);
        for (Vec3i block : footprint) {
            if (block.equals(mainPos)) continue;
            TrackGag gag = new TrackGag(this, block);
            if (isRim(footprint, block)) {
                gag.setBedHeight(1);
                gag.setFlexible();
                gag.setScaleModel(false);
            }
            tracks.add(gag);
        }
        for (Vec3i block : footprint) {
            TrackGag gag = new TrackGag(this, block.up());
            gag.solidNotRequired = true;
            gag.setHeight(0.000001f);
            if (isRim(footprint, block)) {
                gag.setHeight(0);
                gag.setFlexible();
            }
            tracks.add(gag);
        }
    }

    private static Set<Vec3i> footprint(int width, int halfGauge, int length, float yaw, int y) {
        // The unrotated block centers range from 1-width to halfGauge+1, and 0 to length-1.
        Vec3d center = new Vec3d((halfGauge + 2 - width) / 2d, 0, (length - 1) / 2d).rotateYaw(yaw);
        double halfWidth = (width + halfGauge + 1) / 2d;
        double halfLength = length / 2d;
        double cos = Math.cos(Math.toRadians(yaw));
        double sin = Math.sin(Math.toRadians(yaw));
        double extentX = Math.abs(cos) * halfWidth + Math.abs(sin) * halfLength + 0.5;
        double extentZ = Math.abs(sin) * halfWidth + Math.abs(cos) * halfLength + 0.5;
        double cellExtent = (Math.abs(cos) + Math.abs(sin)) * 0.5;
        double epsilon = 1e-7;
        Set<Vec3i> blocks = new HashSet<>();
        // Test the rectangle against each block on both world and table axes.
        for (int x = (int) Math.ceil(center.x - extentX + epsilon); x <= Math.floor(center.x + extentX - epsilon); x++) {
            for (int z = (int) Math.ceil(center.z - extentZ + epsilon); z <= Math.floor(center.z + extentZ - epsilon); z++) {
                double dx = x - center.x;
                double dz = z - center.z;
                if (Math.abs(dx * cos - dz * sin) < halfWidth + cellExtent - epsilon
                        && Math.abs(dx * sin + dz * cos) < halfLength + cellExtent - epsilon) {
                    blocks.add(new Vec3i(x, y, z));
                }
            }
        }
        return blocks;
    }

    private static boolean isRim(Set<Vec3i> blocks, Vec3i block) {
        return !blocks.contains(block.add(1, 0, 0)) || !blocks.contains(block.add(-1, 0, 0))
                || !blocks.contains(block.add(0, 0, 1)) || !blocks.contains(block.add(0, 0, -1));
    }

    @Override
    public List<TrackBase> getTracksForRender() {
        return this.tracks;
    }

    @Override
    public List<VecYPR> getRenderData() {
        List<VecYPR> list = new ArrayList<>();
        float yaw = info.placementInfo.yaw;
        // Keep the model's previous front/back orientation at cardinal angles.
        float modelYaw = VecUtil.delta(yaw, info.placementInfo.facing().getAngle()) > 90 ? yaw + 180 : yaw;

        if (info.itemHeld) {
            for (int i = 0; i < info.settings.transfertableEntryCount; i++) {
                Vec3d head = new Vec3d(-i * info.settings.transfertableEntrySpacing, 1, 0).rotateYaw(yaw);
                list.add(new VecYPR(head, modelYaw));

                Vec3d tail = new Vec3d(-i * info.settings.transfertableEntrySpacing, 1, info.settings.length - 1).rotateYaw(yaw);
                list.add(new VecYPR(tail, modelYaw));
            }
        }

        Vec3d center = new Vec3d(-info.tablePos, 1, info.settings.length / 2d - 0.5).rotateYaw(yaw);
        list.add(new VecYPR(center.x, center.y, center.z, modelYaw, 0, 0, info.settings.length,
                            TrackModelPart.RAIL_LEFT, TrackModelPart.RAIL_RIGHT, TrackModelPart.TABLE));
        return list;
    }

    public int costTies() {
        return (int)Math.ceil(this.info.settings.length * Config.ConfigBalance.TieCostMultiplier);
    }

    public int costRails() {
        return (int)Math.ceil(this.info.settings.length + 8*2/3 * Config.ConfigBalance.RailCostMultiplier);
    }

    public int costBed() {
        return (int)Math.ceil(this.tracks.size()/2.0 * 0.1 * Config.ConfigBalance.BedCostMultiplier);
    }

    public int costFill() {
        int fillCount = 0;
        for (TrackBase track : tracks) {
            if (track.solidNotRequired) {
                continue;
            }
            if (BlockUtil.canBeReplaced(world, track.getPos().down(), false)) {
                fillCount += 1;
            }
        }
        return (int)Math.ceil(!this.info.settings.railBedFill.isEmpty() ? fillCount : 0);
    }

    public static int maxLength(Gauge gauge){
        return (int)(60 * gauge.scale());
    }
}
