package cam72cam.immersiverailroading.track;

import cam72cam.immersiverailroading.library.SwitchState;
import cam72cam.immersiverailroading.library.TrackItems;
import cam72cam.immersiverailroading.util.MathUtil;
import cam72cam.immersiverailroading.util.RailInfo;
import cam72cam.immersiverailroading.util.VecUtil;
import cam72cam.mod.math.Matrix3;
import cam72cam.mod.math.Vec3d;
import cam72cam.mod.math.Vec3i;
import cam72cam.mod.world.World;

import java.util.ArrayList;
import java.util.List;

public record SwitchRenderData(RailInfo info, Vec3i pos, List<VecYPR> pieces, String modelKey) {
    public interface Source {
        List<SwitchRenderData> getSwitchRenderData(boolean allSections);
    }

    private record PointRailOffset(int side, double length, double travel) {}

    public Vec3d origin() {
        return info.placementInfo.placementPosition.add(pos);
    }

    private static Vec3d origin(BuilderBase builder) {
        return builder.info.placementInfo.placementPosition.add(builder.pos);
    }

    static List<VecYPR> flatten(BuilderBase root, List<SwitchRenderData> sections) {
        List<VecYPR> pieces = new ArrayList<>();
        Vec3d near = origin(root);
        for (SwitchRenderData section : sections) {
            Vec3d offset = section.origin().subtract(near);
            for (VecYPR piece : section.pieces) {
                pieces.add(piece.translateWithChildren(offset));
            }
        }
        return pieces;
    }

    public static List<SwitchRenderData> forPlacedSwitch(World world, RailInfo root, List<RailInfo> branches, List<Vec3i> positions) {
        return create(root.switchState, placedRoutes(world, root, branches, positions), 1);
    }

    public static List<List<SwitchRenderData>> placedPoses(World world, RailInfo root, List<RailInfo> branches, List<Vec3i> positions) {
        List<BuilderCubicCurve> routes = placedRoutes(world, root, branches, positions);
        List<List<SwitchRenderData>> poses = new ArrayList<>();
        for (int i = 0; i < routes.size(); i++) {
            poses.add(create(i, routes, 1));
        }
        return poses;
    }

    private static List<BuilderCubicCurve> placedRoutes(World world, RailInfo root, List<RailInfo> branches, List<Vec3i> positions) {
        TrackItems shape = root.settings.type == TrackItems.SWITCH || root.multiSwitchInfo == null
                ? TrackItems.STRAIGHT : root.multiSwitchInfo.realShapeType();
        RailInfo main = root.withSettings(settings -> settings.type = shape != null ? shape : TrackItems.STRAIGHT);
        List<BuilderCubicCurve> routes = new ArrayList<>();
        routes.add((BuilderCubicCurve) main.getBuilder(world));
        for (int i = 0; i < Math.min(branches.size(), positions.size()); i++) {
            routes.add((BuilderCubicCurve) branches.get(i).getBuilder(world, positions.get(i)));
        }
        // Later segments of a placed branch render at their own TileRail.
        return routes;
    }

    static List<SwitchRenderData> create(SwitchState state, List<BuilderCubicCurve> routes, int maxSections) {
        return create(activeRoute(state, routes.size()), routes, maxSections);
    }

    public static int activeRoute(SwitchState state, int routeCount) {
        int index = Math.max(0, state.ordinal() - SwitchState.STRAIGHT.ordinal());
        return index < routeCount ? index : 0;
    }

    private static List<SwitchRenderData> create(int activeIndex, List<BuilderCubicCurve> routes, int maxSections) {
        List<SwitchRenderData> result = new ArrayList<>();
        BuilderCubicCurve active = firstSection(routes.get(activeIndex));
        List<VecYPR> activePath = active.getPath(0.25);
        for (int i = 0; i < routes.size(); i++) {
            BuilderCubicCurve route = routes.get(i);
            List<BuilderBase> split = route.getSubBuilders();
            List<BuilderBase> sections = split == null ? List.of(route) : split;
            for (int j = 0; j < Math.min(maxSections, sections.size()); j++) {
                BuilderCubicCurve section = (BuilderCubicCurve) sections.get(j);
                List<VecYPR> pieces = section.getRenderData();
                PointRailOffset offset = null;
                if (i != activeIndex && j == 0) {
                    offset = pointRailOffset(section, activePath, origin(active).subtract(origin(section)));
                    if (offset != null) applyOffset(pieces, offset);
                }
                RailInfo sectionInfo = section.info;
                if (sectionInfo.settings.type == TrackItems.MULTISWITCH) {
                    TrackItems type = sectionInfo.multiSwitchInfo != null ? sectionInfo.multiSwitchInfo.realShapeType() : null;
                    sectionInfo = sectionInfo.withSettings(settings -> settings.type = type != null ? type : TrackItems.STRAIGHT);
                }
                String modelKey = sectionInfo.geometryID + "|switch:" + offset;
                result.add(new SwitchRenderData(sectionInfo, section.pos, pieces, modelKey));
            }
        }
        return result;
    }

    private static BuilderCubicCurve firstSection(BuilderCubicCurve route) {
        List<BuilderBase> sections = route.getSubBuilders();
        return sections == null ? route : (BuilderCubicCurve) sections.getFirst();
    }

    private static PointRailOffset pointRailOffset(BuilderCubicCurve branch, List<VecYPR> active, Vec3d activeOrigin) {
        List<VecYPR> path = branch.getPath(0.25);
        if (path.size() < 2 || active.size() < 2) return null;

        double scale = branch.info.settings.gauge.scale();
        double clearance = 0.5 * scale;
        double along = 0;
        int side = 0;
        int segment = 0;
        for (int i = 0; i < path.size(); i++) {
            VecYPR point = path.get(i);
            if (i != 0) along += point.distanceTo(path.get(i - 1));

            // Follow the active route from its entrance so a later curve cannot steal this match.
            Vec3d nearest = closestPoint(point, active, segment, activeOrigin);
            while (segment + 2 < active.size()) {
                Vec3d next = closestPoint(point, active, segment + 1, activeOrigin);
                if (VecUtil.flatDistance(point, next) >= VecUtil.flatDistance(point, nearest)) break;
                nearest = next;
                segment++;
            }

            Vec3d difference = point.subtract(nearest);
            if (segment + 2 == active.size() && nearest.equals(active.getLast().add(activeOrigin))
                    && difference.dotProduct(active.getLast().subtract(active.get(segment))) > 0) break;
            double lateral = difference.dotProduct(VecUtil.fromYaw(1, point.getYaw() + 90));
            if (Math.abs(difference.y) >= clearance) break;
            if (Math.abs(lateral) > 0.001 * scale) {
                int currentSide = lateral > 0 ? 1 : -1;
                if (side != 0 && currentSide != side) break;
                side = currentSide;
            }
            if (Math.abs(lateral) >= clearance) break;
        }
        if (side == 0 || along == 0) return null;
        return new PointRailOffset(side, along, 0.2 * scale * branch.info.getTrackModel().spacing);
    }

    private static Vec3d closestPoint(Vec3d point, List<VecYPR> path, int segment, Vec3d origin) {
        Vec3d start = path.get(segment).add(origin);
        Vec3d delta = path.get(segment + 1).subtract(path.get(segment));
        Vec3d relative = point.subtract(start);
        double lengthSquared = delta.x * delta.x + delta.z * delta.z;
        double fraction = lengthSquared == 0 ? 0
                : MathUtil.clamp((relative.x * delta.x + relative.z * delta.z) / lengthSquared, 0, 1);
        return start.add(delta.scale(fraction));
    }

    private static void applyOffset(List<VecYPR> pieces, PointRailOffset offset) {
        double along = 0;
        int railIndex = offset.side > 0 ? 0 : 1;
        for (int i = 0; i < pieces.size(); i++) {
            VecYPR piece = pieces.get(i);
            if (i != 0) along += piece.distanceTo(pieces.get(i - 1));
            if (along >= offset.length) break;
            double remaining = 1 - along / offset.length;
            double shift = offset.side * offset.travel * remaining * remaining;
            double slope = -2 * offset.side * offset.travel * remaining / offset.length;
            VecYPR rail = piece.getChildren().get(railIndex);
            Matrix3 orientation = rail.toMatrix3();
            Vec3d moved = piece.toMatrix3().right().scale(shift);
            Matrix3 bent = Matrix3.fromBasis(orientation.forward().add(orientation.right().scale(slope)), orientation.right());
            piece.getChildren().set(railIndex, rail.add(moved).withMatrix3(bent));
        }
    }
}
