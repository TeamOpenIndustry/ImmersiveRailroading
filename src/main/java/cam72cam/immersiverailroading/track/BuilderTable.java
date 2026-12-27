package cam72cam.immersiverailroading.track;

import cam72cam.immersiverailroading.Config.ConfigBalance;
import cam72cam.immersiverailroading.util.BlockUtil;
import cam72cam.immersiverailroading.util.RailInfo;
import cam72cam.mod.math.Vec3i;
import cam72cam.mod.world.World;

abstract class BuilderTable extends BuilderBase {
    protected BuilderTable(RailInfo info, World world, Vec3i pos) {
        super(info, world, pos);
    }

    /**
     * MovementTrack.findTrack looks up ITrack at wheel height, one block above the bed.
     * Remove this method and its two call sites once track lookup and wrench hits can
     * resolve the table from its footprint without an upper TrackGag layer.
     */
    protected final void addLegacyDeckBlock(Vec3i bedPos, boolean rim, boolean flexible) {
        TrackGag deck = new TrackGag(this, bedPos.up());
        deck.solidNotRequired = true;
        deck.setHeight(rim ? 0 : 0.000001f);
        if (flexible) {
            deck.setFlexible();
        }
        tracks.add(deck);
    }

    @Override
    public int costBed() {
        long blocks = tracks.stream().filter(track -> !track.solidNotRequired).count();
        return (int) Math.ceil(blocks * 0.1 * ConfigBalance.BedCostMultiplier);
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
}
