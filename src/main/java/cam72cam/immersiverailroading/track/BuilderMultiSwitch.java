package cam72cam.immersiverailroading.track;

import cam72cam.immersiverailroading.ImmersiveRailroading;
import cam72cam.immersiverailroading.Config.ConfigBalance;
import cam72cam.immersiverailroading.library.TrackItems;
import cam72cam.immersiverailroading.util.BlockUtil;
import cam72cam.immersiverailroading.util.MultiSwitchBranch;
import cam72cam.immersiverailroading.util.RailInfo;
import cam72cam.mod.item.ItemStack;
import cam72cam.mod.math.Vec3d;
import cam72cam.mod.math.Vec3i;
import cam72cam.mod.world.World;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

public class BuilderMultiSwitch extends BuilderBase implements IIterableTrack {

    private List<BuilderCubicCurve> nonMainBuilders = new ArrayList<>();
    private BuilderCubicCurve mainBranchBuilder;

    public BuilderMultiSwitch(RailInfo info, World world, Vec3i pos) {
        super(info, world, pos);

        RailInfo mainInfo = info.with(mutable -> mutable.switchBranchIndex = 1);

        if(info.multiSwitchInfo == null || info.multiSwitchInfo.realShapeType() == null) {
            ImmersiveRailroading.error("Invalid MultiSwitch!");
            mainBranchBuilder = constructBuilder(info, TrackItems.STRAIGHT, pos);
            return;
        }

        mainBranchBuilder = constructBuilder(mainInfo, info.multiSwitchInfo.realShapeType(), pos);
        Set<Vec3i> reserved = new HashSet<>();
        for (BuilderBase segment : placementBuilders(mainBranchBuilder)) {
            reserved.add(segment.getParentPos());
        }

        for(int i = 0; i < info.multiSwitchInfo.multiSwitchBranches().size(); i++) {
            MultiSwitchBranch branch = info.multiSwitchInfo.multiSwitchBranches().get(i);
            RailInfo branchInfo = new RailInfo(
                    branch.settings(),
                    info.placementInfo.withDirection(branch.settings().direction),
                    branch.customInfo(),
                    null
            );
            int finalI = i;
            branchInfo = branchInfo.with(mutable -> mutable.switchBranchIndex = finalI + 2);
            branchInfo = branchInfo.withSettings(mutable -> {
                mutable.railBed = info.settings.railBed;
                mutable.railBedFill = info.settings.railBedFill;
                mutable.railBlockPlacementSetting = info.settings.railBlockPlacementSetting;
            });
            BuilderCubicCurve branchBuilder = constructBuilder(branchInfo, branchInfo.settings.type, pos);

            branchBuilder.overrideFlexible = true;

            List<BuilderBase> branchSegments = placementBuilders(branchBuilder);
            for (int j = 1; j < branchSegments.size(); j++) {
                reserved.add(branchSegments.get(j).getParentPos());
            }

            nonMainBuilders.add(branchBuilder);
        }

        for (BuilderCubicCurve branch : nonMainBuilders) {
            List<BuilderBase> branchSegments = placementBuilders(branch);
            BuilderCubicCurve first = (BuilderCubicCurve) branchSegments.getFirst();
            moveRailToEnd(first, reserved);
            reserved.add(first.getParentPos());
            first.tracks.getFirst().overrideParent(mainBranchBuilder.getParentPos());
            for (int i = 1; i < branchSegments.size(); i++) {
                branchSegments.get(i).tracks.getFirst().overrideParent(first.getParentPos());
            }
        }

        for (TrackBase straight : mainBranchBuilder.tracks) {
            if (straight instanceof TrackGag) {
                straight.setFlexible();
            }
        }
    }

    private static List<BuilderBase> placementBuilders(BuilderCubicCurve builder) {
        List<BuilderBase> subBuilders = builder.getSubBuilders();
        return subBuilders == null ? List.of(builder) : subBuilders;
    }

    private static void moveRailToEnd(BuilderCubicCurve branch, Set<Vec3i> reserved) {
        Vec3d end = branch.getPath(0.25).getLast().add(branch.info.placementInfo.placementPosition);
        int bestIndex = -1;
        double bestDistance = Double.POSITIVE_INFINITY;
        for (int i = 0; i < branch.tracks.size(); i++) {
            TrackBase track = branch.tracks.get(i);
            if (reserved.contains(track.getPos())) {
                continue;
            }
            double distance = new Vec3d(track.rel).add(0.5, 0.5, 0.5).subtract(end).lengthSquared();
            if (distance < bestDistance) {
                bestIndex = i;
                bestDistance = distance;
            }
        }
        if (bestIndex > 0) {
            TrackBase oldRail = branch.tracks.getFirst();
            TrackBase endGag = branch.tracks.get(bestIndex);
            branch.tracks.set(0, copyBed(endGag, new TrackRail(branch, endGag.rel)));
            branch.tracks.set(bestIndex, copyBed(oldRail, new TrackGag(branch, oldRail.rel)));
            branch.setParentPos(endGag.rel);
        }
    }

    private static TrackBase copyBed(TrackBase source, TrackBase target) {
        target.setRailHeight(source.getRailHeight());
        target.setBedHeight(source.getBedHeight());
        target.setBedFace(source.getBedFace());
        return target;
    }

    private BuilderCubicCurve constructBuilder(RailInfo railInfo, TrackItems type, Vec3i pos) {
        switch (type) {
            case STRAIGHT:
                return new BuilderStraight(railInfo, world, pos);
            case SLOPE:
                return new BuilderSlope(railInfo, world, pos);
            case TURN:
                return new BuilderTurn(railInfo, world, pos);
            case TURN_V2:
                return new BuilderTurnV2(railInfo, world, pos);
            case CUBICPARABOLA:
                return new BuilderCubicParabola(railInfo, world, pos);
            case CUSTOM:
                return new BuilderCubicCurve(railInfo, world, pos);
        }
        ImmersiveRailroading.error("invalid way type:"+type);
        return null;
    }

    @Override
    public List<BuilderBase> getSubBuilders() {
        List<BuilderBase> subTurns = new ArrayList<>();
        for (BuilderCubicCurve builder : nonMainBuilders) {
            List<BuilderBase> subs = builder.getSubBuilders();
            if (subs != null) {
                subTurns.addAll(subs);
            }
        }

        List<BuilderBase> subStraights = mainBranchBuilder.getSubBuilders();

        if (subTurns.isEmpty() && subStraights == null) {
            return null;
        }

        List<BuilderBase> res = new ArrayList<>();
        if (subTurns.isEmpty()) {
            res.addAll(nonMainBuilders);
        } else {
            res.addAll(subTurns);
        }
        if (subStraights == null) {
            res.add(mainBranchBuilder);
        } else {
            res.addAll(subStraights);
        }
        return res;
    }

    @Override
    public int costTies() {
        return (int) Math.ceil(countUniqueTrackPositions() / 3 * ConfigBalance.TieCostMultiplier);
    }

    @Override
    public int costRails() {
        return (int) Math.ceil(countUniqueTrackPositions() * 2 / 3 * ConfigBalance.RailCostMultiplier / 2);
    }

    @Override
    public int costBed() {
        return (int) Math.ceil(countUniqueTrackPositions() * 0.1 * ConfigBalance.BedCostMultiplier);
    }

    private int countUniqueTrackPositions() {
        return (int) trackBlocks().map(TrackBase::getPos).distinct().count();
    }

    @Override
    public int costFill() {
        return info.settings.railBedFill.isEmpty() ? 0 : (int) trackBlocks()
                .map(TrackBase::getBedFillPos).distinct()
                .filter(pos -> BlockUtil.canBeReplaced(world, pos, false)).count();
    }

    private Stream<TrackBase> trackBlocks() {
        return placementBuilders().flatMap(builder -> builder.tracks.stream());
    }

    private Stream<BuilderBase> placementBuilders() {
        return Stream.concat(Stream.of(mainBranchBuilder), nonMainBuilders.stream())
                .flatMap(builder -> placementBuilders(builder).stream());
    }

    @Override
    public void setDrops(List<ItemStack> drops) {
        mainBranchBuilder.setDrops(drops);
    }


    @Override
    public boolean canBuild() {
        Set<Vec3i> railPositions = new HashSet<>();
        return placementBuilders().allMatch(builder -> railPositions.add(builder.getParentPos()) && builder.canBuild());
    }

    @Override
    public void build() {
        mainBranchBuilder.buildSwitch(nonMainBuilders);
    }

    @Override
    public void clearArea() {
        mainBranchBuilder.clearArea();
        for(BuilderCubicCurve builder: nonMainBuilders) builder.clearArea();
    }

    @Override
    public List<TrackBase> getTracksForRender() {
        List<TrackBase> data = new ArrayList<>(mainBranchBuilder.getTracksForRender());
        for(BuilderCubicCurve builder : nonMainBuilders) {
            data.addAll(builder.getTracksForRender());
        }
        return data;
    }

    @Override
    public List<VecYPR> getRenderData() {
        List<VecYPR> data = mainBranchBuilder.getRenderData();
        for(BuilderCubicCurve builder : nonMainBuilders) {
            data.addAll(builder.getRenderData());
        }
        return data;
    }

    @Override
    public List<VecYPR> getPath(double stepSize) {
        return mainBranchBuilder.getPath(stepSize);
    }
}