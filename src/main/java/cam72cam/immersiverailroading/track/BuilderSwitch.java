package cam72cam.immersiverailroading.track;

import cam72cam.immersiverailroading.library.TrackItems;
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

public class BuilderSwitch extends BuilderBase implements IIterableTrack, SwitchRenderData.Source {

	private BuilderCubicCurve turnBuilder;
	private BuilderStraight straightBuilder;
	private BuilderStraight realStraightBuilder;
	private final BuilderStraight straightBuilderReal;

	public BuilderSwitch(RailInfo info, World world, Vec3i pos) {
		super(info, world, pos);
		
		RailInfo turnInfo = info
				.withSettings(b -> {
					b.type = info.customInfo.placementPosition.equals(info.placementInfo.placementPosition) ? TrackItems.TURN : TrackItems.CUSTOM;
					if (b.switchTurnPlacementSetting != null) {
						b.railBlockPlacementSetting = b.switchTurnPlacementSetting;
					}
				})
				.with(mutable -> mutable.switchBranchIndex = 2);
		RailInfo straightInfo = info.with(mutable -> mutable.switchBranchIndex = 1);

		{
			turnBuilder = (BuilderCubicCurve) turnInfo.getBuilder(world, pos);
			straightBuilder = new BuilderStraight(straightInfo, world, pos, true);
			realStraightBuilder = new BuilderStraight(straightInfo, world, pos, true);

			straightInfo = straightInfo.withSettings(b -> {
				double maxOverlap = 0;

				straightBuilder.positions.retainAll(turnBuilder.positions);

				for (Vec3i straight : straightBuilder.positions) {
					maxOverlap = Math.max(maxOverlap, new Vec3d(straight.x, 0, straight.z).length());
				}

				maxOverlap *= 1.2;
				b.length = (int) Math.ceil(maxOverlap) + 3;
			});
		}
		

		straightBuilder = new BuilderStraight(straightInfo, world, pos, true);
		straightBuilderReal = new BuilderStraight(straightInfo.withSettings(b -> b.type = TrackItems.STRAIGHT), world, pos, true);
		
		turnBuilder.overrideFlexible = true;
		
		for(TrackBase turn : turnBuilder.tracks) {
			if (turn instanceof TrackRail) {
				turn.overrideParent(straightBuilder.getParentPos());
			}
		}
		for (TrackBase straight : straightBuilder.tracks) {
			if (straight instanceof TrackGag) {
				straight.setFlexible();
			}
		}
	}

	@Override
	public List<BuilderBase> getSubBuilders() {
		List<BuilderBase> subTurns = turnBuilder.getSubBuilders();
		List<BuilderBase> subStraights = straightBuilderReal.getSubBuilders();

		if (subTurns == null && subStraights == null) {
			return null;
		}

		List<BuilderBase> res = new ArrayList<>();
		if (subTurns == null) {
			res.add(turnBuilder);
		} else {
			res.addAll(subTurns);
		}
		if (subStraights == null) {
			res.add(straightBuilderReal);
		} else {
			res.addAll(subStraights);
		}
		return res;
	}

	@Override
	public int costTies() {
		return straightBuilder.costTies() + turnBuilder.costTies();
	}
	
	@Override
	public int costRails() {
		return straightBuilder.costRails() + turnBuilder.costRails();
	}

	@Override
	public int costBed() {
		return straightBuilder.costBed() + turnBuilder.costBed();
	}
	
	@Override
	public int costFill() {
		return straightBuilder.costFill() + turnBuilder.costFill();
	}
	
	@Override
	public void setDrops(List<ItemStack> drops) {
		straightBuilder.setDrops(drops);
	}
	

	@Override
	public boolean canBuild() {
		Set<Vec3i> railPositions = new HashSet<>();
		return Stream.of(straightBuilder, turnBuilder)
				.flatMap(builder -> builder.getSubBuilders() == null ? Stream.of(builder) : builder.getSubBuilders().stream())
				.allMatch(builder -> railPositions.add(builder.getParentPos()) && builder.canBuild());
	}
	
	@Override
	public void build() {
		straightBuilder.buildSwitch(List.of(turnBuilder));
	}
	
	@Override
	public void clearArea() {
		straightBuilder.clearArea();
		turnBuilder.clearArea();
	}
	
	@Override
	public List<TrackBase> getTracksForRender() {
		List<TrackBase> data = new ArrayList<>(straightBuilder.getTracksForRender());
		data.addAll(turnBuilder.getTracksForRender());
		return data;
	}

	@Override
	public List<VecYPR> getRenderData() {
		return SwitchRenderData.flatten(this, getSwitchRenderData(false));
	}

	@Override
	public List<SwitchRenderData> getSwitchRenderData(boolean allSections) {
		return SwitchRenderData.create(info.switchState, List.of(straightBuilderReal, turnBuilder), allSections ? Integer.MAX_VALUE : 3);
	}

	@Override
	public List<VecYPR> getPath(double stepSize) {
		return realStraightBuilder.getPath(stepSize);
	}
}