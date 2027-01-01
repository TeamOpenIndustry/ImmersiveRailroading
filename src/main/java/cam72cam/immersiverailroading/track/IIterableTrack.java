package cam72cam.immersiverailroading.track;

import cam72cam.immersiverailroading.util.RailInfo;
import cam72cam.mod.math.Vec3d;

import java.util.List;

public interface IIterableTrack {
    List<VecYPR> getPath(double stepSize);

    List<BuilderBase> getSubBuilders();

    default double switchRouteDistanceSquared(RailInfo info, Vec3d position, Vec3d motion, boolean active) {
        double scale = info.settings.gauge.scale();
        Vec3d relative = position.subtract(info.placementInfo.placementPosition).add(0, -info.getTrackHeight() * scale, 0);
        List<VecYPR> positions = getPath(0.25 * scale);
        if (positions.isEmpty()) return Double.POSITIVE_INFINITY;
        if (positions.size() == 1) return relative.distanceToSquared(positions.getFirst());

        int left = 0;
        int right = positions.size() - 1;
        while (left < right) {
            int mid = (left + right) / 2;
            if (positions.get(mid).distanceToSquared(relative) > positions.get(mid + 1).distanceToSquared(relative)) {
                left = mid + 1;
            } else {
                right = mid;
            }
        }

        // Project onto both segments beside the closest sample. The spacing between samples
        // can be much larger than the separation between two shallow branches.
        double best = Double.POSITIVE_INFINITY;
        for (int i = Math.max(0, left - 1); i <= left && i + 1 < positions.size(); i++) {
            Vec3d start = positions.get(i);
            Vec3d segment = positions.get(i + 1).subtract(start);
            double lengthSquared = segment.lengthSquared();
            if (lengthSquared == 0) continue;
            double along = motion.dotProduct(segment);
            if (active && along > 0 && relative.distanceToSquared(positions.getFirst()) < 0.25 * scale * scale) {
                // Facing the points at the common entrance: follow the open route.
                return 0;
            }
            double t = Math.clamp(relative.subtract(start).dotProduct(segment) / lengthSquared, 0, 1);
            double distance = relative.distanceToSquared(start.add(segment.scale(t)));
            // Use heading only to break near ties at crossings, not to pull a wheel off a curve.
            double lateral = Math.max(0, motion.lengthSquared() - along * along / lengthSquared);
            best = Math.min(best, distance + lateral * 0.0001);
        }
        return best;
    }
}
