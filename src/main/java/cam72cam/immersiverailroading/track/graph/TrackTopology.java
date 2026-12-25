package cam72cam.immersiverailroading.track.graph;

import cam72cam.immersiverailroading.ImmersiveRailroading;
import cam72cam.immersiverailroading.library.Gauge;
import cam72cam.immersiverailroading.library.SwitchState;
import cam72cam.immersiverailroading.track.VecYPR;
import cam72cam.mod.math.Vec3d;
import cam72cam.mod.math.Vec3i;
import cam72cam.mod.world.World;

import java.util.*;

final class TrackTopology {
    private final WorldData data;
    private final World world;
    private final TrackCircuitData trackCircuits;

    private final Map<TrackNodeId, TrackNode> nodes = new HashMap<>();
    private final Map<TrackNodeId, List<TrackEdge>> outgoing = new HashMap<>();
    private final Set<TrackEdge> edges = new HashSet<>();
    private final Set<TrackEdge> edgeView = Collections.unmodifiableSet(edges);

    private final Map<Long, Set<TrackEdge>> edgesByRegion = new HashMap<>();
    private final Map<TrackNodeId, SwitchInfo> switchByHub = new HashMap<>();

    // Ownership follows the parent track even if a branch origin lies across a region boundary.
    private final Map<Long, Set<TrackNodeId>> nodeIdsByRegion = new HashMap<>();
    private final Map<Long, Set<TrackNodeId>> outgoingByToRegion = new HashMap<>();
    private final Map<Long, Set<TrackNodeId>> switchHubIdsByRegion = new HashMap<>();

    record SwitchInfo(TrackNodeId straightEnd, List<TrackNodeId> turnStarts, Vec3i blockPos) {
        SwitchState getState(WorldData data) {
            TrackMultiGeometrySegment block = data.getTrackBlockEnsured(blockPos);
            return block != null ? block.getSwitchStateEnum() : SwitchState.STRAIGHT;
        }
    }

    TrackTopology(WorldData data, World world, TrackCircuitData trackCircuits) {
        this.data = data;
        this.world = world;
        this.trackCircuits = trackCircuits;
    }

    TrackNode getNode(TrackNodeId id) {
        return nodes.get(id);
    }

    Set<TrackEdge> getEdges() {
        return edgeView;
    }

    boolean containsEdge(TrackEdge edge) {
        return edges.contains(edge);
    }

    List<TrackEdge> outgoingEdges(TrackNodeId node) {
        return outgoing.getOrDefault(node, List.of());
    }

    void collectEdgesInRegion(long region, Set<TrackEdge> result) {
        Set<TrackEdge> covered = edgesByRegion.get(region);
        if (covered != null) result.addAll(covered);
    }

    SwitchInfo getSwitch(TrackNodeId hub) {
        return switchByHub.get(hub);
    }

    void disconnectTrack(Vec3i pos, TrackMultiGeometrySegment block) {
        for (Vec3i neighbor : block.getConnectedMultiPositions()) {
            TrackMultiGeometrySegment other = data.getTrackBlockLoaded(neighbor);
            if (other != null && other.removeConnectedMulti(pos)) {
                data.markRegionDirty(neighbor);
            }
        }
        block.clearConnectedMultiPositions();
        data.markRegionDirty(pos);
    }

    void buildRegion(TrackRegion region) {
        for (TrackMultiGeometrySegment block : region.trackBlocks.values()) {
            buildTrack(block);
        }
    }

    void buildTrack(TrackMultiGeometrySegment block) {
        if (block.type.isSwitch() && block.paths.size() >= 2) {
            buildSwitchTopology(block);
            return;
        }

        for (int pathIndex = 0; pathIndex < block.paths.size(); pathIndex++) {
            Map<Gauge, TrackSingleGeometrySegment> branch = block.paths.get(pathIndex);
            for (Map.Entry<Gauge, TrackSingleGeometrySegment> entry : branch.entrySet()) {
                TrackSingleGeometrySegment single = entry.getValue();
                int lastIdx = single.pointsCache.size() - 1;

                if (lastIdx > 0) {
                    TrackNode startNode = new TrackNode(single, 0, world);
                    addNode(startNode);
                    searchAndAddGap(single, false);

                    TrackNode endNode = new TrackNode(single, lastIdx, world);
                    addNode(endNode);
                    searchAndAddGap(single, true);

                    addEdge(startNode.id, endNode.id, TrackEdge.EdgeType.NORMAL);
                    addEdge(endNode.id, startNode.id, TrackEdge.EdgeType.NORMAL);
                }
            }
        }
    }

    /**
     * 道岔拓扑：
     *   hub ─── NORMAL ─── straightEnd
     *    ⇅ tie GAP
     *  turnStart ── NORMAL ── turnEnd
     *
     * 只有 hub 参与 switchByHub（岔心是唯一需要 switchState 决策的节点）。
     * turnStart 只有两条方向相反的边（turnEnd / hub），普通 cos 处理零歧义。
     * turnStart 不允许外接（不给它调 searchAndAddGap）。
     */
    private void buildSwitchTopology(TrackMultiGeometrySegment block) {
        Map<Gauge, TrackSingleGeometrySegment> straightBranch = block.paths.get(0);
        long siRegion = TrackRegionUtil.vecToRegion(block.getAbsPos());

        for (Map.Entry<Gauge, TrackSingleGeometrySegment> e : straightBranch.entrySet()) {
            Gauge gauge = e.getKey();
            TrackSingleGeometrySegment straight = e.getValue();
            int sLast = straight.pointsCache.size() - 1;
            if (sLast <= 0) continue;

            TrackNode hub = new TrackNode(straight, 0, world);
            TrackNode straightEnd = new TrackNode(straight, sLast, world);
            addNode(hub);
            addNode(straightEnd);

            addEdge(hub.id, straightEnd.id, TrackEdge.EdgeType.NORMAL);
            addEdge(straightEnd.id, hub.id, TrackEdge.EdgeType.NORMAL);

            List<TrackNodeId> turnStarts = new ArrayList<>();

            for (int pathIndex = 1; pathIndex < block.paths.size(); pathIndex++) {
                TrackSingleGeometrySegment turn = block.paths.get(pathIndex).get(gauge);
                if (turn == null) continue;
                int tLast = turn.pointsCache.size() - 1;
                if (tLast <= 0) continue;

                TrackNode turnStart = new TrackNode(turn, 0, world);
                TrackNode turnEnd = new TrackNode(turn, tLast, world);
                addNode(turnStart);
                addNode(turnEnd);

                addEdge(turnStart.id, turnEnd.id, TrackEdge.EdgeType.NORMAL);
                addEdge(turnEnd.id, turnStart.id, TrackEdge.EdgeType.NORMAL);

                // tie GAP：hub ↔ turnStart（道岔切换点）
                addEdge(hub.id, turnStart.id, TrackEdge.EdgeType.GAP);
                addEdge(turnStart.id, hub.id, TrackEdge.EdgeType.GAP);

                turnStarts.add(turnStart.id);

                // turnStart 不外接；只给 turnEnd 向外接
                searchAndAddGap(turn, false);
            }

            switchByHub.put(hub.id, new SwitchInfo(straightEnd.id, turnStarts, block.getAbsPos()));
            switchHubIdsByRegion.computeIfAbsent(siRegion, k -> new HashSet<>()).add(hub.id);

            searchAndAddGap(straight, false);   // straightEnd 外接
            searchAndAddGap(straight, true);    // hub 外接
        }
    }

    private void searchAndAddGap(TrackSingleGeometrySegment single, boolean isNear) {
        int lastIdx = single.pointsCache.size() - 1;
        if (lastIdx <= 0) return;

        TrackNode node = new TrackNode(single, isNear ? 0 : lastIdx, world);
        addNode(node);

        boolean forward = !isNear;
        TrackNode other = node.getConn(world, forward);
        if (other == null && single.switchIdex > 0 && !isNear) {
            other = node.getConn(world, false);
        }

        if (other == null || other.id.equals(node.id)) return;

        addNode(other);
        addEdge(node.id, other.id, TrackEdge.EdgeType.GAP);

        int otherLastIdx = other.trackSingleGeometrySegment.pointsCache.size() - 1;
        if (other.index != 0 && other.index != otherLastIdx) {
            TrackNode otherStartNode = new TrackNode(other.trackSingleGeometrySegment, 0, world);
            TrackNode otherEndNode = new TrackNode(other.trackSingleGeometrySegment, otherLastIdx, world);

            List<VecYPR> otherPoints = other.trackSingleGeometrySegment.pointsCache;
            VecYPR oa = otherPoints.get(other.index);
            VecYPR ob = otherPoints.get(other.index + 1);
            Vec3d localDir = new Vec3d(ob.x - oa.x, ob.y - oa.y, ob.z - oa.z);

            if (localDir.length() < 1e-9) {
                ImmersiveRailroading.error("searchAndAddGap: localDir is zero at other.index=%s, points.size=%s, node=%s, other=%s",
                        other.index, otherPoints.size(), node.id, other.id);
                return;
            }

            // there will be T shape here, offworld pathing will decide which way to go
            addNode(otherStartNode);
            addNode(otherEndNode);
            addEdge(other.id, otherStartNode.id, TrackEdge.EdgeType.NORMAL);
            addEdge(other.id, otherEndNode.id, TrackEdge.EdgeType.NORMAL);
        }
    }

    private void addNode(TrackNode node) {
        if (nodes.putIfAbsent(node.id, node) == null) {
            long r = TrackRegionUtil.vecToRegion(node.trackSingleGeometrySegment.parentAbsPos);
            nodeIdsByRegion.computeIfAbsent(r, k -> new HashSet<>()).add(node.id);
        }
    }

    private void removeNode(TrackNodeId id) {
        TrackNode node = nodes.remove(id);
        if (node != null) {
            long r = TrackRegionUtil.vecToRegion(node.trackSingleGeometrySegment.parentAbsPos);
            Set<TrackNodeId> set = nodeIdsByRegion.get(r);
            if (set != null) {
                set.remove(id);
                if (set.isEmpty()) nodeIdsByRegion.remove(r);
            }
        }
    }

    private void addEdge(TrackNodeId from, TrackNodeId to, TrackEdge.EdgeType type) {
        if (from.equals(to)) return;
        TrackNode fromNode = nodes.get(from);
        TrackNode toNode = nodes.get(to);
        if (fromNode == null || toNode == null) return;

        Vec3i fromParent = fromNode.trackSingleGeometrySegment.parentAbsPos;
        Vec3i toParent = toNode.trackSingleGeometrySegment.parentAbsPos;

        // Refresh persisted neighbor links even if this edge is already indexed.
        if (!fromParent.equals(toParent)) {
            TrackMultiGeometrySegment fromMulti = data.getTrackBlockLoaded(fromParent);
            TrackMultiGeometrySegment toMulti = data.getTrackBlockLoaded(toParent);

            if (fromMulti != null && fromMulti.addConnectedMulti(toParent)) {
                data.markRegionDirty(fromParent);
            }
            if (toMulti != null && toMulti.addConnectedMulti(fromParent)) {
                data.markRegionDirty(toParent);
            }
        }

        TrackEdge edge = new TrackEdge(from, to, type);
        if (!edges.add(edge)) return;
        trackCircuits.indexGap(edge, fromNode, toNode, true);
        outgoing.computeIfAbsent(from, k -> new ArrayList<>()).add(edge);

        long toRegion = TrackRegionUtil.vecToRegion(toNode.trackSingleGeometrySegment.parentAbsPos);
        outgoingByToRegion.computeIfAbsent(toRegion, k -> new HashSet<>()).add(from);

        TrackSingleGeometrySegment fromSeg = fromNode.trackSingleGeometrySegment;
        edge.coveringRegions.add(TrackRegionUtil.vecToRegion(fromSeg.absPos));
        edge.coveringRegions.add(TrackRegionUtil.vecToRegion(fromSeg.parentAbsPos));

        if (type == TrackEdge.EdgeType.GAP) {
            TrackSingleGeometrySegment toSeg = toNode.trackSingleGeometrySegment;
            edge.coveringRegions.add(TrackRegionUtil.vecToRegion(toSeg.absPos));
            edge.coveringRegions.add(TrackRegionUtil.vecToRegion(toSeg.parentAbsPos));

            Vec3d fp = new Vec3d(fromNode.point.x, fromNode.point.y, fromNode.point.z);
            Vec3d tp = new Vec3d(toNode.point.x,   toNode.point.y,   toNode.point.z);
            double len = fp.distanceTo(tp);
            int steps = Math.max(1, (int) Math.ceil(len / 8.0));
            for (int i = 0; i <= steps; i++) {
                double t = (double) i / steps;
                Vec3i sample = new Vec3i(
                        fp.x + (tp.x - fp.x) * t,
                        fp.y + (tp.y - fp.y) * t,
                        fp.z + (tp.z - fp.z) * t
                );
                edge.coveringRegions.add(TrackRegionUtil.vecToRegion(sample));
            }
        }

        for (long r : edge.coveringRegions) {
            edgesByRegion.computeIfAbsent(r, k -> new HashSet<>()).add(edge);
        }
    }

    private void removeEdge(TrackEdge edge) {
        if (!edges.remove(edge)) return;

        List<TrackEdge> fromList = outgoing.get(edge.from);
        if (fromList != null) fromList.remove(edge);

        TrackNode fromNode = nodes.get(edge.from);
        TrackNode toNode = nodes.get(edge.to);
        if (fromNode != null && toNode != null) trackCircuits.indexGap(edge, fromNode, toNode, false);
        if (toNode != null) {
            long toRegion = TrackRegionUtil.vecToRegion(toNode.trackSingleGeometrySegment.parentAbsPos);
            Set<TrackNodeId> set = outgoingByToRegion.get(toRegion);
            if (set != null) {
                boolean stillHas = false;
                if (fromList != null) {
                    for (TrackEdge e : fromList) {
                        TrackNode eTo = nodes.get(e.to);
                        if (eTo == null) continue;
                        if (TrackRegionUtil.vecToRegion(eTo.trackSingleGeometrySegment.parentAbsPos) == toRegion) {
                            stillHas = true;
                            break;
                        }
                    }
                }
                if (!stillHas) {
                    set.remove(edge.from);
                    if (set.isEmpty()) outgoingByToRegion.remove(toRegion);
                }
            }
        }

        for (long r : edge.coveringRegions) {
            Set<TrackEdge> set = edgesByRegion.get(r);
            if (set != null) set.remove(edge);
        }
        edge.coveringRegions.clear();
    }

    private void removeSwitchesInRegion(long regionId, Vec3i relBlockPos) {
        Set<TrackNodeId> hubIds = switchHubIdsByRegion.get(regionId);
        if (hubIds == null) return;

        for (Iterator<TrackNodeId> iterator = hubIds.iterator(); iterator.hasNext(); ) {
            TrackNodeId hubId = iterator.next();
            SwitchInfo info = switchByHub.get(hubId);
            if (info == null || relBlockPos == null || TrackRegionUtil.toRegionBlockPos(info.blockPos()).equals(relBlockPos)) {
                iterator.remove();
                switchByHub.remove(hubId);
            }
        }

        if (hubIds.isEmpty()) switchHubIdsByRegion.remove(regionId);
    }

    void removeTrack(long regionId, Vec3i relBlockPos) {
        Set<TrackNodeId> regionNodes = nodeIdsByRegion.get(regionId);
        if (regionNodes == null) return;

        Set<TrackNodeId> affected = new HashSet<>();
        for (TrackNodeId id : regionNodes) {
            TrackNode node = nodes.get(id);
            if (node == null) continue;
            Vec3i parentAbs = node.trackSingleGeometrySegment.parentAbsPos;
            if (TrackRegionUtil.toRegionBlockPos(parentAbs).equals(relBlockPos)) {
                affected.add(id);
            }
        }
        if (affected.isEmpty()) return;
        removeNodes(regionId, affected, relBlockPos);
    }

    void clearRegion(long regionId) {
        Set<TrackNodeId> regionNodes = nodeIdsByRegion.get(regionId);
        if (regionNodes == null || regionNodes.isEmpty()) return;
        removeNodes(regionId, new HashSet<>(regionNodes), null);
    }

    private void removeNodes(long regionId, Set<TrackNodeId> affected, Vec3i relBlockPos) {
        Set<TrackEdge> toRemove = new HashSet<>();
        for (TrackNodeId id : affected) {
            List<TrackEdge> out = outgoing.get(id);
            if (out != null) toRemove.addAll(out);
        }

        Set<TrackNodeId> fromIds = outgoingByToRegion.get(regionId);
        if (fromIds != null) {
            for (TrackNodeId fromId : fromIds) {
                List<TrackEdge> list = outgoing.get(fromId);
                if (list == null) continue;
                for (TrackEdge e : list) {
                    if (affected.contains(e.to)) toRemove.add(e);
                }
            }
        }

        removeSwitchesInRegion(regionId, relBlockPos);

        for (TrackEdge e : toRemove) removeEdge(e);

        for (TrackNodeId id : affected) {
            removeNode(id);
            outgoing.remove(id);
        }
    }

    void restoreRegion(TrackRegion region) {
        buildRegion(region);
        researchCrossRegionNeighbors(region);
    }

    private void researchCrossRegionNeighbors(TrackRegion region) {
        Set<TrackMultiGeometrySegment> neighbors = new LinkedHashSet<>();
        for (TrackMultiGeometrySegment block : region.trackBlocks.values()) {
            for (Vec3i neighborPos : block.getConnectedMultiPositions()) {
                if (TrackRegionUtil.vecToRegion(neighborPos) == region.regionPos) continue;
                TrackMultiGeometrySegment neighbor = data.getTrackBlockLoaded(neighborPos);
                if (neighbor != null) neighbors.add(neighbor);
            }
        }
        researchBlocks(neighbors);
    }

    private void researchBlocks(Collection<TrackMultiGeometrySegment> blocks) {
        for (TrackMultiGeometrySegment block : blocks) {
            if (block.type.isSwitch() && block.paths.size() >= 2) {
                for (TrackSingleGeometrySegment straight : block.paths.get(0).values()) {
                    if (straight.pointsCache.size() <= 1) continue;
                    searchAndAddGap(straight, true);
                    searchAndAddGap(straight, false);
                }
                for (int pi = 1; pi < block.paths.size(); pi++) {
                    for (TrackSingleGeometrySegment turn : block.paths.get(pi).values()) {
                        if (turn.pointsCache.size() <= 1) continue;
                        searchAndAddGap(turn, false);
                    }
                }
            } else {
                for (Map<Gauge, TrackSingleGeometrySegment> branch : block.paths) {
                    for (TrackSingleGeometrySegment single : branch.values()) {
                        if (single.pointsCache.size() <= 1) continue;
                        searchAndAddGap(single, true);
                        searchAndAddGap(single, false);
                    }
                }
            }
        }
    }

    // neighbor connection
    void researchNeighbors(Vec3i newAbsPos) {
        TrackMultiGeometrySegment newBlock = data.getTrackBlockLoaded(newAbsPos);
        if (newBlock == null) return;
        if (newBlock.paths.isEmpty()) return;

        double gaugeScale = newBlock.paths.get(0).values().iterator().next().gauge.scale();// well just use the first yet...
        int hori = Math.max((int) (gaugeScale * 2), 1);
        int vert = 1;

        Set<TrackMultiGeometrySegment> nearbyBlocks = new LinkedHashSet<>();
        Set<Vec3i> scanned = new HashSet<>();

        for (Vec3i rel : newBlock.getPositionsCache()) {
            Vec3i coverAbs = newAbsPos.add(rel);
            for (int x = -hori; x <= hori; x++) {
                for (int y = -vert; y <= vert; y++) {
                    for (int z = -hori; z <= hori; z++) {
                        Vec3i scan = coverAbs.add(x, y, z);
                        if (!scanned.add(scan)) continue;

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
        }

        researchBlocks(nearbyBlocks);
    }

}
