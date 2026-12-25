package cam72cam.immersiverailroading.track.graph;

import cam72cam.immersiverailroading.Config;
import cam72cam.immersiverailroading.net.offline.TrackRegionDeltaPacket;
import cam72cam.immersiverailroading.net.offline.TrackRegionDeltaPacket.DeltaOp;
import cam72cam.immersiverailroading.net.offline.TrackRegionPacket;
import cam72cam.mod.entity.Player;
import cam72cam.mod.math.Vec3i;
import cam72cam.mod.net.Packet;
import cam72cam.mod.world.World;

import java.util.*;
import java.util.function.Supplier;

final class TrackRegionSync {
    private static final int TRACKING_RADIUS = 256;

    private final WorldData data;
    private final World world;
    private final Map<Player, Set<Long>> sentRegionsByPlayer = new HashMap<>();
    private final Map<Player, Map<Long, Long>> mapRegionsByPlayer = new HashMap<>();
    private final Map<Long, Map<Vec3i, DeltaOp>> pendingDeltas = new HashMap<>();
    private final Set<Long> pendingFullSync = new HashSet<>();

    TrackRegionSync(WorldData data, World world) {
        this.data = data;
        this.world = world;
    }

    void updateMapView(Player player, List<Long> requestedRegions) {
        if (requestedRegions == null || requestedRegions.isEmpty()) {
            mapRegionsByPlayer.remove(player);
            return;
        }

        long currentTick = world.getTicks();
        Map<Long, Long> mapRegions = mapRegionsByPlayer.computeIfAbsent(player, ignored -> new HashMap<>());
        long expiresAt = currentTick + Config.ConfigRegion.unloadDelayTicks;
        for (long id : requestedRegions) mapRegions.put(id, expiresAt);
        mapRegions.values().removeIf(expiration -> expiration < currentTick);
    }

    Set<Long> activeMapRegions(Player player) {
        Map<Long, Long> mapRegions = mapRegionsByPlayer.get(player);
        if (mapRegions == null) return Set.of();

        long currentTick = world.getTicks();
        mapRegions.values().removeIf(expiration -> expiration < currentTick);
        if (mapRegions.isEmpty()) {
            mapRegionsByPlayer.remove(player);
            return Set.of();
        }
        return mapRegions.keySet();
    }

    void updateSubscriptions(List<Player> players) {
        sentRegionsByPlayer.keySet().retainAll(players);
        mapRegionsByPlayer.keySet().retainAll(players);

        for (Player player : players) {
            Set<Long> sent = sentRegionsByPlayer.computeIfAbsent(player, ignored -> new HashSet<>());
            Set<Long> mapRegions = activeMapRegions(player);
            Set<Long> wanted = TrackRegionUtil.regionsInRadius(player.getPosition(), TRACKING_RADIUS);
            wanted.addAll(mapRegions);

            for (Iterator<Long> iterator = sent.iterator(); iterator.hasNext(); ) {
                long id = iterator.next();
                if (!wanted.contains(id)) {
                    iterator.remove();
                    new TrackRegionPacket(world, id, null).sendToPlayer(player);
                }
            }

            for (long id : wanted) {
                TrackRegion region = data.getRegions().get(id);
                if (region == null && mapRegions.contains(id)) {
                    data.ensureRegionLoaded(id);
                    region = data.getRegions().get(id);
                }

                if (region == null) {
                    if (sent.remove(id)) new TrackRegionPacket(world, id, null).sendToPlayer(player);
                } else if (sent.add(id)) {
                    new TrackRegionPacket(world, id, region).sendToPlayer(player);
                }
            }
        }
    }

    void queueDelta(long regionId, DeltaOp op) {
        synchronized (pendingDeltas) {
            pendingDeltas.computeIfAbsent(regionId, ignored -> new HashMap<>()).put(op.regionBlockPos(), op);
        }
    }

    void requestFullSync(long regionId) {
        synchronized (pendingFullSync) {
            pendingFullSync.add(regionId);
        }
    }

    void discardPending(long regionId) {
        synchronized (pendingDeltas) {
            pendingDeltas.remove(regionId);
        }
        synchronized (pendingFullSync) {
            pendingFullSync.remove(regionId);
        }
    }

    void flushUpdates() {
        flushDeltas();
        flushFullSyncRequests();
    }

    private void flushDeltas() {
        Map<Long, Map<Vec3i, DeltaOp>> snapshot;
        synchronized (pendingDeltas) {
            if (pendingDeltas.isEmpty()) return;
            snapshot = new HashMap<>(pendingDeltas);
            pendingDeltas.clear();
        }

        for (Map.Entry<Long, Map<Vec3i, DeltaOp>> entry : snapshot.entrySet()) {
            long id = entry.getKey();
            if (!data.hasRegion(id) || entry.getValue().isEmpty()) continue;
            sendToSubscribers(id, () -> new TrackRegionDeltaPacket(world, id, new ArrayList<>(entry.getValue().values())));
        }
    }

    private void flushFullSyncRequests() {
        Set<Long> requested;
        synchronized (pendingFullSync) {
            if (pendingFullSync.isEmpty()) return;
            requested = new HashSet<>(pendingFullSync);
            pendingFullSync.clear();
        }

        for (long id : requested) {
            TrackRegion region = data.getRegions().get(id);
            if (region != null) sendToSubscribers(id, () -> new TrackRegionPacket(world, id, region));
        }
    }

    private void sendToSubscribers(long regionId, Supplier<? extends Packet> createPacket) {
        Packet packet = null;
        for (Map.Entry<Player, Set<Long>> entry : sentRegionsByPlayer.entrySet()) {
            if (!entry.getValue().contains(regionId)) continue;
            if (packet == null) packet = createPacket.get();
            packet.sendToPlayer(entry.getKey());
        }
    }
}
