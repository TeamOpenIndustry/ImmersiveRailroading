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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class BuilderTransferTable extends BuilderBase {
    public BuilderTransferTable(RailInfo infoIn, World world, Vec3i pos) {
        super(infoIn.withSettings(b -> b.length = Math.min(b.length, maxLength(b.gauge))), world, pos);

        int halfGauge = (int) Math.floor((info.settings.gauge.value() * 1.1 + 0.5) / 2);
        int width = info.settings.transfertableEntrySpacing * (info.settings.transfertableEntryCount - 1) + halfGauge + 2;

        Vec3d origin = info.placementInfo.placementPosition;
        float yaw = info.placementInfo.yaw;
        // Keep the old parent block for cardinal placements, including odd dimensions.
        Vec3d parentOffset = new Vec3d(-width / 2, 0, info.settings.length / 2).rotateYaw(yaw);
        Vec3i mainPos = new Vec3i(origin.add(parentOffset).add(1e-9, 0, 1e-9));
        Set<Vec3i> blocks = footprint(width, halfGauge, info.settings.length, yaw, origin);

        setParentPos(mainPos);
        tracks.add(new TrackRail(this, mainPos));
        for (Vec3i block : blocks) {
            boolean rim = isRim(blocks, block);
            if (!block.equals(mainPos)) {
                TrackGag bed = new TrackGag(this, block);
                if (rim) {
                    bed.setBedHeight(1);
                    bed.setFlexible();
                    bed.setScaleModel(false);
                }
                tracks.add(bed);
            }

            // TODO: Remove this upper TrackGag layer once MovementTrack.findTrack and wrench hits
            // can resolve the table from the bed without a rail block at wheel height.
            TrackGag deck = new TrackGag(this, block.up());
            deck.solidNotRequired = true;
            deck.setHeight(rim ? 0 : 0.000001f);
            if (rim) {
                deck.setFlexible();
            }
            tracks.add(deck);
        }
    }

    private static Set<Vec3i> footprint(int width, int halfGauge, int length, float yaw, Vec3d origin) {
        // The unrotated block centers range from 1-width to halfGauge+1, and 0 to length-1.
        Vec3d center = new Vec3d((halfGauge + 2 - width) / 2d, 0, (length - 1) / 2d).rotateYaw(yaw)
                .add(origin).subtract(0.5, 0, 0.5);
        int y = (int) Math.floor(origin.y);
        double halfWidth = (width + halfGauge + 1) / 2d;
        double halfLength = length / 2d;
        double cos = Math.cos(Math.toRadians(yaw));
        double sin = Math.sin(Math.toRadians(yaw));
        double extentX = Math.abs(cos) * halfWidth + Math.abs(sin) * halfLength + 0.5;
        double extentZ = Math.abs(sin) * halfWidth + Math.abs(cos) * halfLength + 0.5;
        double cellExtent = (Math.abs(cos) + Math.abs(sin)) * 0.5;
        double epsilon = 1e-7;
        Set<Vec3i> blocks = new LinkedHashSet<>();
        // Test both world and table axes. Shared edges alone do not occupy a block.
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
    public List<VecYPR> getRenderData() {
        List<VecYPR> list = new ArrayList<>();
        float yaw = info.getTableYaw();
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

        Vec3d center = info.getTableCenter().subtract(info.placementInfo.placementPosition);
        list.add(new VecYPR(center, modelYaw, 0, 0, info.settings.length,
                            TrackModelPart.RAIL_LEFT, TrackModelPart.RAIL_RIGHT, TrackModelPart.TABLE));
        return list;
    }

    public int costTies() {
        return (int)Math.ceil(this.info.settings.length * Config.ConfigBalance.TieCostMultiplier);
    }

    public int costRails() {
        return (int)Math.ceil(this.info.settings.length + 8*2/3 * Config.ConfigBalance.RailCostMultiplier);
    }

    @Override
    public int costBed() {
        long blocks = tracks.stream().filter(track -> !track.solidNotRequired).count();
        return (int) Math.ceil(blocks * 0.1 * Config.ConfigBalance.BedCostMultiplier);
    }

    @Override
    public int costFill() {
        if (info.settings.railBedFill.isEmpty()) {
            return 0;
        }
        int count = 0;
        for (TrackBase track : tracks) {
            if (!track.solidNotRequired && BlockUtil.canBeReplaced(world, track.getPos().down(), false)) {
                count++;
            }
        }
        return count;
    }

    public static int maxLength(Gauge gauge){
        return (int)(60 * gauge.scale());
    }
}
