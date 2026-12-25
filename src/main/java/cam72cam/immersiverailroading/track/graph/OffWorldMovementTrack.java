package cam72cam.immersiverailroading.track.graph;

import cam72cam.immersiverailroading.library.SwitchState;
import cam72cam.immersiverailroading.library.TrackItems;
import cam72cam.immersiverailroading.thirdparty.trackapi.IRPathingData;
import cam72cam.immersiverailroading.track.VecYPR;
import cam72cam.mod.math.Vec3d;
import cam72cam.mod.math.Vec3i;
import cam72cam.mod.world.World;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class OffWorldMovementTrack {
    private static final int MAX_ITERATIONS = 64;
    private static final double EPS = 1e-6;

    public static void getNextPosition(IRPathingData current, Vec3d motion, double gauge, World world) {
        WorldData data = WorldData.get(world);
        if (data == null) return;

        double motionDist = motion.length();
        if (motionDist < EPS) {
            if(current.getTopoEdge() != null) {
                TrackEdge edge = current.getTopoEdge();
                if(edge.edgeType == TrackEdge.EdgeType.NORMAL) {
                    Vec3i trackBlockPos = TrackRegionUtil.toBlockPos(edge.from.regionPos(), edge.from.regionBlockPos());
                    TrackMultiGeometrySegment segment = WorldData.get(world).getTrackBlockEnsured(trackBlockPos);
                    if(segment != null && segment.type == TrackItems.TURNTABLE) {
                        Vec3d next = positionOnEdge(edge, current.getTopoT(), world);
                        current.advanceTo(next);//special
                    }
                }
            } else {
                initCurrent(current, world, gauge);
            }
            return;
        }

        if (current.getTopoEdge() == null) {
            if (!initCurrent(current, world, gauge)) return;
        }

        double[] posOut = new double[4];
        Set<TrackEdge> zeroVisited = new HashSet<>();
        Vec3d heading = motion.scale(1.0 / motionDist);
        TrackNodeId enteredAt = null;

        for (int iter = 0; iter < MAX_ITERATIONS && motionDist > EPS; iter++) {
            TrackEdge edge = current.getTopoEdge();
            if (edge == null) return;

            TrackNode from = data.topology.getNode(edge.from);
            TrackNode to = data.topology.getNode(edge.to);
            if (from == null || to == null) return;

            double edgeDist = edgeDistance(edge, from, to);
            double t = Math.max(0.0, Math.min(1.0, current.getTopoT()));
            boolean gap = edge.edgeType == TrackEdge.EdgeType.GAP;
            boolean towardTo;
            if (enteredAt != null) {
                towardTo = enteredAt.equals(edge.from);
            } else if (gap && edgeDist < TrackNode.GAP_MIN_DIST + EPS) {
                towardTo = chooseGapDirection(data, edge, from, to, heading, t, world);
            } else {
                Vec3d direction = gap ? edgeDirection(edge, from, to, world) : sampleTangent(from, to, t);
                if (direction == null && edgeDist >= EPS) return;
                towardTo = direction == null || direction.dotProduct(heading) >= 0;
            }

            double tTarget = towardTo ? 1.0 : 0.0;
            if (edgeDist < EPS) {
                // Zero-length edges do not consume the distance budget.
                if (!zeroVisited.add(edge)) return;
            } else {
                double distToEnd = edgeDist * Math.abs(tTarget - t);
                if (motionDist < distToEnd) {
                    double tDelta = motionDist / edgeDist;
                    double newT = towardTo ? t + tDelta : t - tDelta;
                    advanceOnEdge(current, edge, from, to, newT, towardTo, world, posOut);
                    return;
                }

                motionDist -= distToEnd;
                advanceOnEdge(current, edge, from, to, tTarget, towardTo, world, posOut);
                if (!gap && distToEnd > EPS) {
                    TrackNode entry = towardTo ? from : to;
                    TrackNode exit = towardTo ? to : from;
                    heading = followCurve(heading, sampleTangent(entry, exit, towardTo ? t : 1.0 - t),
                            sampleTangent(entry, exit, 1.0));
                }
            }

            TrackNodeId endNodeId = towardTo ? edge.to : edge.from;
            TrackEdge next = pickNextEdgeFrom(data, edge, endNodeId, heading, world);
            if (next == null) return;

            TrackNode nFrom = data.topology.getNode(next.from);
            TrackNode nTo = data.topology.getNode(next.to);
            if (nFrom == null || nTo == null) return;

            enteredAt = endNodeId;
            boolean nextTowardTo = next.from.equals(enteredAt);
            advanceOnEdge(current, next, nFrom, nTo, nextTowardTo ? 0.0 : 1.0, nextTowardTo, world, posOut);
        }
    }

    private static Vec3d sampleTangent(TrackNode from, TrackNode to, double t) {
        List<VecYPR> points = from.trackSingleGeometrySegment.pointsCache;
        int step = Integer.compare(to.index, from.index);
        if (step == 0 || from.index < 0 || to.index < 0
                || from.index >= points.size() || to.index >= points.size()) return null;

        double index = from.index + (to.index - from.index) * t;
        int sample = step > 0 ? (int) Math.floor(index) : (int) Math.ceil(index);
        if (sample == to.index) sample -= step;
        for (int i = sample; i != to.index; i += step) {
            Vec3d direction = tangent(points.get(i), points.get(i + step));
            if (direction != null) return direction;
        }
        for (int i = sample; i != from.index; i -= step) {
            Vec3d direction = tangent(points.get(i - step), points.get(i));
            if (direction != null) return direction;
        }
        return null;
    }

    private static Vec3d followCurve(Vec3d heading, Vec3d entry, Vec3d exit) {
        if (exit == null) return heading;
        if (entry == null) return exit;

        // Rotate the requested heading by the change in rail tangent, keeping its approach angle.
        double cos = entry.dotProduct(exit);
        if (cos <= -1.0 + EPS) return exit;
        Vec3d axis = entry.crossProduct(exit);
        Vec3d cross = axis.crossProduct(heading);
        return heading.add(cross).add(axis.crossProduct(cross).scale(1.0 / (1.0 + cos)));
    }

    private static boolean chooseGapDirection(WorldData data, TrackEdge edge, TrackNode from, TrackNode to,
                                              Vec3d heading, double t, World world) {
        // Each end can be an exit or, with its tangent reversed, the approach for the other exit.
        Vec3d reverse = heading.scale(-1);
        double forward = gapAlignment(heading, continuationDirection(data, edge, to.id, heading, world),
                continuationDirection(data, edge, from.id, reverse, world));
        double backward = gapAlignment(heading, continuationDirection(data, edge, from.id, heading, world),
                continuationDirection(data, edge, to.id, reverse, world));
        if (forward > backward + EPS) return true;
        if (backward > forward + EPS) return false;
        if (forward == Double.NEGATIVE_INFINITY) {
            Vec3d direction = edgeDirection(edge, from, to, world);
            if (direction != null) return direction.dotProduct(heading) >= 0;
        }
        return t >= 0.5;
    }

    private static double gapAlignment(Vec3d heading, Vec3d exit, Vec3d sourceExit) {
        if (exit == null) return sourceExit == null ? Double.NEGATIVE_INFINITY : -sourceExit.dotProduct(heading);
        if (sourceExit == null) return exit.dotProduct(heading);
        return 0.5 * (exit.dotProduct(heading) - sourceExit.dotProduct(heading));
    }

    private static Vec3d continuationDirection(WorldData data, TrackEdge incoming, TrackNodeId nodeId,
                                                Vec3d heading, World world) {
        // A turnout can have consecutive GAPs between its branch and the outside rail.
        for (int i = 0; i < MAX_ITERATIONS; i++) {
            TrackEdge next = pickNextEdgeFrom(data, incoming, nodeId, heading, world);
            if (next == null) return null;
            TrackNode from = data.topology.getNode(next.from);
            TrackNode to = data.topology.getNode(next.to);
            if (from == null || to == null) return null;
            if (next.edgeType == TrackEdge.EdgeType.NORMAL) return sampleTangent(from, to, 0.0);
            if (edgeDistance(next, from, to) >= TrackNode.GAP_MIN_DIST + EPS) {
                return tangent(from.point, to.point);
            }
            incoming = next;
            nodeId = next.to;
        }
        return null;
    }

    private static void advanceOnEdge(IRPathingData current, TrackEdge edge, TrackNode from, TrackNode to,
                                      double t, boolean towardTo, World world, double[] out) {
        positionAt(edge, from, to, t, world, out);
        double roll = towardTo ? out[3] : -out[3];
        current.advanceTo(edge, t, roll);
        current.advanceTo(new Vec3d(out[0], out[1], out[2]), roll);
    }

    private static double edgeDistance(TrackEdge edge, TrackNode from, TrackNode to) {
        if (edge.edgeType == TrackEdge.EdgeType.GAP) {
            return to.point.distanceTo(from.point);
        }
        return from.trackSingleGeometrySegment.distanceBetweenSamples(from.index, to.index);
    }

    private static void positionAt(TrackEdge edge, TrackNode from, TrackNode to, double t, World world, double[] out) {
        if (edge.edgeType == TrackEdge.EdgeType.GAP) {
            out[0] = from.point.x * (1 - t) + to.point.x * t;
            out[1] = from.point.y * (1 - t) + to.point.y * t;
            out[2] = from.point.z * (1 - t) + to.point.z * t;

            Vec3d gapDir = to.point.subtract(from.point);
            if (gapDir.length() < TrackNode.GAP_MIN_DIST + EPS) {
                gapDir = zeroLengthEdgeDirection(from, to, world);
            }
            double fromRollSign = gapRollSign(from, gapDir, true);
            double toRollSign = gapRollSign(to, gapDir, false);
            double fromRoll = from.point.getRoll() * fromRollSign;
            double toRoll = to.point.getRoll() * toRollSign;
            out[3] = fromRoll * (1 - t) + toRoll * t;
            return;
        }

        List<VecYPR> points = from.trackSingleGeometrySegment.pointsCache;
        int lastIdx = points.size() - 1;
        double actualIdx = from.index + (to.index - from.index) * t;
        int i = (int) Math.floor(actualIdx);
        double frac = actualIdx - i;
        if (i < 0) { i = 0; frac = 0; }
        if (i >= lastIdx) { i = lastIdx; frac = 0; }

        Vec3d offset = segmentOffset(from);
        VecYPR a = points.get(i);
        double rawRoll;
        if (frac < EPS || i >= lastIdx) {
            out[0] = a.x + offset.x;
            out[1] = a.y + offset.y;
            out[2] = a.z + offset.z;
            rawRoll = a.getRoll();
        } else {
            VecYPR b = points.get(i + 1);
            out[0] = a.x + (b.x - a.x) * frac + offset.x;
            out[1] = a.y + (b.y - a.y) * frac + offset.y;
            out[2] = a.z + (b.z - a.z) * frac + offset.z;
            rawRoll = a.getRoll() + (b.getRoll() - a.getRoll()) * frac;
        }

        if (to.index < from.index) {
            rawRoll = -rawRoll;
        }
        out[3] = rawRoll;
    }

    /**
     * GAP 两端的 roll 需要统一成“沿 from -> to 方向行驶”的朝向。
     * 端点的内外关系由 index 0 / last 决定；T 形接点会落在 segment 内部，
     * 此时不能再用端点公式，必须按 gap 方向与该 segment 前进切线的点积决定符号。
     */
    private static double gapRollSign(TrackNode node, Vec3d gapDir, boolean isFrom) {
        List<VecYPR> points = node.trackSingleGeometrySegment.pointsCache;
        int lastIdx = points.size() - 1;
        if (isFrom) {
            if (node.index == 0) return -1;
            if (node.index == lastIdx) return 1;
        } else {
            if (node.index == 0) return 1;
            if (node.index == lastIdx) return -1;
        }

        Vec3d forward = tangent(points.get(node.index - 1), points.get(node.index + 1));
        if (gapDir == null || forward == null) return 1;
        return forward.dotProduct(gapDir) >= 0 ? 1 : -1;
    }

    private static Vec3d edgeDirection(TrackEdge edge, TrackNode from, TrackNode to, World world) {
        if (edge.edgeType == TrackEdge.EdgeType.GAP) {
            Vec3d dir = to.point.subtract(from.point);
            if (dir.length() >= TrackNode.GAP_MIN_DIST + EPS) {
                return dir.normalize();
            }
            // 零长度 GAP 没有弦长。不能用 (0,0,1) 伪造方向，也不能用 absPos 相减：
            // 前者会让 +Z 运动把零边当成完全顺向，后者对同一个方块恒为零向量。
            // 正确来源是端点所在 segment 的相邻采样点。
            return zeroLengthEdgeDirection(from, to, world);
        }

        Vec3d direction = sampleTangent(from, to, 0.0);
        return direction == null ? zeroLengthEdgeDirection(from, to, world) : direction;
    }

    /**
     * 端点重合的边没有弦长，方向取“从节点进入自身 segment”的切线。
     * 普通接缝用 to 端的外向切线（也就是车到达之后的继续方向）；
     * 道岔 tie GAP（hub <-> turnStart）两侧都是 path 起点，必须用弯轨切线，
     * 且 turnStart -> hub 时取反，不能用 hub 的直轨切线代替。
     */
    private static Vec3d zeroLengthEdgeDirection(TrackNode from, TrackNode to, World world) {
        WorldData data = WorldData.get(world);
        if (data != null) {
            TrackTopology.SwitchInfo si = data.topology.getSwitch(from.id);
            if (si == null) si = data.topology.getSwitch(to.id);
            if (si != null) {
                TrackNode turnStart = null;
                if (si.turnStarts().contains(from.id)) {
                    turnStart = from;
                } else if (si.turnStarts().contains(to.id)) {
                    turnStart = to;
                }
                if (turnStart != null) {
                    Vec3d turnDir = tangentAwayFromNode(turnStart, null);
                    if (turnDir != null) {
                        return from.id.equals(turnStart.id) ? turnDir.scale(-1) : turnDir;
                    }
                }
            }
        }

        Vec3d sourceIncoming = tangentAwayFromNode(from, null);
        if (sourceIncoming != null) sourceIncoming = sourceIncoming.scale(-1);

        Vec3d dir = tangentAwayFromNode(to, sourceIncoming);
        if (dir != null) return dir;

        return sourceIncoming;
    }

    /**
     * 从 node 指向自己 segment 内部的单位切线。
     * index 0 用 points[1]-points[0]；index last 用 points[last-1]-points[last]。
     * 内部点有两个方向，preferred 非空时取和它更同向的一侧。
     */
    private static Vec3d tangentAwayFromNode(TrackNode node, Vec3d preferred) {
        if (node == null) return null;
        List<VecYPR> points = node.trackSingleGeometrySegment.pointsCache;
        if (points == null || points.size() < 2) return null;

        int i = node.index;
        if (i < 0 || i >= points.size()) return null;

        if (i == 0) {
            return tangent(points.get(0), points.get(1));
        }
        if (i == points.size() - 1) {
            return tangent(points.get(points.size() - 1), points.get(points.size() - 2));
        }

        Vec3d forward = tangent(points.get(i), points.get(i + 1));
        Vec3d backward = tangent(points.get(i), points.get(i - 1));
        if (forward == null) return backward;
        if (backward == null) return forward;
        if (preferred == null) return forward;
        return forward.dotProduct(preferred) >= backward.dotProduct(preferred) ? forward : backward;
    }

    private static Vec3d tangent(VecYPR from, VecYPR to) {
        Vec3d dir = to.subtract(from).normalize();
        return dir.length() < EPS ? null : dir;
    }

    private static TrackEdge pickNextEdgeFrom(WorldData data, TrackEdge incoming, TrackNodeId endNodeId,
                                              Vec3d motion, World world) {
        TrackTopology.SwitchInfo si = data.topology.getSwitch(endNodeId);
        if (si != null) return pickFromHub(data, incoming, endNodeId, si);

        List<TrackEdge> candidates = data.topology.outgoingEdges(endNodeId);
        if (candidates.isEmpty()) return null;

        TrackEdge best = null;
        TrackNodeId previous = incoming.from.equals(endNodeId) ? incoming.to : incoming.from;
        double bestCos = -1 - EPS;

        for (TrackEdge e : candidates) {
            if (e.to.equals(previous) && e.edgeType == incoming.edgeType) continue;

            TrackNode eFrom = data.topology.getNode(e.from);
            TrackNode eTo = data.topology.getNode(e.to);
            if (eFrom == null || eTo == null) continue;

            // 零长度候选也直接由自身端点切线给出方向，不再递归跳到 inner。
            // 递归会让 A->B 和 B->A 两条零边互相引用，最终掉回 +Z 回退。
            Vec3d dir = edgeDirection(e, eFrom, eTo, world);
            if (dir == null) continue;

            double cos = dir.dotProduct(motion);
            if (cos > bestCos) {
                bestCos = cos;
                best = e;
            }
        }
        return best;
    }

    /*
     * 岔心逻辑：
     *  - 车从分支来（straightEnd 或 turnStart）→ 直接出外部（不判 switchState，车已经在分支上）
     *  - 车从外部 GAP 来 → 按 switchState 选分支
     */
    private static TrackEdge pickFromHub(WorldData data, TrackEdge incoming, TrackNodeId hubId,
                                         TrackTopology.SwitchInfo si) {
        TrackNodeId cameFrom = incoming.to.equals(hubId) ? incoming.from : incoming.to;

        // Connections at interior samples can split the straight branch into shorter edges.
        boolean fromBranch = incoming.edgeType == TrackEdge.EdgeType.NORMAL
                || cameFrom.equals(si.straightEnd()) || si.turnStarts().contains(cameFrom);
        if (fromBranch) {
            return pickExternalFromHub(data, hubId, incoming, si);
        }

        SwitchState state = si.getState(data);
        TrackNodeId target;
        if (state == SwitchState.STRAIGHT || state == SwitchState.NONE) {
            target = si.straightEnd();
        } else {
            int idx = (state == SwitchState.TURN)
                    ? 0
                    : state.ordinal() - SwitchState.TURN.ordinal();
            if (idx < 0 || idx >= si.turnStarts().size()) return null;
            target = si.turnStarts().get(idx);
        }

        List<TrackEdge> cands = data.topology.outgoingEdges(hubId);
        for (TrackEdge e : cands) {
            if (e.equals(incoming)) continue;
            if (e.to.equals(target)) return e;
        }
        return null;
    }

    /* 车从分支来出外部：hub 的 outgoing 里，跳过 NORMAL 和 tie GAP，返回外部 GAP */
    private static TrackEdge pickExternalFromHub(WorldData data, TrackNodeId hubId,
                                                 TrackEdge incoming, TrackTopology.SwitchInfo si) {
        List<TrackEdge> cands = data.topology.outgoingEdges(hubId);
        for (TrackEdge e : cands) {
            if (e.equals(incoming)) continue;
            if (e.edgeType != TrackEdge.EdgeType.GAP) continue;
            if (si.turnStarts().contains(e.to)) continue;
            return e;
        }
        return null;
    }

    public static boolean initAtSample(IRPathingData current, World world, TrackSingleGeometrySegment segment, int index) {
        WorldData data = WorldData.get(world);
        int lastIndex = segment.pointsCache.size() - 1;
        if (data == null || lastIndex <= 0 || index < 0 || index > lastIndex) return false;

        // Every branch has a normal edge from its first sample to its last sample.
        TrackNodeId startId = new TrackNode(segment, 0, world).id;
        TrackNode from = data.topology.getNode(startId);
        if (from == null || from.trackSingleGeometrySegment != segment) return false;
        for (TrackEdge edge : data.topology.outgoingEdges(startId)) {
            if (edge.edgeType != TrackEdge.EdgeType.NORMAL) continue;
            TrackNode to = data.topology.getNode(edge.to);
            if (to != null && to.trackSingleGeometrySegment == segment && to.index == lastIndex) {
                advanceOnEdge(current, edge, from, to, (double) index / lastIndex, true, world, new double[4]);
                return true;
            }
        }
        return false;
    }

    public static boolean initCurrent(IRPathingData current, World world, double gauge) {
        WorldData data = WorldData.get(world);
        if (data == null) return false;

        Vec3d pos = current.getUMCPos();
        double maxRadius = Math.max(gauge * 2, 2);
        double maxRadiusSq = maxRadius * maxRadius;

        int hori = Math.max((int)(gauge * 2), 1);
        int vert = 1;

        Vec3i posBlock = new Vec3i(pos);
        Set<TrackEdge> candidates = new HashSet<>();

        Set<Long> regionsToCheck = new HashSet<>();
        for (int x = -hori; x <= hori; x++) {
            for (int y = -vert; y <= vert; y++) {
                for (int z = -hori; z <= hori; z++) {
                    Vec3i scan = posBlock.add(x, y, z);
                    regionsToCheck.add(TrackRegionUtil.vecToRegion(scan));

                    List<Vec3i> parents = data.getParentsAt(scan);
                    if (parents != null) {
                        for (Vec3i parentAbs : parents) {
                            regionsToCheck.add(TrackRegionUtil.vecToRegion(parentAbs));
                        }
                    }
                }
            }
        }

        for (long r : regionsToCheck) {
            data.topology.collectEdgesInRegion(r, candidates);
        }

        TrackEdge bestEdge = null;
        double bestT = 0;
        double bestDistSq = Double.MAX_VALUE;

        for (TrackEdge edge : candidates) {
            TrackNode from = data.topology.getNode(edge.from);
            TrackNode to = data.topology.getNode(edge.to);
            if (from == null || to == null) continue;

            double t = projectOntoEdge(edge, pos, world);
            if (t < 0) continue;

            double[] out = new double[4];
            positionAt(edge, from, to, t, world, out);
            double ddx = out[0] - pos.x;
            double ddy = out[1] - pos.y;
            double ddz = out[2] - pos.z;
            double d2 = ddx * ddx + ddy * ddy + ddz * ddz;
            if (d2 < bestDistSq) {
                bestDistSq = d2;
                bestEdge = edge;
                bestT = t;
            }
        }

        if (bestEdge == null) return false;
        if (bestDistSq > maxRadiusSq) return false;

        TrackNode from = data.topology.getNode(bestEdge.from);
        TrackNode to = data.topology.getNode(bestEdge.to);
        if (from == null || to == null) return false;

        double[] out = new double[4];
        positionAt(bestEdge, from, to, bestT, world, out);
        current.advanceTo(bestEdge, bestT, out[3]);
        current.advanceTo(new Vec3d(out[0], out[1], out[2]), out[3]);
        return true;
    }

    public static double projectOntoEdge(TrackEdge edge, Vec3d pos, World world) {
        WorldData data = WorldData.get(world);
        if (data == null) return -1;
        TrackNode from = data.topology.getNode(edge.from);
        TrackNode to = data.topology.getNode(edge.to);
        if (from == null || to == null) return -1;

        double maxDist = Math.max(1.0, from.trackSingleGeometrySegment.gauge.value() * 2);
        double maxDistSq = maxDist * maxDist;

        if (edge.edgeType == TrackEdge.EdgeType.GAP) {
            double ay = from.point.y;
            double by = to.point.y;
            double ax = to.point.x - from.point.x;
            double ayy = by - ay;
            double az = to.point.z - from.point.z;
            double abLen2 = ax * ax + ayy * ayy + az * az;
            if (abLen2 < EPS * EPS) {
                // Zero-length GAP: both ends are the same point, so any t is positionally
                // equivalent. Keep the topology if pos is close enough instead of forcing
                // the caller back to initCurrent.
                return from.point.distanceToSquared(pos) <= maxDistSq ? 0 : -1;
            }
            double t = ((pos.x - from.point.x) * ax + (pos.y - ay) * ayy + (pos.z - from.point.z) * az) / abLen2;
            t = Math.max(0, Math.min(1, t));
            double cx = from.point.x + ax * t - pos.x;
            double cy = from.point.y + ayy * t - pos.y;
            double cz = from.point.z + az * t - pos.z;
            if (cx * cx + cy * cy + cz * cz > maxDistSq) return -1;
            return t;
        }

        List<VecYPR> points = from.trackSingleGeometrySegment.pointsCache;
        Vec3d offset = segmentOffset(from);
        int fi = from.index;
        int ti = to.index;
        if (fi == ti) return -1;

        int lastIdx = points.size() - 1;
        int lo = Math.max(0, Math.min(fi, ti));
        int hi = Math.min(lastIdx, Math.max(fi, ti));
        if (lo >= hi) return -1;

        double bestDistSq = Double.MAX_VALUE;
        int bestSeg = -1;
        double bestFrac = 0;

        for (int i = lo; i < hi; i++) {
            VecYPR pa = points.get(i);
            VecYPR pb = points.get(i + 1);
            double ax = pa.x + offset.x, ay = pa.y + offset.y, az = pa.z + offset.z;
            double bx = pb.x + offset.x, by = pb.y + offset.y, bz = pb.z + offset.z;
            double dx = bx - ax, dy = by - ay, dz = bz - az;
            double segLen2 = dx * dx + dy * dy + dz * dz;
            if (segLen2 < EPS) continue;
            double tt = ((pos.x - ax) * dx + (pos.y - ay) * dy + (pos.z - az) * dz) / segLen2;
            if (tt < 0) tt = 0;
            if (tt > 1) tt = 1;
            double cx = ax + dx * tt - pos.x;
            double cy = ay + dy * tt - pos.y;
            double cz = az + dz * tt - pos.z;
            double d2 = cx * cx + cy * cy + cz * cz;
            if (d2 < bestDistSq) {
                bestDistSq = d2;
                bestSeg = i;
                bestFrac = tt;
            }
        }

        if (bestSeg < 0 || bestDistSq > maxDistSq) return -1;

        double actualIdx = bestSeg + bestFrac;
        int denom = ti - fi;
        double t = (actualIdx - fi) / denom;
        if (t < 0) t = 0;
        if (t > 1) t = 1;
        return t;
    }

    public static Vec3d positionOnEdge(TrackEdge edge, double t, World world) {
        WorldData data = WorldData.get(world);
        if (data == null) return Vec3d.ZERO;
        TrackNode from = data.topology.getNode(edge.from);
        TrackNode to = data.topology.getNode(edge.to);
        if (from == null || to == null) return Vec3d.ZERO;
        double[] out = new double[4];
        positionAt(edge, from, to, t, world, out);
        return new Vec3d(out[0], out[1], out[2]);
    }

    private static Vec3d segmentOffset(TrackNode node) {
        return node.point.subtract(node.trackSingleGeometrySegment.pointsCache.get(node.index));
    }
}
