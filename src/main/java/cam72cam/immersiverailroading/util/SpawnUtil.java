package cam72cam.immersiverailroading.util;

import java.util.List;

import cam72cam.immersiverailroading.entity.EntityMoveableRollingStock;
import cam72cam.immersiverailroading.entity.EntityRollingStock;
import cam72cam.immersiverailroading.entity.EntityCoupleableRollingStock;
import cam72cam.immersiverailroading.entity.physics.Simulation;
import cam72cam.immersiverailroading.items.ItemRollingStock;
import cam72cam.immersiverailroading.library.ChatText;
import cam72cam.immersiverailroading.library.Gauge;
import cam72cam.immersiverailroading.library.ItemComponentType;
import cam72cam.immersiverailroading.Config.ConfigDebug;
import cam72cam.immersiverailroading.entity.EntityBuildableRollingStock;
import cam72cam.immersiverailroading.entity.EntityCoupleableRollingStock.CouplerType;
import cam72cam.immersiverailroading.registry.EntityRollingStockDefinition;
import cam72cam.immersiverailroading.thirdparty.trackapi.IRPathingData;
import cam72cam.immersiverailroading.track.graph.OffWorldMovementTrack;
import cam72cam.immersiverailroading.track.graph.TrackCircuitMarker.Anchor;
import cam72cam.immersiverailroading.track.graph.TrackMultiGeometrySegment;
import cam72cam.immersiverailroading.track.graph.TrackSingleGeometrySegment;
import cam72cam.immersiverailroading.track.graph.WorldData;
import cam72cam.mod.entity.Player;
import cam72cam.immersiverailroading.thirdparty.trackapi.ITrack;
import cam72cam.mod.util.DegreeFuncs;
import cam72cam.mod.world.World;
import cam72cam.mod.item.ClickResult;
import cam72cam.mod.item.ItemStack;
import cam72cam.mod.math.Vec3d;
import cam72cam.mod.math.Vec3i;

public class SpawnUtil {
	public static ClickResult placeStock(Player player, Player.Hand hand, World worldIn, Vec3i pos, EntityRollingStockDefinition def, List<ItemComponentType> list) {
		return placeStock(player, hand, worldIn, pos, null, def, list);
	}

	public static ClickResult placeStock(Player player, Player.Hand hand, World worldIn, Vec3i pos, Vec3d hit,
	                                    EntityRollingStockDefinition def, List<ItemComponentType> list) {
		ItemRollingStock.Data data = new ItemRollingStock.Data(player.getHeldItem(hand));

		ITrack initte = ConfigDebug.offWorldPathing || pos == null ? null : ITrack.get(worldIn, new Vec3d(pos).add(0, 0.7, 0), true);
		double trackGauge;
		Vec3d placement = pos == null ? null : new Vec3d(pos).add(0.5, 0.1, 0.5);
		TrackSingleGeometrySegment aimedSegment = null;
		Anchor aimed = null;
		if (initte != null) {
			trackGauge = initte.getTrackGauges()[0];
		} else if (ConfigDebug.offWorldPathing) {
			WorldData wd = WorldData.get(worldIn);
			if (wd == null) return ClickResult.REJECTED;

			if (pos == null || hit != null && !BlockUtil.isIRRail(worldIn, pos)) {
				aimed = TrackSnapUtil.getAimedTrackSample(player, worldIn, pos, hit, TrackSnapUtil.TRACK_AIM_RADIUS);
				if (aimed == null) return ClickResult.PASS;
				aimedSegment = wd.getCircuitSegment(aimed.path());
				placement = wd.getCircuitSamplePosition(aimed);
				if (aimedSegment == null || placement == null) return ClickResult.REJECTED;
				trackGauge = aimed.gauge();
			} else {
				TrackMultiGeometrySegment seg = null;
				List<Vec3i> parents = wd.getParentsAt(pos);
				if (parents == null) parents = wd.getParentsAt(pos.up());
				if (parents == null) parents = wd.getParentsAt(pos.down());
				if (parents != null) {
					for (Vec3i parentAbs : parents) {
						seg = wd.getTrackBlockEnsured(parentAbs);
						if (seg != null) break;
					}
				}
				if (seg == null || seg.getPaths().isEmpty() || seg.getPaths().get(0).isEmpty()) {
					return ClickResult.REJECTED;
				}
				trackGauge = seg.getPaths().get(0).keySet().iterator().next().value();
			}
		} else {
			return ClickResult.REJECTED;
		}
		Gauge gauge = Gauge.from(trackGauge);
		double spawnGauge = gauge.value();


		if (!player.isCreative() && gauge != data.gauge) {
			player.sendMessage(ChatText.STOCK_WRONG_GAUGE.getMessage());
			return ClickResult.REJECTED;
		}

		double offset = def.getCouplerPosition(CouplerType.BACK, gauge) - ConfigDebug.couplerRange;
		float yaw = player.getYawHead();

		if (worldIn.isServer) {
			IRPathingData center = new IRPathingData(worldIn, placement, 0);
			if (aimedSegment != null && !OffWorldMovementTrack.initAtSample(center, worldIn, aimedSegment, aimed.sampleIndex())) {
				return ClickResult.REJECTED;
			}
			EntityRollingStock stock = def.spawn(worldIn, placement, yaw, gauge, data.texture);

			if (ConfigDebug.offWorldPathing) {
				OffWorldMovementTrack.getNextPosition(center, VecUtil.fromWrongYaw(-0.1, yaw), spawnGauge, worldIn);
				OffWorldMovementTrack.getNextPosition(center, VecUtil.fromWrongYaw(0.1, yaw), spawnGauge, worldIn);
				OffWorldMovementTrack.getNextPosition(center, VecUtil.fromWrongYaw(offset, yaw), spawnGauge, worldIn);
			} else {
				initte.getNextPosition(center, VecUtil.fromWrongYaw(-0.1, yaw), spawnGauge);
				initte.getNextPosition(center, VecUtil.fromWrongYaw(0.1, yaw), spawnGauge);
				initte.getNextPosition(center, VecUtil.fromWrongYaw(offset, yaw), spawnGauge);
			}
			stock.setPosition(center.getUMCPos());

			if (stock instanceof EntityMoveableRollingStock) {
				EntityMoveableRollingStock moveable = (EntityMoveableRollingStock)stock;

				ITrack centerte = ConfigDebug.offWorldPathing ? null : ITrack.get(worldIn, center.getUMCPos(), true);
				if (ConfigDebug.offWorldPathing || centerte != null) {
					float frontDistance = moveable.getDefinition().getBogeyFront(gauge);
					float rearDistance = moveable.getDefinition().getBogeyRear(gauge);
					IRPathingData frontTemp = center.clone();
					IRPathingData rearTemp = center.clone();
					if (ConfigDebug.offWorldPathing) {
						OffWorldMovementTrack.getNextPosition(frontTemp, VecUtil.fromWrongYaw(frontDistance, yaw), spawnGauge, worldIn);
						OffWorldMovementTrack.getNextPosition(rearTemp, VecUtil.fromWrongYaw(rearDistance, yaw), spawnGauge, worldIn);
					} else {
						centerte.getNextPosition(frontTemp, VecUtil.fromWrongYaw(frontDistance, yaw), spawnGauge);
						centerte.getNextPosition(rearTemp, VecUtil.fromWrongYaw(rearDistance, yaw), spawnGauge);
					}
					Vec3d front = frontTemp.getUMCPos();
					Vec3d rear = rearTemp.getUMCPos();

					moveable.setRotationYaw(VecUtil.toWrongYaw(front.subtract(rear)));
					float pitch = (-VecUtil.toPitch(front.subtract(rear)) - 90);
					if (DegreeFuncs.delta(pitch, 0) > 90) {
						pitch = 180 - pitch;
					}
					moveable.setRotationPitch((front != null && rear != null) ? pitch(front, rear, moveable.getRotationPitch()) : pitch);

					moveable.setPosition(rear.add(front.subtract(rear).scale(frontDistance / (frontDistance - rearDistance))));

					if (ConfigDebug.offWorldPathing) {
						if (aimedSegment != null && moveable instanceof EntityCoupleableRollingStock coupled) {
							coupled.lastFrontEdge = frontTemp.getTopoEdge();
							coupled.lastFrontT = frontTemp.getTopoT();
							coupled.lastRearEdge = rearTemp.getTopoEdge();
							coupled.lastRearT = rearTemp.getTopoT();
						}
						IRPathingData frontNext = aimedSegment == null ? new IRPathingData(worldIn, front, 0) : frontTemp.clone();
						OffWorldMovementTrack.getNextPosition(frontNext, VecUtil.fromWrongYaw(0.1 * gauge.scale(), moveable.getRotationYaw()), spawnGauge, worldIn);
						moveable.setFrontYaw(VecUtil.toWrongYaw(frontNext.getUMCPos().subtract(front)));
						moveable.setFrontRoll((float) -frontNext.getRoll());

						IRPathingData rearNext = aimedSegment == null ? new IRPathingData(worldIn, rear, 0) : rearTemp.clone();
						OffWorldMovementTrack.getNextPosition(rearNext, VecUtil.fromWrongYaw(0.1 * gauge.scale(), moveable.getRotationYaw()), spawnGauge, worldIn);
						moveable.setRearYaw(VecUtil.toWrongYaw(rearNext.getUMCPos().subtract(rear)));
						moveable.setRearRoll((float) -rearNext.getRoll());
					} else {
						ITrack frontte = ITrack.get(worldIn, front, true);
						if (frontte != null) {
							IRPathingData frontNext = new IRPathingData(front, 0);
							frontte.getNextPosition(frontNext, VecUtil.fromWrongYaw(0.1 * gauge.scale(), moveable.getRotationYaw()), spawnGauge);//only pos is needed to provide
							moveable.setFrontYaw(VecUtil.toWrongYaw(frontNext.getUMCPos().subtract(front)));
							moveable.setFrontRoll((float) -frontNext.getRoll());
						}

						ITrack rearte = ITrack.get(worldIn, rear, true);
						if (rearte != null) {
							IRPathingData rearNext = new IRPathingData(rear, 0);
							rearte.getNextPosition(rearNext, VecUtil.fromWrongYaw(0.1 * gauge.scale(), moveable.getRotationYaw()), spawnGauge);
							moveable.setRearYaw(VecUtil.toWrongYaw(rearNext.getUMCPos().subtract(rear)));
							moveable.setRearRoll((float) -rearNext.getRoll());
						}
					}

					moveable.setRotationRoll((float) Simulation.calculateRoll(moveable.getFrontRoll(), moveable.getRearRoll()));
				}

				moveable.newlyPlaced = true;
			}

			if (stock instanceof EntityBuildableRollingStock) {
				((EntityBuildableRollingStock)stock).setComponents(list);
			}


			worldIn.spawnEntity(stock);
			if (!player.isCreative()) {
				ItemStack stack = player.getHeldItem(hand);
				stack.shrink(1);
				player.setHeldItem(hand, stack);
			}
		}
		return ClickResult.ACCEPTED;
	}

	private static float pitch(Vec3d front, Vec3d rear, float fallback) {
		Vec3d chord = front.subtract(rear);
		double horizontal = Math.hypot(chord.x, chord.z);
		if (!Double.isFinite(horizontal) || !Double.isFinite(chord.y) || horizontal < 1e-6) {
			return fallback;
		}
		return (float) Math.toDegrees(Math.atan2(chord.y, horizontal));
	}
}
