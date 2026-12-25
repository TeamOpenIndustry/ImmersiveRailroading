package cam72cam.immersiverailroading.track;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import cam72cam.immersiverailroading.library.Gauge;
import cam72cam.immersiverailroading.library.TrackModelPart;
import cam72cam.immersiverailroading.util.*;
import cam72cam.mod.math.Vec3d;
import cam72cam.mod.math.Vec3i;
import cam72cam.mod.world.World;
import org.apache.commons.lang3.tuple.Pair;

import cam72cam.immersiverailroading.Config.ConfigBalance;

public class BuilderTurnTable extends BuilderBase {
	protected HashSet<Pair<Integer, Integer>> positions;

	public BuilderTurnTable(RailInfo infoIn, World world, Vec3i pos) {
		super(infoIn.withSettings(b -> b.length = Math.min(infoIn.settings.length, BuilderTurnTable.maxLength(infoIn.settings.gauge))), world, pos);

		positions = new HashSet<>();
		
		Vec3i bedCenter = new Vec3i(info.getTurnTableCenter().add(0, -1, 0));
		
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
			double toCenter = new Vec3d(pair.getLeft(), 0, pair.getRight()).length();
			
			if (toCenter > info.settings.length + 0.5) {
				continue;
			}
			
			if (!(pair.getLeft() == 0 && pair.getRight() == 0)) {
				TrackGag tgu = new TrackGag(this, bedCenter.add(pair.getLeft(), 0, pair.getRight()));
				if (toCenter > info.settings.length-0.5) {
					tgu.setHeight(1);
					tgu.setFlexible();
					tgu.setScaleModel(false);
				}
				tracks.add(tgu);
			}
		}
	}
	
	@Override
	public List<TrackBase> getTracksForRender() {
		return this.tracks;
	}

	@Override
	public List<VecYPR> getRenderData() {
		List<VecYPR> data = new ArrayList<>();
		Vec3d center = info.getTurnTableCenter().subtract(info.placementInfo.placementPosition);
		if (info.itemHeld) {
			int slots = PlacementInfo.segmentation() * 4;
			for (int slot = 0; slot < slots; slot++) {
				float yaw = info.placementInfo.yaw - slot * (360f / slots);
				Vec3d marker = center.add(VecUtil.fromYaw(info.settings.length, yaw));
				data.add(new VecYPR(marker, yaw));
			}
		}

		float yaw = info.placementInfo.yaw - (float) info.tablePos;
		data.add(new VecYPR(center.x, center.y, center.z, yaw, 0, 0, info.settings.length * 2,
							TrackModelPart.RAIL_LEFT, TrackModelPart.RAIL_RIGHT, TrackModelPart.TABLE));

		return data;
	}
	
	public int costTies() {
		return (int)Math.ceil((this.info.settings.length + 8) * ConfigBalance.TieCostMultiplier);
	}
	
	public int costRails() {
		return (int)Math.ceil((this.info.settings.length + 8)*2/3 * ConfigBalance.RailCostMultiplier);
	}
	
	public static int maxLength(Gauge gauge) {
		return (int)(30 * gauge.scale());
	}
}