package cam72cam.immersiverailroading.track;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import cam72cam.immersiverailroading.Config.ConfigBalance;
import cam72cam.immersiverailroading.library.Gauge;
import cam72cam.immersiverailroading.library.TrackModelPart;
import cam72cam.immersiverailroading.util.BlockUtil;
import cam72cam.immersiverailroading.util.PlacementInfo;
import cam72cam.immersiverailroading.util.RailInfo;
import cam72cam.immersiverailroading.util.VecUtil;
import cam72cam.mod.math.Vec3d;
import cam72cam.mod.math.Vec3i;
import cam72cam.mod.world.World;
import org.apache.commons.lang3.tuple.Pair;

public class BuilderTurnTable extends BuilderBase {
	protected HashSet<Pair<Integer, Integer>> positions;

	public BuilderTurnTable(RailInfo infoIn, World world, Vec3i pos) {
		super(infoIn.withSettings(b -> b.length = Math.min(b.length, maxLength(b.gauge))), world, pos);

		positions = new HashSet<>();
		
		Vec3i bedCenter = new Vec3i(info.getTableCenter()).down();

		double radius = info.settings.length;
		
		for (double irad = 1; irad <= radius + 1; irad++) {
			for (double angle = 0; angle < 360; angle+=0.5) {
				Vec3d gagPos = VecUtil.fromYaw(irad, (float) angle);
				positions.add(Pair.of((int)gagPos.x, (int)gagPos.z));
			}
		}
		
		this.setParentPos(bedCenter);
		TrackRail main = new TrackRail(this, bedCenter);
		tracks.add(main);
		
		for (Pair<Integer, Integer> pair : positions) {
			double toCenter = Math.hypot(pair.getLeft(), pair.getRight());
			
			if (toCenter > radius + 0.5) {
				continue;
			}
			
			Vec3i block = bedCenter.add(pair.getLeft(), 0, pair.getRight());
			boolean rim = toCenter > radius - 0.5;
			if (!block.equals(bedCenter)) {
				TrackGag bed = new TrackGag(this, block);
				if (rim) {
					bed.setHeight(1);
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
			if (toCenter > radius - 1.5) {
				deck.setFlexible();
			}
			tracks.add(deck);
		}
	}

	@Override
	public List<VecYPR> getRenderData() {
		List<VecYPR> data = new ArrayList<>();
		Vec3d center = info.getTableCenter().subtract(info.placementInfo.placementPosition);
		if (info.itemHeld) {
			int slots = PlacementInfo.segmentation() * 4;
			for (int slot = 0; slot < slots; slot++) {
				float yaw = info.placementInfo.yaw - slot * (360f / slots);
				Vec3d marker = center.add(VecUtil.fromYaw(info.settings.length, yaw));
				data.add(new VecYPR(marker, yaw));
			}
		}

		float yaw = info.getTableYaw();
		data.add(new VecYPR(center, yaw, 0, 0, info.settings.length * 2,
							TrackModelPart.RAIL_LEFT, TrackModelPart.RAIL_RIGHT, TrackModelPart.TABLE));

		return data;
	}
	
	public int costTies() {
		return (int)Math.ceil((this.info.settings.length + 8) * ConfigBalance.TieCostMultiplier);
	}
	
	public int costRails() {
		return (int)Math.ceil((this.info.settings.length + 8)*2/3 * ConfigBalance.RailCostMultiplier);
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

	public static int maxLength(Gauge gauge) {
		return (int)(30 * gauge.scale());
	}
}