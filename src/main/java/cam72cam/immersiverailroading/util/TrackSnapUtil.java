package cam72cam.immersiverailroading.util;

import cam72cam.immersiverailroading.Config;
import cam72cam.immersiverailroading.items.nbt.RailSettings;
import cam72cam.immersiverailroading.library.Gauge;
import cam72cam.immersiverailroading.library.TrackItems;
import cam72cam.immersiverailroading.library.TrackSmoothing;
import cam72cam.immersiverailroading.tile.TileRail;
import cam72cam.immersiverailroading.tile.TileRailBase;
import cam72cam.immersiverailroading.track.BuilderBase;
import cam72cam.immersiverailroading.track.BuilderSwitch;
import cam72cam.immersiverailroading.track.VecYPR;
import cam72cam.immersiverailroading.track.graph.TrackCircuitMarker;
import cam72cam.immersiverailroading.track.graph.TrackMultiGeometrySegment;
import cam72cam.immersiverailroading.track.graph.TrackSingleGeometrySegment;
import cam72cam.immersiverailroading.track.graph.WorldData;
import cam72cam.mod.MinecraftClient;
import cam72cam.mod.entity.Player;
import cam72cam.mod.entity.boundingbox.IBoundingBox;
import cam72cam.mod.item.ItemStack;
import cam72cam.mod.math.Vec3d;
import cam72cam.mod.math.Vec3i;
import cam72cam.mod.world.World;

import java.util.*;
import java.util.function.Predicate;

public class TrackSnapUtil {
    private static final double TRACK_RAY_TIE_EPSILON = 1e-12;
    public static final double TRACK_AIM_RADIUS = 0.75;

    public static VecYPR getNeighborNodeByTile(Player player, World world, Vec3i pos, Vec3d hit, ItemStack stack, boolean isNear) {
        RailSettings stackInfo = RailSettings.from(stack);
        EndPointData endPointData = isNear ? stackInfo.nearPointData : stackInfo.farPointData;

        Vec3d worldPos = new Vec3d(pos).add(hit);
        Vec3d minPos = worldPos;
        double min = Double.MAX_VALUE;

        int hori = Math.max((int) (stackInfo.gauge.scale() * 2), 1);
        int vert = 1;

        boolean succeeded = false;

        float yaw = player.getRotationYaw();
        float yawHead = (540 - yaw) % 360;
        float pitch = 0;
        float roll = 0;
        float rotationYawHead = (player.getRotationYawHead() + 360f) % 360f;

        for (int x = -hori; x <= hori; x++) {
            for (int y = -vert; y <= vert; y++) {
                for (int z = -hori; z <= hori; z++) {
                    Vec3i offset = pos.add(x, y, z);
                    TileRailBase tile = world.getBlockEntity(offset, TileRailBase.class);

                    // Use identity map because overlapping rails may have identical positions.
                    Set<TileRailBase> visited = Collections.newSetFromMap(new IdentityHashMap<>());

                    while (tile != null) {
                        // Prevent infinite loops due to cyclic replaced chains.
                        if (!visited.add(tile)) {
                            break;
                        }

                        /*
                         * Do not overwrite 'tile' directly.
                         * If tile is a Gag, get its parent Rail; otherwise use tile itself.
                         * This preserves the replaced chain for later traversal.
                         */
                        TileRail rail = tile instanceof TileRail
                                ? (TileRail) tile
                                : tile.getParentTile();

                        if (rail != null
                                && rail.info != null
                                && Math.abs(rail.getTrackGauges()[0] - stackInfo.gauge.value()) <= 1.0E-6) {

                            BuilderBase builder = rail.info.getBuilder(world);
                            if(builder instanceof BuilderSwitch) {
                                builder = rail.info.withSettings(mutable -> mutable.type = TrackItems.STRAIGHT).getBuilder(world);
                            }
                            List<VecYPR> renderData = builder.getRenderData();

                            if (!renderData.isEmpty()) {
                                // Offset applied to all endpoints from this rail's origin.
                                Vec3d railOffset = rail.info.placementInfo.placementPosition.add(rail.getPos());

                                if (renderData.size() > 1) {
                                    // First endpoint (near side, reverse roll to match facing)
                                    VecYPR first = renderData.getFirst();
                                    Vec3d p1 = first.add(railOffset);
                                    float yaw1 = first.getYaw();
                                    float pitch1 = first.getPitch();
                                    float roll1 = first.getRoll();
                                    double dist1 = p1.distanceTo(worldPos);

                                    if (dist1 < min ||
                                            (endPointData.trackSnapSettings().snapYaw()
                                                    && dist1 - 0.5 < min
                                                    && succeeded
                                                    && VecUtil.delta(yaw1, yawHead) < VecUtil.delta(yaw, yawHead))) {
                                        min = dist1;
                                        minPos = p1;
                                        yaw = yaw1;
                                        pitch = pitch1;
                                        roll = -roll1;
                                        succeeded = true;
                                    }

                                    // Last endpoint (far side, reverse yaw and pitch)
                                    VecYPR last = renderData.getLast();
                                    Vec3d p2 = last.add(railOffset);
                                    float yaw2 = last.getYaw();
                                    float pitch2 = last.getPitch();
                                    float roll2 = last.getRoll();
                                    double dist2 = p2.distanceTo(worldPos);

                                    if (dist2 < min ||
                                            (endPointData.trackSnapSettings().snapYaw()
                                                    && dist2 - 0.5 < min
                                                    && succeeded
                                                    && VecUtil.delta(yaw2, yawHead) < VecUtil.delta(yaw, yawHead))) {
                                        min = dist2;
                                        minPos = p2;
                                        yaw = yaw2 + 180;
                                        pitch = -pitch2;
                                        roll = roll2;
                                        succeeded = true;
                                    }
                                } else {
                                    // Single endpoint track: no inherent direction; pick the orientation closer to player's facing.
                                    VecYPR data = renderData.getFirst();
                                    Vec3d p = data.add(railOffset);
                                    float currentYaw = data.getYaw();
                                    float currentPitch = data.getPitch();
                                    float currentRoll = data.getRoll();

                                    if (VecUtil.delta(currentYaw, rotationYawHead) > 90) {
                                        currentYaw += 180;
                                        currentRoll = -currentRoll;
                                    }

                                    double dist = p.distanceTo(worldPos);
                                    if (dist < min ||
                                            (endPointData.trackSnapSettings().snapYaw()
                                                    && dist - 0.5 < min
                                                    && succeeded
                                                    && VecUtil.delta(currentYaw, yawHead) < VecUtil.delta(yaw, yawHead))) {
                                        min = dist;
                                        minPos = p;
                                        yaw = currentYaw + 180;
                                        pitch = -currentPitch;
                                        roll = currentRoll;
                                        succeeded = true;
                                    }
                                }
                            }
                        }

                        // Continue along the replaced chain for historical overlays.
                        tile = tile.getReplacedTile();
                    }
                }
            }
        }

        if (min <= hori) {
            yaw = endPointData.trackSnapSettings().snapYaw()
                    ? (540 - yaw) % 360
                    : rotationYawHead;
            return new VecYPR(minPos, yaw, pitch, roll);
        }

        return null;
    }

    public static VecYPR getNeighborNodeOffline(Player player, World world, Vec3i pos, Vec3d hit, ItemStack stack, boolean isNear) {
        WorldData data = WorldData.get(world);
        if (data == null) return null;

        RailSettings stackInfo = RailSettings.from(stack);
        EndPointData endPointData = isNear ? stackInfo.nearPointData : stackInfo.farPointData;

        Vec3d worldPos = new Vec3d(pos).add(hit);
        Vec3d minPos = worldPos;
        double min = Double.MAX_VALUE;

        int hori = Math.max((int) (stackInfo.gauge.scale() * 2), 1);
        int vert = 1;

        boolean succeeded = false;

        float yaw = player.getRotationYaw();
        float yawHead = (540 - yaw) % 360;
        float pitch = 0;
        float roll = 0;
        float rotationYawHead = (player.getRotationYawHead() + 360f) % 360f;

        Set<TrackMultiGeometrySegment> nearbyBlocks = Collections.newSetFromMap(new IdentityHashMap<>());
        for (int x = -hori; x <= hori; x++) {
            for (int y = -vert; y <= vert; y++) {
                for (int z = -hori; z <= hori; z++) {
                    Vec3i scan = pos.add(x, y, z);
                    List<Vec3i> parents = data.getParentsAt(scan);
                    if (parents == null) continue;
                    for (Vec3i parentAbs : parents) {
                        TrackMultiGeometrySegment block = data.getTrackBlockLoaded(parentAbs);
                        if (block != null) {
                            nearbyBlocks.add(block);
                        }
                    }
                }
            }
        }

        double stackGauge = stackInfo.gauge.value();

        for (TrackMultiGeometrySegment block : nearbyBlocks) {
            for (Map<Gauge, TrackSingleGeometrySegment> branch : block.getPaths()) {
                for (Map.Entry<Gauge, TrackSingleGeometrySegment> entry : branch.entrySet()) {
                    Gauge gauge = entry.getKey();
                    if (Math.abs(gauge.value() - stackGauge) > 1.0E-6) continue;

                    TrackSingleGeometrySegment single = entry.getValue();
                    List<VecYPR> points = single.pointsCache;
                    if (points.isEmpty()) continue;

                    Vec3d offset = blueprintSampleOffset(single, world);

                    if (points.size() > 1) {
                        VecYPR first = points.get(0);
                        Vec3d p1 = first.add(offset);
                        float yaw1 = first.getYaw();
                        float pitch1 = first.getPitch();
                        float roll1 = first.getRoll();
                        double dist1 = p1.distanceTo(worldPos);

                        if (dist1 < min ||
                                (endPointData.trackSnapSettings().snapYaw()
                                        && dist1 - 0.5 < min
                                        && succeeded
                                        && VecUtil.delta(yaw1, yawHead) < VecUtil.delta(yaw, yawHead))) {
                            min = dist1;
                            minPos = p1;
                            yaw = yaw1;
                            pitch = pitch1;
                            roll = -roll1;
                            succeeded = true;
                        }

                        VecYPR last = points.get(points.size() - 1);
                        Vec3d p2 = last.add(offset);
                        float yaw2 = last.getYaw();
                        float pitch2 = last.getPitch();
                        float roll2 = last.getRoll();
                        double dist2 = p2.distanceTo(worldPos);

                        if (dist2 < min ||
                                (endPointData.trackSnapSettings().snapYaw()
                                        && dist2 - 0.5 < min
                                        && succeeded
                                        && VecUtil.delta(yaw2, yawHead) < VecUtil.delta(yaw, yawHead))) {
                            min = dist2;
                            minPos = p2;
                            yaw = yaw2 + 180;
                            pitch = -pitch2;
                            roll = roll2;
                            succeeded = true;
                        }
                    } else {
                        VecYPR dataPt = points.get(0);
                        Vec3d p = dataPt.add(offset);
                        float currentYaw = dataPt.getYaw();
                        float currentPitch = dataPt.getPitch();
                        float currentRoll = dataPt.getRoll();

                        if (VecUtil.delta(currentYaw, rotationYawHead) > 90) {
                            currentYaw += 180;
                            currentRoll = -currentRoll;
                        }

                        double dist = p.distanceTo(worldPos);
                        if (dist < min ||
                                (endPointData.trackSnapSettings().snapYaw()
                                        && dist - 0.5 < min
                                        && succeeded
                                        && VecUtil.delta(currentYaw, yawHead) < VecUtil.delta(yaw, yawHead))) {
                            min = dist;
                            minPos = p;
                            yaw = currentYaw + 180;
                            pitch = -currentPitch;
                            roll = currentRoll;
                            succeeded = true;
                        }
                    }
                }
            }
        }

        if (min <= hori) {
            yaw = endPointData.trackSnapSettings().snapYaw()
                    ? (540 - yaw) % 360
                    : rotationYawHead;
            return new VecYPR(minPos, yaw, pitch, roll);
        }

        return null;
    }

    public static TrackCircuitMarker.Anchor getNearestCircuitSample(World world, Vec3i pos, Vec3d hit, double radius) {
        return getNearestCircuitSample(world, pos, hit, radius, 0);
    }

    public static TrackCircuitMarker.Anchor getNearestCircuitSample(World world, Vec3i pos, Vec3d hit, double radius, double gauge) {
        WorldData data = WorldData.get(world);
        if (data == null || !Double.isFinite(radius) || radius < 0) return null;

        Vec3d worldHit = new Vec3d(pos).add(hit);
        double maxDistanceSquared = radius * radius;
        Set<Vec3i> clickedParents = new HashSet<>();
        addParentsAt(data, pos, clickedParents);
        if (data.getTrackBlockLoaded(pos) != null) clickedParents.add(pos);

        TrackCircuitMarker.Anchor anchor = findTrackSample(data, world, clickedParents, worldHit, maxDistanceSquared, gauge, false, null, 0, null);
        if (anchor != null) return anchor;

        // Include adjacent blocks because the rail centerline can lie above its block footprint.
        int blockRadius = (int) Math.ceil(radius) + 1;
        Set<Vec3i> nearbyParents = getTrackParentsNear(data, pos, blockRadius);
        nearbyParents.removeAll(clickedParents);
        return findTrackSample(data, world, nearbyParents, worldHit, maxDistanceSquared, gauge, false, null, 0, null);
    }

    public static TrackCircuitMarker.Anchor getAimedTrackSample(Player player, World world, Vec3i block, Vec3d hit,
                                                                  double radius) {
        if (block != null && BlockUtil.isIRRail(world, block)) {
            return getNearestCircuitSample(world, block, hit.subtract(block), radius);
        }
        return getAimedTrackSample(player, world, block, hit, radius, null);
    }

    public static TrackCircuitMarker.Anchor getAimedTrackSample(Player player, World world, Vec3i block, Vec3d hit,
                                                                  double radius, Predicate<TrackCircuitMarker.Anchor> filter) {
        return getAimedTrackSample(player, world, block, hit, radius, 0, false, filter);
    }

    private static TrackCircuitMarker.Anchor getAimedTrackSample(Player player, World world, Vec3i block, Vec3d hit,
                                                                 double radius, double gauge, boolean endpointsOnly,
                                                                 Predicate<TrackCircuitMarker.Anchor> filter) {
        WorldData data = WorldData.get(world);
        if (data == null) return null;
        Vec3d origin = player.getPositionEyes();
        double reach = player.isCreative() ? 5.0 : 4.5;
        if (block == null) {
            // A block click has its own handler. Air use should never act through that block.
            Vec3d ray = player.getLookVector().scale(reach);
            if (world.isClient ? MinecraftClient.getBlockMouseOver() != null : isAirAimObstructed(world, origin, ray)) {
                return null;
            }
            hit = origin.add(ray);
        } else if (origin.distanceToSquared(hit) > reach * reach) {
            return null;
        }
        return getTrackSampleAlongRay(data, world, origin, hit, radius, gauge, endpointsOnly, filter);
    }

    private static boolean isAirAimObstructed(World world, Vec3d origin, Vec3d ray) {
        // UMC exposes collision boxes on the server. Short boxes follow the ray closely on diagonals.
        if (!world.isBlockLoaded(new Vec3i(origin))) return true;
        int steps = (int) Math.ceil(ray.length() * 8);
        Vec3d padding = new Vec3d(1e-7, 1e-7, 1e-7);
        Vec3d start = origin;
        for (int i = 1; i <= steps; i++) {
            Vec3d end = origin.add(ray.scale((double) i / steps));
            if (!world.isBlockLoaded(new Vec3i(end))) return true;
            IBoundingBox bounds = IBoundingBox.from(start, end).grow(padding);
            if (!world.blocksInBounds(bounds).isEmpty()) return true;
            start = end;
        }
        return false;
    }

    static TrackCircuitMarker.Anchor getTrackSampleAlongRay(WorldData data, World world, Vec3d origin, Vec3d end,
                                                             double radius, double gauge, boolean endpointsOnly,
                                                             Predicate<TrackCircuitMarker.Anchor> filter) {
        if (!Double.isFinite(radius) || radius < 0) return null;
        Vec3d ray = end.subtract(origin);
        double lengthSquared = ray.lengthSquared();
        if (!(lengthSquared > 0) || !Double.isFinite(lengthSquared)) return null;

        // The footprint index includes rails built without gag blocks.
        int steps = (int) Math.ceil(Math.sqrt(lengthSquared));
        int margin = (int) Math.ceil(radius) + 1;
        Set<Vec3i> scanned = new HashSet<>();
        Set<Vec3i> parents = new HashSet<>();
        for (int i = 0; i <= steps; i++) {
            Vec3i center = new Vec3i(origin.add(ray.scale((double) i / steps)));
            for (int x = -margin; x <= margin; x++) {
                for (int y = -margin; y <= margin; y++) {
                    for (int z = -margin; z <= margin; z++) {
                        Vec3i position = center.add(x, y, z);
                        if (scanned.add(position)) addParentsAt(data, position, parents);
                    }
                }
            }
        }
        return findTrackSample(data, world, parents, origin, radius * radius, gauge, endpointsOnly, ray, lengthSquared, filter);
    }

    private static VecYPR getAimedBlueprintEndpoint(Player player, World world, Vec3i block, Vec3d hit,
                                                    Gauge gauge, boolean snapYaw) {
        TrackCircuitMarker.Anchor anchor = getAimedTrackSample(player, world, block, hit, TRACK_AIM_RADIUS,
                gauge.value(), true, null);
        if (anchor == null) return null;

        TrackSingleGeometrySegment segment = WorldData.get(world).getCircuitSegment(anchor.path());
        int index = anchor.sampleIndex();
        VecYPR sample = segment.pointsCache.get(index);
        float headYaw = (player.getRotationYawHead() + 360) % 360;
        float yaw = sample.getYaw();
        float pitch = sample.getPitch();
        float roll = sample.getRoll();

        if (segment.pointsCache.size() == 1 && VecUtil.delta(yaw, headYaw) > 90) {
            yaw += 180;
            roll = -roll;
        }
        if (index != 0 || segment.pointsCache.size() == 1) {
            yaw += 180;
            pitch = -pitch;
        } else {
            roll = -roll;
        }
        return new VecYPR(sample.add(blueprintSampleOffset(segment, world)),
                snapYaw ? (540 - yaw) % 360 : headYaw, pitch, roll);
    }

    private static Vec3d blueprintSampleOffset(TrackSingleGeometrySegment segment, World world) {
        return segment.getAndUpdateBuilder(world).info.placementInfo.placementPosition.add(segment.getAbsPos());
    }

    public static int getCircuitSampleSide(WorldData data, TrackCircuitMarker.Anchor anchor, float playerYaw) {
        TrackSingleGeometrySegment segment = data.getCircuitSegment(anchor.path());
        if (segment == null) return 0;

        List<VecYPR> points = segment.pointsCache;
        int index = anchor.sampleIndex();
        if (points.size() < 2 || index >= points.size()) return 0;
        if (index == 0) return 1;
        if (index == points.size() - 1) return -1;

        Vec3d forward = VecUtil.fromWrongYaw(1, playerYaw);
        VecYPR point = points.get(index);
        double towardNext = horizontalAlignment(point, points.get(index + 1), forward);
        double towardPrevious = horizontalAlignment(point, points.get(index - 1), forward);
        return towardNext >= towardPrevious ? 1 : -1;
    }

    public static Set<Vec3i> getTrackParentsNear(WorldData data, Vec3i center, int blockRadius) {
        Set<Vec3i> parents = new HashSet<>();
        for (int x = -blockRadius; x <= blockRadius; x++) {
            for (int y = -blockRadius; y <= blockRadius; y++) {
                for (int z = -blockRadius; z <= blockRadius; z++) {
                    addParentsAt(data, center.add(x, y, z), parents);
                }
            }
        }
        return parents;
    }

    private static void addParentsAt(WorldData data, Vec3i pos, Set<Vec3i> parents) {
        List<Vec3i> atPosition = data.getParentsAt(pos);
        if (atPosition != null) parents.addAll(atPosition);
    }

    private static TrackCircuitMarker.Anchor findTrackSample(WorldData data, World world, Set<Vec3i> parents,
                                                              Vec3d origin, double maxDistanceSquared, double gauge, boolean endpointsOnly,
                                                              Vec3d ray, double rayLengthSquared, Predicate<TrackCircuitMarker.Anchor> filter) {
        TrackCircuitMarker.Anchor best = null;
        double bestDistanceSquared = maxDistanceSquared;
        double bestDepth = Double.POSITIVE_INFINITY;
        List<Vec3i> orderedParents = new ArrayList<>(parents);
        orderedParents.sort(Comparator.comparingInt((Vec3i p) -> p.x).thenComparingInt(p -> p.y).thenComparingInt(p -> p.z));
        for (Vec3i parent : orderedParents) {
            TrackMultiGeometrySegment track = data.getTrackBlockLoaded(parent);
            if (track == null) continue;

            List<Map<Gauge, TrackSingleGeometrySegment>> paths = track.getPaths();
            for (int pathIndex = 0; pathIndex < paths.size(); pathIndex++) {
                List<TrackSingleGeometrySegment> segments = new ArrayList<>(paths.get(pathIndex).values());
                segments.sort(Comparator.comparingDouble(segment -> segment.gauge.value()));
                for (TrackSingleGeometrySegment segment : segments) {
                    double gaugeTolerance = endpointsOnly ? 1e-6 : 0;
                    if (gauge > 0 && Math.abs(segment.gauge.value() - gauge) > gaugeTolerance) continue;
                    Vec3d localOrigin = origin.subtract(segment.getPhysicalSampleOffset(world));
                    List<VecYPR> points = segment.pointsCache;
                    int step = endpointsOnly ? Math.max(1, points.size() - 1) : 1;
                    for (int sampleIndex = 0; sampleIndex < points.size(); sampleIndex += step) {
                        Vec3d sample = points.get(sampleIndex);
                        double depth = 0;
                        double distanceSquared;
                        if (ray == null) {
                            distanceSquared = sample.distanceToSquared(localOrigin);
                        } else {
                            Vec3d offset = sample.subtract(localOrigin);
                            double projection = offset.dotProduct(ray);
                            if (projection < 0 || projection > rayLengthSquared) continue;
                            depth = projection / rayLengthSquared;
                            distanceSquared = offset.crossProduct(ray).lengthSquared() / rayLengthSquared;
                        }
                        if (!(distanceSquared <= maxDistanceSquared)) continue;
                        double difference = distanceSquared - bestDistanceSquared;
                        double tolerance = ray == null ? 0 : TRACK_RAY_TIE_EPSILON;
                        if (best == null || difference < -tolerance || Math.abs(difference) <= tolerance && depth < bestDepth) {
                            TrackCircuitMarker.Anchor candidate = new TrackCircuitMarker.Anchor(parent, pathIndex,
                                    segment.gauge.value(), sampleIndex);
                            if (filter != null && !filter.test(candidate)) continue;
                            best = candidate;
                            bestDistanceSquared = distanceSquared;
                            bestDepth = depth;
                        }
                    }
                }
            }
        }
        return best;
    }

    private static double horizontalAlignment(VecYPR from, VecYPR to, Vec3d forward) {
        double dx = to.x - from.x;
        double dz = to.z - from.z;
        double length = Math.hypot(dx, dz);
        return length > 0 ? (dx * forward.x + dz * forward.z) / length : Double.NEGATIVE_INFINITY;
    }

    //TODO: keep stack info so that we wont lost it after applying snapping
    public static SnappedResult applySnapAndAdjust(Player player, World world, Vec3i pos, Vec3d hit, ItemStack stack, boolean isNear, boolean isPreview) {
        RailSettings stackInfo = RailSettings.from(stack);
        boolean succeeded = false;
        float yaw = player.getRotationYawHead();
        VecYPR snapped = null;

        EndPointData pointData = isNear ? stackInfo.nearPointData : stackInfo.farPointData;

        if (pointData.trackSnapSettings().snapPos()) {
            if (Config.ConfigDebug.offWorldPathing) {
                if (pos != null) snapped = getNeighborNodeOffline(player, world, pos, hit, stack, isNear);
                if (snapped == null && (pos == null || !BlockUtil.isIRRail(world, pos))) {
                    snapped = getAimedBlueprintEndpoint(player, world, pos, pos == null ? null : hit.add(pos),
                            stackInfo.gauge, pointData.trackSnapSettings().snapYaw());
                }
            } else if (pos != null) {
                snapped = getNeighborNodeByTile(player, world, pos, hit, stack, isNear);
            }
            if (snapped != null) {
                succeeded = true;

                Vec3d snapOffset = pointData.trackSnapSettings().snapOffset();
                if(snapOffset != Vec3d.ZERO) { // Though using Vec3d, xyz are still controlled separately lol
                    VecYPR wrongYawSnapped = new VecYPR(snapped, VecUtil.toWrongYaw(snapped.getYaw()), snapped.getPitch(), snapped.getRoll());
                    Vec3d forward = wrongYawSnapped.toMatrix3().forward().normalize().scale(snapOffset.x);
                    Vec3d right = wrongYawSnapped.toMatrix3().right().normalize().scale(-snapOffset.z);
                    Vec3d up = wrongYawSnapped.toMatrix3().up().normalize().scale(snapOffset.y);
                    snapped = snapped.add(forward).add(right).add(up);
                }

                if(pointData.trackSnapSettings().inverted()) {
                    snapped = new VecYPR(snapped, (snapped.getYaw() + 180) % 360, -snapped.getPitch(), -snapped.getRoll());
                }

                double EPS = 1e-3;
                if (Math.abs(Math.round(snapped.y) - snapped.y) < EPS) { // we don't want to see something like 0.99985
                    snapped = new VecYPR(snapped.x, Math.round(snapped.y), snapped.z, snapped.getYaw(), snapped.getPitch(), snapped.getRoll());
                }

                pos = new Vec3i(snapped.x, snapped.y, snapped.z);
                hit = snapped.subtract(pos);

                if (pointData.trackSnapSettings().snapYaw()) {
                    yaw = snapped.getYaw();
                } else {
                    yaw = PlacementInfo.getYaw(yaw, pointData.posYaw(), pointData.posYawType(), false);
                }

                if (pointData.trackSnapSettings().snapRoll() && stackInfo.rollAndOffsetInfo != null) {
                    double newRoll = stackInfo.rollAndOffsetInfo.degreeMode()
                            ? snapped.getRoll()
                            : stackInfo.gauge.value() * 100 * Math.sin(Math.toRadians(snapped.getRoll()));
                    if (!isNear) newRoll = -newRoll;

                    RollAndOffsetInfo.Mutable rollMutable = stackInfo.rollAndOffsetInfo.mutable();
                    rollMutable.tryDeltaValue(isNear ? 0.0 : 1.0, newRoll, RollAndOffsetInfo.ExtraInfoType.ROLL);
                    stackInfo = stackInfo.with(mutable -> mutable.rollAndOffsetInfo = rollMutable.immutable());
                }

                if (pointData.trackSnapSettings().snapHeight()) {
                    Vec3d offset = new Vec3d(0, hit.y, 0);
                    if(stackInfo.rollAndOffsetInfo != null) {// Must be done after roll is confirmed
                        RollAndOffsetInfo.RollAndVertOffsetAlignType type = stackInfo.rollAndOffsetInfo.rollOffsetType();
                        double rawRoll = stackInfo.rollAndOffsetInfo.getRawRoll(isNear ? 0.0 : 1.0);
                        if(!isNear) rawRoll = -rawRoll;
                        double rollOffset = stackInfo.rollAndOffsetInfo.degreeMode()
                                ? Math.sin(Math.toRadians(rawRoll)) * Gauge.STANDARD * stackInfo.gauge.scale()
                                : rawRoll * 0.01 * stackInfo.gauge.scale();
                        if(!isNear) rollOffset = -rollOffset;

                        if(type == RollAndOffsetInfo.RollAndVertOffsetAlignType.LEFT) {
                            offset = offset.add(0, rollOffset / 2, 0);
                        } else if(type == RollAndOffsetInfo.RollAndVertOffsetAlignType.RIGHT) {
                            offset = offset.subtract(0, rollOffset / 2, 0);
                        }
                    }

                    Vec3d finalOffset = offset;
                    EndPointData updated = pointData.with(mutable -> mutable.offset = finalOffset);

                    pointData = updated;
                    stackInfo = isNear
                            ? stackInfo.with(mutable -> mutable.nearPointData = updated)
                            : stackInfo.with(mutable -> mutable.farPointData = updated);
                }

                if (pointData.trackSnapSettings().snapPitch() && stackInfo.smoothing == TrackSmoothing.PITCH_SPECIFIED) {
                    float newPitch = pointData.pitchDegreeMode()
                            ? snapped.getPitch()
                            : (float) (Math.tan(Math.toRadians(snapped.getPitch())) * 1000);
                    EndPointData updated = pointData.with(mutable -> mutable.pitch = isNear ? newPitch : -newPitch);

                    pointData = updated;
                    stackInfo = isNear
                            ? stackInfo.with(mutable -> mutable.nearPointData = updated)
                            : stackInfo.with(mutable -> mutable.farPointData = updated);
                }

                stackInfo.write(stack);
            }
        }

        if (pos == null) return null;
        if (!succeeded && hit.y - Math.floor(hit.y) >= 0.5) {
            hit = hit.add(0, 1, 0);
        }

        if (isPreview) {
            Vec3i previewPos = pos.up().up();
            for (int i = 0; i < 2; i++) {
                Vec3i below = previewPos.down();
                if (BlockUtil.canBeReplaced(world, below, false)
                        && (!BlockUtil.isIRRail(world, below) || world.getBlockEntity(below, TileRailBase.class).getRailHeight() <= 0.5)) {
                    previewPos = below;
                } else {
                    break;
                }
            }
            // Express the same world hit relative to the preview block.
            hit = hit.subtract(previewPos.subtract(pos));
            pos = previewPos;
        }

        return new SnappedResult(pos, hit, yaw, succeeded);
    }

    public record SnappedResult(Vec3i pos, Vec3d hit, float yaw, boolean succeeded) {}
}
