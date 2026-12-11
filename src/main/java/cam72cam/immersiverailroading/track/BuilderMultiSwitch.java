package cam72cam.immersiverailroading.track;

import cam72cam.immersiverailroading.ImmersiveRailroading;
import cam72cam.immersiverailroading.Config.ConfigBalance;
import cam72cam.immersiverailroading.library.TrackItems;
import cam72cam.immersiverailroading.util.BlockUtil;
import cam72cam.immersiverailroading.util.MultiSwitchBranch;
import cam72cam.immersiverailroading.util.RailInfo;
import cam72cam.mod.item.ItemStack;
import cam72cam.mod.math.Vec3i;
import cam72cam.mod.world.World;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

public class BuilderMultiSwitch extends BuilderBase implements IIterableTrack, SwitchRenderData.Source {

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
            });
            BuilderCubicCurve branchBuilder = constructBuilder(branchInfo, branchInfo.settings.type, pos);

            branchBuilder.overrideFlexible = true;

            placementBuilders(branchBuilder).getFirst().tracks.getFirst().overrideParent(mainBranchBuilder.getParentPos());

            nonMainBuilders.add(branchBuilder);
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
        if (mainBranchBuilder.getSubBuilders() == null
                && nonMainBuilders.stream().allMatch(builder -> builder.getSubBuilders() == null)) {
            return null;
        }

        List<BuilderBase> builders = new ArrayList<>();
        for (BuilderCubicCurve builder : nonMainBuilders) {
            builders.addAll(placementBuilders(builder));
        }
        builders.addAll(placementBuilders(mainBranchBuilder));
        return builders;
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
        return SwitchRenderData.flatten(this, getSwitchRenderData(false));
    }

    @Override
    public List<SwitchRenderData> getSwitchRenderData(boolean allSections) {
        List<BuilderCubicCurve> routes = new ArrayList<>();
        routes.add(mainBranchBuilder);
        routes.addAll(nonMainBuilders);
        return SwitchRenderData.create(info.switchState, routes, allSections ? Integer.MAX_VALUE : 3);
    }

    @Override
    public List<VecYPR> getPath(double stepSize) {
        return mainBranchBuilder.getPath(stepSize);
    }
}