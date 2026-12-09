package cam72cam.immersiverailroading.render.util;

import cam72cam.immersiverailroading.ConfigGraphics;
import cam72cam.immersiverailroading.library.Gauge;
import cam72cam.immersiverailroading.track.BuilderCubicCurve;
import cam72cam.immersiverailroading.track.CubicCurve;
import cam72cam.immersiverailroading.track.VecYPR;
import cam72cam.immersiverailroading.track.graph.*;
import cam72cam.mod.MinecraftClient;
import cam72cam.mod.math.Matrix3;
import cam72cam.mod.math.Vec3d;
import cam72cam.mod.math.Vec3i;
import cam72cam.mod.render.opengl.BlendMode;
import cam72cam.mod.render.opengl.LineBatch;
import cam72cam.mod.render.opengl.RenderState;
import cam72cam.mod.world.World;

import java.util.List;
import java.util.Map;

public class VolumetricCurveRenderer {

    private static final Vec3d HANDLE_Y_OFFSET = new Vec3d(0, -1 / 32f, 0);
    private static final Vec3d CURVE_Y_OFFSET = new Vec3d(0, 1, 0);
    private static final Vec3d HANDLE_TOP_OFFSET = new Vec3d(0, 1 + 1 / 16f, 0);
    private static final Vec3d GAP_Y_OFFSET = new Vec3d(0, 1 + 1 / 32f, 0);
    private static final int[][] BOX_EDGES = {
            {0, 1}, {1, 2}, {2, 3}, {3, 0},
            {4, 5}, {5, 6}, {6, 7}, {7, 4},
            {0, 4}, {1, 5}, {2, 6}, {3, 7},
    };

    private static final BlendMode BLEND_ALPHA =
            new BlendMode(BlendMode.GL_SRC_ALPHA, BlendMode.GL_ONE_MINUS_SRC_ALPHA);

    public static void renderWireFrame(RenderState state, float partialTicks) {
        World world = MinecraftClient.getPlayer().getWorld();
        Vec3d playerPosition = MinecraftClient.getPlayer().getPosition();

        WorldData data = WorldData.get(world);
        if (data == null) return;

        // Keep nearby vertices precise when the batch packs them as floats.
        Vec3i origin = new Vec3i(playerPosition);
        LineBatch lines = new LineBatch();
        double maxBlockDist = ConfigGraphics.TrackRenderDistance;
        double maxBlockDistSq = maxBlockDist * maxBlockDist;
        Map<Long, TrackRegion> regions = data.getRegions();

        for (TrackRegion region : regions.values()) {
            for (TrackMultiGeometrySegment segment : region.trackBlocks.values()) {
                Vec3i segmentPos = segment.getAbsPos();
                double ddx = playerPosition.x - segmentPos.x;
                double ddy = playerPosition.y - segmentPos.y;
                double ddz = playerPosition.z - segmentPos.z;
                if (ddx * ddx + ddy * ddy + ddz * ddz > maxBlockDistSq) continue;

                for (Map<Gauge, TrackSingleGeometrySegment> branch : segment.getPaths()) {
                    for (TrackSingleGeometrySegment single : branch.values()) {
                        BuilderCubicCurve builder = single.getAndUpdateBuilder(world);
                        Vec3d blockPos = new Vec3d(single.getAbsPos()).subtract(origin);
                        Vec3d blockOffset = blockPos.add(builder.info.placementInfo.placementPosition);

                        appendBlockWireFrame(lines, new VecYPR(blockPos.add(0.5, 0.5, 0.5), 0), Color.YELLOW, 1);
                        appendCurve(lines, single.pointsCache, blockOffset.add(CURVE_Y_OFFSET), Color.LIME);
                        appendHandles(lines, builder.getCurve(), blockOffset.add(HANDLE_TOP_OFFSET),
                                Color.MAGENTA, Color.CYAN, Color.RED, 1 / 4f);
                    }
                }
            }
        }

        for (TrackEdge edge : data.edges) {
            if (edge.edgeType != TrackEdge.EdgeType.GAP) continue;

            TrackNode from = data.nodes.get(edge.from);
            TrackNode to = data.nodes.get(edge.to);
            if (from == null || to == null) continue;

            Vec3d f = new Vec3d(from.point.x - origin.x, from.point.y - origin.y, from.point.z - origin.z).add(GAP_Y_OFFSET);
            Vec3d t = new Vec3d(to.point.x - origin.x, to.point.y - origin.y, to.point.z - origin.z).add(GAP_Y_OFFSET);
            if (from.point.distanceTo(to.point) < 0.05) {
                t = t.add(0, 0.1, 0);
            }
            appendLine(lines, f, t, Color.ORANGE);
        }

        long currentRegionId = TrackRegionUtil.vecToRegion(origin);
        int playerRx = TrackRegionUtil.regionX(currentRegionId);
        int playerRz = TrackRegionUtil.regionZ(currentRegionId);
        for (long regionId : regions.keySet()) {
            int rx = TrackRegionUtil.regionX(regionId);
            int rz = TrackRegionUtil.regionZ(regionId);
            boolean detailed = Math.abs(rx - playerRx) <= 8 && Math.abs(rz - playerRz) <= 8;

            int minX = (rx << 9) - origin.x;
            int minZ = (rz << 9) - origin.z;
            appendRegionBounds(lines, minX, -origin.y, minZ, minX + 512, 256 - origin.y, minZ + 512, detailed);
        }

        lines.draw(state.clone().translate(origin.x, origin.y, origin.z).blend(BLEND_ALPHA));
    }

    private static void appendBlockWireFrame(LineBatch lines, VecYPR pos, Color color, double size) {
        double inset = size * 0.002;
        double half = size / 2.0;
        double h0 = -half + inset;
        double h1 = half - inset;

        Vec3d[] corners = {
                new Vec3d(h0, h0, h0),
                new Vec3d(h1, h0, h0),
                new Vec3d(h1, h0, h1),
                new Vec3d(h0, h0, h1),
                new Vec3d(h0, h1, h0),
                new Vec3d(h1, h1, h0),
                new Vec3d(h1, h1, h1),
                new Vec3d(h0, h1, h1),
        };

        Matrix3 matrix = pos.toMatrix3();
        for (int i = 0; i < corners.length; i++) {
            corners[i] = matrix.apply(corners[i]).add(pos);
        }
        appendBoxEdges(lines, corners, color);
    }

    private static void appendBoxEdges(LineBatch lines, Vec3d[] corners, Color color) {
        for (int[] edge : BOX_EDGES) {
            appendLine(lines, corners[edge[0]], corners[edge[1]], color);
        }
    }

    private static void appendLine(LineBatch lines, Vec3d start, Vec3d end, Color color) {
        lines.line(start, end, color.r(), color.g(), color.b(), color.a());
    }

    private static void appendCurve(LineBatch lines, List<VecYPR> points, Vec3d offset, Color color) {
        if (points == null || points.size() < 2) return;
        for (int i = 0; i < points.size() - 1; i++) {
            VecYPR a = points.get(i);
            VecYPR b = points.get(i + 1);
            lines.line(a.x + offset.x, a.y + offset.y, a.z + offset.z,
                    b.x + offset.x, b.y + offset.y, b.z + offset.z,
                    color.r(), color.g(), color.b(), color.a());
        }
    }

    private static void appendHandles(LineBatch lines, CubicCurve curve, Vec3d offset,
                                      Color handleColor, Color pointColor, Color controlColor, double pointSize) {
        Vec3d p1 = curve.p1.add(offset);
        Vec3d ctrl1 = curve.ctrl1.add(offset);
        Vec3d ctrl2 = curve.ctrl2.add(offset);
        Vec3d p2 = curve.p2.add(offset);

        appendLine(lines, p1, ctrl1, handleColor);
        appendLine(lines, p2, ctrl2, handleColor);

        appendBlockWireFrame(lines, new VecYPR(p1.add(HANDLE_Y_OFFSET), 45, 0, 0), pointColor, pointSize);
        appendBlockWireFrame(lines, new VecYPR(ctrl1.add(HANDLE_Y_OFFSET), 45, 0, 0), controlColor, pointSize);
        appendBlockWireFrame(lines, new VecYPR(ctrl2.add(HANDLE_Y_OFFSET), 45, 0, 0), controlColor, pointSize);
        appendBlockWireFrame(lines, new VecYPR(p2.add(HANDLE_Y_OFFSET), 45, 0, 0), pointColor, pointSize);
    }

    private static void appendRegionBounds(LineBatch lines, int minX, int minY, int minZ,
                                           int maxX, int maxY, int maxZ, boolean detailed) {
        Vec3d[] corners = {
                new Vec3d(minX, minY, minZ),
                new Vec3d(maxX, minY, minZ),
                new Vec3d(maxX, minY, maxZ),
                new Vec3d(minX, minY, maxZ),
                new Vec3d(minX, maxY, minZ),
                new Vec3d(maxX, maxY, minZ),
                new Vec3d(maxX, maxY, maxZ),
                new Vec3d(minX, maxY, maxZ),
        };
        appendBoxEdges(lines, corners, Color.YELLOW);

        if (!detailed) return;

        final int step = 32;
        Color color = Color.YELLOW;

        for (int y : new int[]{minY, maxY}) {
            for (int x = minX + step; x < maxX; x += step) {
                lines.line(x, y, minZ, x, y, maxZ, color.r(), color.g(), color.b(), color.a());
            }
            for (int z = minZ + step; z < maxZ; z += step) {
                lines.line(minX, y, z, maxX, y, z, color.r(), color.g(), color.b(), color.a());
            }
        }

        for (int x : new int[]{minX, maxX}) {
            for (int z = minZ + step; z < maxZ; z += step) {
                lines.line(x, minY, z, x, maxY, z, color.r(), color.g(), color.b(), color.a());
            }
            for (int y = minY + step; y < maxY; y += step) {
                lines.line(x, y, minZ, x, y, maxZ, color.r(), color.g(), color.b(), color.a());
            }
        }

        for (int z : new int[]{minZ, maxZ}) {
            for (int x = minX + step; x < maxX; x += step) {
                lines.line(x, minY, z, x, maxY, z, color.r(), color.g(), color.b(), color.a());
            }
            for (int y = minY + step; y < maxY; y += step) {
                lines.line(minX, y, z, maxX, y, z, color.r(), color.g(), color.b(), color.a());
            }
        }
    }
}
