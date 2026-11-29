package cam72cam.immersiverailroading.entity.physics.chrono;

import cam72cam.immersiverailroading.Config;
import cam72cam.mod.net.Packet;
import cam72cam.mod.net.PacketDirection;
import cam72cam.mod.serialization.TagField;
import cam72cam.mod.world.World;

import java.util.HashMap;
import java.util.Map;

public class ServerChronoState extends Packet implements ChronoState {
    private static final long[] TICK_LAG_THRESHOLDS_NANOS = {
            150_000_000L,
            250_000_000L,
            300_000_000L
    };
    private static final int[] TICK_LAG_FUTURE_TICKS = {30, 50, 60};
    private static final long TICK_LAG_BOOST_NANOS = 5_000_000_000L;

    private final static Map<World, ServerChronoState> states = new HashMap<>();
    private final static Map<World, Long> lastTickNanos = new HashMap<>();
    private final static Map<World, Integer> boostTicks = new HashMap<>();
    private final static Map<World, Long> boostUntilNanos = new HashMap<>();

    @TagField
    protected World world;
    // int -> two years of ticks, good enough
    @TagField
    protected int tickID;
    @TagField
    protected double ticksPerSecond;

    private ServerChronoState() {
        // only used by networking layer
    }

    private ServerChronoState(World world) {
        this.world = world;
        this.tickID = 0;
        this.ticksPerSecond = 20;
    }

    private void tick() {
        long now = System.nanoTime();
        Long lastTick = lastTickNanos.put(world, now);
        if (lastTick != null && now - lastTick >= TICK_LAG_THRESHOLDS_NANOS[0]) {
            long tickGap = now - lastTick;
            int requestedTicks = TICK_LAG_FUTURE_TICKS[0];
            for (int i = TICK_LAG_THRESHOLDS_NANOS.length - 1; i > 0; i--) {
                if (tickGap >= TICK_LAG_THRESHOLDS_NANOS[i]) {
                    requestedTicks = TICK_LAG_FUTURE_TICKS[i];
                    break;
                }
            }
            boostTicks.put(world, Math.max(boostTicks.getOrDefault(world, 0), requestedTicks));
            boostUntilNanos.put(world, now + TICK_LAG_BOOST_NANOS);
        }

        tickID += 1;
        ticksPerSecond = world.getTPS(20);
        if (tickID % 5 == 0) {
            sendToAll();
        }
    }

    @Override
    protected void handle() {
        ClientChronoState.updated(this);
    }

    @Override
    public double getTickID() {
        return tickID;
    }

    @Override
    public double getTickSkew() {
        return 1;
    }

    public int getServerTickID() {
        return tickID;
    }

    public static int getPhysicsFutureTicks(World world) {
        int configured = Config.ConfigDebug.physicsFutureTicks;
        Long boostUntil = boostUntilNanos.get(world);
        Integer boosted = boostTicks.get(world);
        if (boostUntil == null || boosted == null) {
            return configured;
        }
        if (System.nanoTime() < boostUntil) {
            int effective = Math.max(configured, boosted);
            System.out.println("improved FUTURE TICKS: " + effective);
            return effective;
        }
        boostTicks.remove(world);
        boostUntilNanos.remove(world);
        return configured;
    }

    public static ServerChronoState getState(World world) {
        return states.computeIfAbsent(world, ServerChronoState::new);
    }

    static {
        World.onTick(w -> {
            ServerChronoState state = getState(w);
            if (state != null) {
                state.tick();
            }
        });
    }

    public static void register() {
        register(ServerChronoState::new, PacketDirection.ServerToClient);
    }
}
