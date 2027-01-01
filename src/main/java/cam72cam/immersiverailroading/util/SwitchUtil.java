package cam72cam.immersiverailroading.util;

import cam72cam.immersiverailroading.Config;
import cam72cam.immersiverailroading.library.SwitchState;
import cam72cam.immersiverailroading.library.TrackItems;
import cam72cam.immersiverailroading.tile.TileRail;
import cam72cam.immersiverailroading.tile.TileRailBase;
import cam72cam.immersiverailroading.track.IIterableTrack;
import cam72cam.mod.math.Vec3d;
import cam72cam.mod.math.Vec3i;

public class SwitchUtil {
	public static RailInfo getRoute(TileRail root, Vec3d position, Vec3d motion) {
		if (!root.info.settings.type.isSwitch()) return root.info;

		RailInfo main = root.info.getSwitchMain();
		Vec3d local = position.subtract(root.getPos());
		int active = root.info.switchState.routeIndex();
		RailInfo best = main;
		double bestDistance = Double.POSITIVE_INFINITY;
		for (int i = 0; i <= root.subInfos.size(); i++) {
			RailInfo route = i == 0 ? main : root.subInfos.get(i - 1);
			IIterableTrack builder = (IIterableTrack) route.getBuilder(root.getWorld());
			double distance = builder.switchRouteDistanceSquared(route, local, motion, i == active);
			if (distance < bestDistance || (i == active && distance == bestDistance)) {
				best = route;
				bestDistance = distance;
			}
		}
		return best;
	}

	public static SwitchState getRedstoneState(TileRail root) {
		int power = getSwitchPower(root);
		if (root.info.settings.type == TrackItems.SWITCH) {
			return power > 0 ? SwitchState.TURN : SwitchState.STRAIGHT;
		}

		Integer[] mapping = Config.ConfigBalance.multiSwitchRedstoneMapping;
		int route = power < mapping.length && mapping[power] != null ? mapping[power] : 0;
		return SwitchState.values()[SwitchState.STRAIGHT.ordinal() + Math.clamp(route, 0, root.subInfos.size())];
	}

	private static int getSwitchPower(TileRail root) {
		Vec3d redstoneOrigin = root.info.placementInfo.placementPosition.add(root.getPos());
		double horiz = root.info.settings.gauge.scale() * 1.1;
		if (Config.ConfigDebug.oldNarrowWidth && root.info.settings.gauge.value() < 1) {
			horiz = horiz/2;
		}
		int scale = (int)Math.round(horiz);
		int power = 0;
		for (int x = -scale; x <= scale; x++) {
			for (int z = -scale; z <= scale; z++) {
				Vec3i gagPos = new Vec3i(redstoneOrigin.add(x, 0, z));
				if (!root.getWorld().isBlockLoaded(gagPos)) continue;
				TileRailBase gagRail = root.getWorld().getBlockEntity(gagPos, TileRailBase.class);
				if (gagRail == null) continue;
				int level = root.getWorld().getRedstone(gagPos);
				if (level <= power) continue;
				// An unrelated track can cover a powered switch block.
				for (; gagRail != null; gagRail = gagRail.getReplacedTile()) {
					if (gagRail.findSwitchParent() == root) {
						power = level;
						break;
					}
				}
			}
		}
		return power;
	}
}
