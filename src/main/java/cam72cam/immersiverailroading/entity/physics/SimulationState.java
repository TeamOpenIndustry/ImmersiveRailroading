package cam72cam.immersiverailroading.entity.physics;

import cam72cam.immersiverailroading.Config;
import cam72cam.immersiverailroading.ImmersiveRailroading;
import cam72cam.immersiverailroading.entity.EntityCoupleableRollingStock;
import cam72cam.immersiverailroading.entity.Locomotive;
import cam72cam.immersiverailroading.entity.Tender;
import cam72cam.immersiverailroading.entity.physics.chrono.ServerChronoState;
import cam72cam.immersiverailroading.library.Gauge;
import cam72cam.immersiverailroading.library.PhysicalMaterials;
import cam72cam.immersiverailroading.library.TrackItems;
import cam72cam.immersiverailroading.physics.MovementTrack;
import cam72cam.immersiverailroading.physics.TickPos;
import cam72cam.immersiverailroading.thirdparty.trackapi.ITrack;
import cam72cam.immersiverailroading.tile.TileRailBase;
import cam72cam.immersiverailroading.track.graph.OffWorldMovementTrack;
import cam72cam.immersiverailroading.track.graph.TrackEdge;
import cam72cam.immersiverailroading.util.BlockUtil;
import cam72cam.immersiverailroading.thirdparty.trackapi.IRPathingData;
import cam72cam.immersiverailroading.util.Speed;
import cam72cam.immersiverailroading.util.VecUtil;
import cam72cam.mod.entity.boundingbox.IBoundingBox;
import cam72cam.mod.math.Vec3d;
import cam72cam.mod.math.Vec3i;
import cam72cam.mod.util.DegreeFuncs;
import cam72cam.mod.util.FastMath;
import cam72cam.mod.world.World;

import java.util.*;
import java.util.function.Function;

public class SimulationState {
    public int tickID;

    public Vec3d position;
    public double velocity;
    public float yaw;
    public float pitch;
    public float roll;
    public IBoundingBox bounds;

    public float yawFront;
    public float yawRear;
    public float rollFront;
    public float rollRear;

    public Vec3d couplerPositionFront;
    public Vec3d couplerPositionRear;
    public UUID interactingFront;
    public UUID interactingRear;

    public TrackEdge lastFrontEdge;
    public double lastFrontT;
    public TrackEdge lastRearEdge;
    public double lastRearT;

    public float brakePressure;

    public Vec3d recalculatedAt;
    public List<Vec3i> collidingBlocks;
    public List<Vec3i> trackToUpdate;
    public List<Vec3i> interferingBlocks;
    public float interferingResistance;
    public List<Vec3i> blocksToBreak;

    public double directResistance;

    public Configuration config;
    public boolean dirty = true;
    public boolean atRest = true;
    public double collided;
    public boolean sliding;
    public boolean frontPushing;
    public boolean frontPulling;
    public boolean rearPushing;
    public boolean rearPulling;
    public Consist consist;
    public float slackFrontPercent;
    public float slackRearPercent;

    // True when this state was seeded from a persisted TickPos entry instead of the entity.
    private boolean usedTickPos;
    // Tick of the TickPos used to seed this state (-1 when unused).
    private int tickPosTickID = -1;

    /*
     * Session tick reference, shared by every stock in a world.
     *
     * ServerChronoState.getServerTickID() is an in-memory counter that restarts at 0 with every
     * server start, while the TickPos entries persisted in entity NBT keep the previous session's
     * numbering.  After a reload the saved timeline therefore looks like it is thousands of ticks
     * "in the future" and findTickPos() has no sample at or before the current tick.  Cars that
     * stream back in at different ticks all land on the same fallback sample, so a car that
     * appears five ticks after the rest starts five ticks behind it and the couplers stretch.
     * Rebasing every stock onto the current timeline once fixes the formation regardless of when
     * each car is loaded.
     */
    private static final Map<World, Integer> SESSION_START = new WeakHashMap<>();
    private static final Map<World, Integer> TICK_OFFSET = new WeakHashMap<>();
    private static final Map<World, Set<UUID>> REBASED_STOCK = new WeakHashMap<>();
    // A timeline within this many ticks of the current session id is already ours.
    private static final int SESSION_TOLERANCE_TICKS = 64;

    static void noteSessionStart(World world, int startTickID) {
        if (world == null || world.isClient) {
            return;
        }
        synchronized (SESSION_START) {
            SESSION_START.putIfAbsent(world, startTickID);
        }
    }

    /*
     * Move this stock's persisted TickPos timeline onto the current session's tick numbering.
     * The offset is derived once per world and shared by every stock, so cars that load at
     * different times keep their relative formation.
     */
    private static void rebaseToSession(EntityCoupleableRollingStock stock, int tickID) {
        World world = stock.getWorld();
        if (world == null || world.isClient) {
            return;
        }

        Integer sessionStart;
        Set<UUID> rebased;
        synchronized (SESSION_START) {
            sessionStart = SESSION_START.get(world);
            rebased = REBASED_STOCK.computeIfAbsent(world, k -> new HashSet<>());
        }
        if (sessionStart == null || rebased.contains(stock.getUUID())) {
            return;
        }

        int newest = Integer.MIN_VALUE;
        for (TickPos tickPos : stock.positions) {
            if (tickPos != null) {
                newest = Math.max(newest, tickPos.tickID);
            }
        }
        if (newest == Integer.MIN_VALUE) {
            // Nothing persisted yet, look again once the stock has been simulated.
            return;
        }
        if (Math.abs(newest - tickID) <= SESSION_TOLERANCE_TICKS) {
            rebased.add(stock.getUUID());
            return;
        }

        int offset;
        boolean firstRebase = false;
        synchronized (SESSION_START) {
            Integer known = TICK_OFFSET.get(world);
            if (known == null) {
                known = sessionStart - newest;
                TICK_OFFSET.put(world, known);
                firstRebase = true;
            }
            offset = known;
        }
        rebased.add(stock.getUUID());
        if (offset != 0) {
            for (TickPos tickPos : stock.positions) {
                if (tickPos != null) {
                    tickPos.tickID += offset;
                }
            }
        }
        if (firstRebase) {
            ImmersiveRailroading.info("Rebased persisted stock timeline by %s ticks (sessionStart=%s, newest=%s)",
                    offset, sessionStart, newest);
        }
    }

    public static class Configuration {
        public UUID id;
        public Gauge gauge;
        public World world;
        public boolean offline;
        private final boolean blockInteractions;

        public double width;
        public double length;
        public double height;
        public Function<SimulationState, IBoundingBox> bounds;

        public float offsetFront;
        public float offsetRear;

        public boolean couplerEngagedFront;
        public boolean couplerEngagedRear;
        public double couplerDistanceFront;
        public double couplerDistanceRear;
        public double couplerSlackFront;
        public double couplerSlackRear;

        public double massKg;

        public double maximumAdhesionNewtons;
        public double designAdhesionNewtons;
        public double rollingResistanceCoefficient;
        private final Function<List<Vec3i>, Double> directResistanceNewtons;

        private double tractiveEffortFactors;
        private Function<Speed, Double> tractiveEffortNewtons;

        public Double desiredBrakePressure;
        public double independentBrakePosition;

        public boolean hasPressureBrake;

        public Configuration(EntityCoupleableRollingStock stock) {
            id = stock.getUUID();
            gauge = stock.gauge;
            world = stock.getWorld();

            width = stock.getDefinition().getWidth(gauge);
            length = stock.getDefinition().getLength(gauge);
            height = stock.getDefinition().getHeight(gauge);
            double pitchOffset = (Math.abs(Math.sin(Math.toRadians(stock.getRotationPitch())) * length));
            bounds = s -> stock.getDefinition().getBounds(s.yaw, gauge)
                    .offset(s.position.add(0, -(s.position.y - Math.floor(s.position.y)) - pitchOffset, 0))
                    .contract(new Vec3d(0, 0, 0.5 * gauge.scale()));

            offsetFront = stock.getDefinition().getBogeyFront(gauge);
            offsetRear = stock.getDefinition().getBogeyRear(gauge);

            couplerEngagedFront = stock.isCouplerEngaged(EntityCoupleableRollingStock.CouplerType.FRONT);
            couplerEngagedRear = stock.isCouplerEngaged(EntityCoupleableRollingStock.CouplerType.BACK);
            couplerDistanceFront = stock.getDefinition().getCouplerPosition(EntityCoupleableRollingStock.CouplerType.FRONT, gauge);
            couplerDistanceRear = -stock.getDefinition().getCouplerPosition(EntityCoupleableRollingStock.CouplerType.BACK, gauge);
            couplerSlackFront = stock.getDefinition().getCouplerSlack(EntityCoupleableRollingStock.CouplerType.FRONT, gauge);
            couplerSlackRear = stock.getDefinition().getCouplerSlack(EntityCoupleableRollingStock.CouplerType.BACK, gauge);

            this.massKg = stock.getWeight();
            double designMassKg = !Config.ConfigBalance.FuelRequired && (stock instanceof Locomotive || stock instanceof Tender) ? massKg : stock.getMaxWeight();

            if (stock instanceof Locomotive) {
                Locomotive locomotive = (Locomotive) stock;
                tractiveEffortNewtons = locomotive::getTractiveEffortNewtons;
                tractiveEffortFactors = locomotive.getThrottle() + (locomotive.getReverser() * 10);
                desiredBrakePressure = (double)locomotive.getTrainBrake();
            } else {
                tractiveEffortNewtons = speed -> 0d;
                tractiveEffortFactors = 0;
                desiredBrakePressure = null;
            }

            double staticFriction = PhysicalMaterials.STEEL.staticFriction(PhysicalMaterials.STEEL);
            this.maximumAdhesionNewtons = massKg * staticFriction * 9.8 * stock.getBrakeAdhesionEfficiency();
            this.designAdhesionNewtons = designMassKg * staticFriction * 9.8 * stock.getBrakeSystemEfficiency();
            this.independentBrakePosition = stock.getIndependentBrake();
            this.directResistanceNewtons = stock::getDirectFrictionNewtons;
            this.hasPressureBrake = stock.getDefinition().hasPressureBrake();

            this.rollingResistanceCoefficient = stock.getDefinition().rollingResistanceCoefficient;

            this.offline = !stock.isAddedToChunk();
            this.blockInteractions = !offline || Config.ConfigDebug.offlineVehicleLoadChunks;
        }

        @Override
        public boolean equals(Object o) {
            if (o instanceof Configuration) {
                Configuration other = (Configuration) o;
                return couplerEngagedFront == other.couplerEngagedFront &&
                        couplerEngagedRear == other.couplerEngagedRear &&
                        Math.abs(tractiveEffortFactors - other.tractiveEffortFactors) < 0.01 &&
                        Math.abs(massKg - other.massKg)/massKg < 0.01 &&
                        (desiredBrakePressure == null || Math.abs(desiredBrakePressure - other.desiredBrakePressure) < 0.001) &&
                        Math.abs(independentBrakePosition - other.independentBrakePosition) < 0.01;
            }
            return false;
        }

        public double tractiveEffortNewtons(Speed speed) {
            return this.tractiveEffortNewtons.apply(speed);
        }
    }

    private static TickPos findTickPos(EntityCoupleableRollingStock stock, int tickID) {
        TickPos best = null;
        TickPos nearestFuture = null;
        for (TickPos tickPos : stock.positions) {
            if (tickPos == null || tickPos.position == null) {
                continue;
            }
            if (tickPos.tickID == tickID) {
                return tickPos;
            }
            if (tickPos.tickID < tickID && (best == null || tickPos.tickID > best.tickID)) {
                best = tickPos;
            }
            if (tickPos.tickID > tickID && (nearestFuture == null || tickPos.tickID < nearestFuture.tickID)) {
                nearestFuture = tickPos;
            }
        }
        if (best != null) {
            return best;
        }
        /*
         * The persisted timeline can be entirely in the future right after a load, when the
         * session clock restarted below it.  The nearest future sample is still the authoritative
         * body position and every car of the consist uses the same timeline, so their relative
         * formation is exact.  Falling back to stock.getPosition() here would rebuild cars from
         * stale/last-frame bodies and tear the train apart.
         */
        if (nearestFuture != null) {
            return nearestFuture;
        }
        return stock.getTickPos();
    }

    // Upper bound on how far a rebuilt state is marched in one go.
    private static final int MAX_ADVANCE_TICKS = 40;

    /*
     * Build a state for an arbitrary tick.
     *
     * The transient states list is lost whenever the carrier entity is re-created (1.21 does
     * that on every chunk unload/reload), but the positions list is serialized.  When the
     * requested tick is newer than the newest persisted position, march that position forward
     * with the normal 1D solver instead of trusting the entity's stale NBT position.
     */
    static SimulationState forTick(EntityCoupleableRollingStock stock, int tickID) {
        SimulationState state = new SimulationState(stock, tickID);
        int fromTick = state.tickPosTickID;
        if (state.usedTickPos && fromTick >= 0 && fromTick < tickID) {
            int advance = Math.min(tickID - fromTick, MAX_ADVANCE_TICKS);
            List<Vec3i> broken = new ArrayList<>();
            for (int i = 0; i < advance; i++) {
                state = state.next(state.velocity, broken);
                broken.clear();
            }
            state.dirty = true;
            state.tickPosTickID = fromTick;
        }
        state.tickID = tickID;
        return state;
    }

    public SimulationState(EntityCoupleableRollingStock stock) {
        this(stock, ServerChronoState.getState(stock.getWorld()).getServerTickID());
    }

    public SimulationState(EntityCoupleableRollingStock stock, int tickID) {
        this.tickID = tickID;

        /*
         * 1.21 destroys and recreates the MC side of a stock entity when its chunk is reloaded.
         * At that point stock.getPosition() is the stale NBT position (or 0,0,0 for a freshly
         * constructed entity), while the IR TickPos list is current and travels with the entity
         * NBT.  Rebuilding a physics state at 0,0,0 makes the 1D consist simulation think the
         * car is hundreds of blocks away, which tears the train apart.  Prefer TickPos.
         */
        rebaseToSession(stock, tickID);
        TickPos tickPos = findTickPos(stock, tickID);
        this.usedTickPos = tickPos != null && tickPos.position != null;
        this.tickPosTickID = this.usedTickPos ? tickPos.tickID : -1;

        position = this.usedTickPos ? tickPos.position : stock.getPosition();
        velocity = this.usedTickPos && tickPos.speed != null
                ? tickPos.speed.minecraft()
                : stock.getVelocity().length() *
                        (DegreeFuncs.delta(VecUtil.toWrongYaw(stock.getVelocity()), stock.getRotationYaw()) < 90 ? 1 : -1);
        yaw = this.usedTickPos ? tickPos.rotationYaw : stock.getRotationYaw();
        pitch = this.usedTickPos ? tickPos.rotationPitch : stock.getRotationPitch();
        roll = this.usedTickPos ? tickPos.rotationRoll : stock.getRotationRoll();

        interactingFront = stock.getCoupledUUID(EntityCoupleableRollingStock.CouplerType.FRONT);
        interactingRear = stock.getCoupledUUID(EntityCoupleableRollingStock.CouplerType.BACK);

        brakePressure = stock.getBrakePressure();

        config = new Configuration(stock);

        this.lastFrontEdge = stock.lastFrontEdge;
        this.lastFrontT = stock.lastFrontT;
        this.lastRearEdge = stock.lastRearEdge;
        this.lastRearT = stock.lastRearT;

        bounds = config.bounds.apply(this);

        yawFront = this.usedTickPos ? tickPos.frontYaw : stock.getFrontYaw();
        yawRear = this.usedTickPos ? tickPos.rearYaw : stock.getRearYaw();
        rollFront = this.usedTickPos && tickPos.frontRoll != null ? tickPos.frontRoll : stock.getFrontRoll();
        rollRear = this.usedTickPos && tickPos.rearRoll != null ? tickPos.rearRoll : stock.getRearRoll();

        recalculatedAt = position;

        calculateCouplerPositions();

        calculateBlockCollisions(Collections.emptyList());
        blocksToBreak = Collections.emptyList();

        consist = stock.consist;

        dirty = stock.newlyPlaced;
    }

    private SimulationState(SimulationState prev) {
        this.tickID = prev.tickID + 1;
        this.position = prev.position;
        this.velocity = prev.velocity;
        this.yaw = prev.yaw;
        this.pitch = prev.pitch;
        this.roll = prev.roll;

        this.interactingFront = prev.interactingFront;
        this.interactingRear = prev.interactingRear;

        this.lastFrontEdge = prev.lastFrontEdge;
        this.lastFrontT = prev.lastFrontT;
        this.lastRearEdge = prev.lastRearEdge;
        this.lastRearT = prev.lastRearT;

        this.brakePressure = prev.brakePressure;

        this.config = prev.config;

        this.bounds = prev.bounds;

        this.yawFront = prev.yawFront;
        this.yawRear = prev.yawRear;
        this.rollFront = prev.rollFront;
        this.rollRear = prev.rollRear;
        couplerPositionFront = prev.couplerPositionFront;
        couplerPositionRear = prev.couplerPositionRear;

        recalculatedAt = prev.recalculatedAt;
        collidingBlocks = prev.collidingBlocks;
        trackToUpdate = prev.trackToUpdate;
        interferingBlocks = prev.interferingBlocks;
        interferingResistance = prev.interferingResistance;
        blocksToBreak = Collections.emptyList();
        directResistance = prev.directResistance;

        slackFrontPercent = prev.slackFrontPercent;
        slackRearPercent = prev.slackRearPercent;

        consist = prev.consist;
    }

    public void calculateCouplerPositions() {
        Vec3d bogeyFront = VecUtil.fromWrongYawPitch(config.offsetFront, yaw, pitch);
        Vec3d bogeyRear = VecUtil.fromWrongYawPitch(config.offsetRear, yaw, pitch);

        Vec3d positionFront = couplerPositionFront = position.add(bogeyFront);
        Vec3d positionRear = couplerPositionRear = position.add(bogeyRear);

        if(Config.ConfigDebug.offWorldPathing) {
            Vec3d couplerVecFront = VecUtil.fromWrongYawPitch(config.couplerDistanceFront - config.offsetFront, yawFront, pitch);
            Vec3d couplerVecRear = VecUtil.fromWrongYawPitch(config.couplerDistanceRear - config.offsetRear, yawRear, pitch);

            IRPathingData front = new IRPathingData(config.world, positionFront, 0);
            IRPathingData rear = new IRPathingData(config.world, positionRear, 0);

            // 1. 先尝试吸附到已知轨道
            if (lastFrontEdge != null) {
                double t = OffWorldMovementTrack.projectOntoEdge(lastFrontEdge, positionFront, config.world);
                if (t >= 0) front.advanceTo(lastFrontEdge, t, 0);
            }
            if (lastRearEdge != null) {
                double t = OffWorldMovementTrack.projectOntoEdge(lastRearEdge, positionRear, config.world);
                if (t >= 0) rear.advanceTo(lastRearEdge, t, 0);
            }

            // 【修复】：在推演前，记录吸附后的基准点
            Vec3d beforeFront = front.getUMCPos();
            Vec3d beforeRear = rear.getUMCPos();

            // 2. 顺着轨道推演车钩位置
            if (front.getTopoEdge() != null) {
                OffWorldMovementTrack.getNextPosition(front, couplerVecFront, config.gauge.value(), config.world);
                couplerPositionFront = front.getUMCPos();
            }
            if (rear.getTopoEdge() != null) {
                OffWorldMovementTrack.getNextPosition(rear, couplerVecRear, config.gauge.value(), config.world);
                couplerPositionRear = rear.getUMCPos();
            }

            // 3. 计算推演产生的实际位移
            double frontMovedSq = front.getTopoEdge() != null ? couplerPositionFront.distanceToSquared(beforeFront) : 0;
            double rearMovedSq = rear.getTopoEdge() != null ? couplerPositionRear.distanceToSquared(beforeRear) : 0;

            // 【修复后的判断】：如果没有继承到拓扑，或者推演几乎没有产生位移（小于极微小阈值），走几何兜底
            if (front.getTopoEdge() == null || frontMovedSq < 1e-6) {
                couplerPositionFront = position.add(VecUtil.fromWrongYawPitch(config.couplerDistanceFront, yaw, pitch));
            }
            if (rear.getTopoEdge() == null || rearMovedSq < 1e-6) {
                couplerPositionRear = position.add(VecUtil.fromWrongYawPitch(config.couplerDistanceRear, yaw, pitch));
            }

            return;
        }

        ITrack trackFront = MovementTrack.findTrack(config.world, positionFront, yaw, config.gauge.value());
        ITrack trackRear = MovementTrack.findTrack(config.world, positionRear, yaw, config.gauge.value());

        if (trackFront != null && trackRear != null) {
            Vec3d couplerVecFront = VecUtil.fromWrongYawPitch((config.couplerDistanceFront - config.offsetFront), yawFront, pitch);
            Vec3d couplerVecRear = VecUtil.fromWrongYawPitch((config.couplerDistanceRear - config.offsetRear), yawRear, pitch);

            IRPathingData front = new IRPathingData(positionFront, 0);
            IRPathingData rear = new IRPathingData(positionRear, 0);
            trackFront.getNextPosition(front, couplerVecFront, config.gauge.value());
            trackRear.getNextPosition(rear, couplerVecRear, config.gauge.value());
            couplerPositionFront = front.getUMCPos();
            couplerPositionRear = rear.getUMCPos();
        }
        if (Objects.equals(couplerPositionFront, positionFront)) {
            couplerPositionFront = position.add(VecUtil.fromWrongYawPitch(config.couplerDistanceFront, yaw, pitch));
        }
        if (Objects.equals(couplerPositionRear, positionRear)) {
            couplerPositionRear = position.add(VecUtil.fromWrongYawPitch(config.couplerDistanceRear, yaw, pitch));
        }
    }

    public void calculateBlockCollisions(List<Vec3i> blocksAlreadyBroken) {
        if (!config.blockInteractions) {
            this.collidingBlocks = Collections.emptyList();
            this.trackToUpdate = Collections.emptyList();
            this.interferingBlocks = Collections.emptyList();
            this.interferingResistance = 0;
            return;
        }

        this.collidingBlocks = config.world.blocksInBounds(this.bounds);
        this.trackToUpdate = new ArrayList<>();
        this.interferingBlocks = new ArrayList<>();
        this.interferingResistance = 0;

        for (Vec3i bp : collidingBlocks) {
            if (blocksAlreadyBroken.contains(bp)) {
                continue;
            }

            if (BlockUtil.isIRRail(config.world, bp)) {
                trackToUpdate.add(bp);
            } else {
                if (Config.ConfigDamage.TrainsBreakBlocks
                        && !BlockUtil.isWhitelisted(config.world, bp)
                        && !BlockUtil.isIRRail(config.world, bp.up())) {
                    if (bp.y >= position.y - (position.y % 1)) {
                        interferingBlocks.add(bp);
                        interferingResistance += config.world.getBlockHardness(bp);
                    }
                }
            }
        }
    }

    public SimulationState next() {
        SimulationState next = new SimulationState(this);
        next.dirty = false;
        return next;
    }

    public SimulationState next(double distance, List<Vec3i> blocksAlreadyBroken) {
        SimulationState next = new SimulationState(this);
        next.moveAlongTrack(distance);
        if (this.position.equals(next.position)) {
            next.velocity = 0;
        } else {
            next.calculateCouplerPositions();
            next.bounds = next.config.bounds.apply(next);

            this.blocksToBreak = this.interferingBlocks;
            blocksAlreadyBroken.addAll(this.blocksToBreak);

            double minDist = Math.max(0.5, Math.abs(velocity*4));
            if (next.recalculatedAt.distanceToSquared(next.position) > minDist * minDist) {
                next.calculateBlockCollisions(blocksAlreadyBroken);
                next.recalculatedAt = next.position;
                next.directResistance = config.directResistanceNewtons.apply(trackToUpdate);
            } else {
                next.interferingBlocks = Collections.emptyList();
                next.interferingResistance = 0;
            }
        }
        return next;
    }

    public void update(EntityCoupleableRollingStock stock) {
        Configuration oldConfig = config;
        config = new Configuration(stock);
        // Stationary predictions share the previous collision lists indefinitely. Drop them
        // when pooled, and rebuild them even without movement when the stock returns.
        if (config.blockInteractions != oldConfig.blockInteractions) {
            blocksToBreak = Collections.emptyList();
            calculateBlockCollisions(Collections.emptyList());
            recalculatedAt = position;
            directResistance = config.directResistanceNewtons.apply(trackToUpdate);
            dirty = true;
        }
        dirty = dirty || !config.equals(oldConfig);
    }

    private void moveAlongTrack(double distance) {
        Vec3d positionFront = VecUtil.fromWrongYawPitch(config.offsetFront, yaw, pitch).add(position);
        Vec3d positionRear = VecUtil.fromWrongYawPitch(config.offsetRear, yaw, pitch).add(position);

        if(Config.ConfigDebug.offWorldPathing) {
            boolean isReversed = distance < 0;

            if (isReversed) {
                distance = -distance;
                yawFront += 180;
                yawRear += 180;
                rollFront = -rollFront;
                rollRear = -rollRear;
                roll = -roll;
            }

            Vec3d beforeFront = positionFront;
            Vec3d beforeRear = positionRear;

            IRPathingData nextFront = new IRPathingData(config.world, positionFront, rollFront);
            IRPathingData nextRear = new IRPathingData(config.world, positionRear, rollRear);

            if (lastFrontEdge != null) {
                double t = OffWorldMovementTrack.projectOntoEdge(lastFrontEdge, positionFront, config.world);
                if (t >= 0) nextFront.advanceTo(lastFrontEdge, t, rollFront);
            }
            if (lastRearEdge != null) {
                double t = OffWorldMovementTrack.projectOntoEdge(lastRearEdge, positionRear, config.world);
                if (t >= 0) nextRear.advanceTo(lastRearEdge, t, rollRear);
            }

            OffWorldMovementTrack.getNextPosition(nextFront, VecUtil.fromWrongYawPitch(distance, yawFront, pitch), config.gauge.value(), config.world);
            OffWorldMovementTrack.getNextPosition(nextRear, VecUtil.fromWrongYawPitch(distance, yawRear, pitch), config.gauge.value(), config.world);

            Vec3d nextFrontPos = nextFront.getUMCPos();
            Vec3d nextRearPos = nextRear.getUMCPos();

            double frontMoveSq = nextFrontPos.distanceToSquared(beforeFront);
            double rearMoveSq = nextRearPos.distanceToSquared(beforeRear);

            // 【修复1：位移极灵敏，防止反向卡死】只要位移 > 1e-12，必须更新位置和轨道继承
            if (frontMoveSq > 1e-12 || rearMoveSq > 1e-12) {

                // 【修复2：姿态高防抖】只有单边位移大于约 1 毫米（1e-6），才重算角度，防止切向抖动
                if (frontMoveSq > 1e-6) {
                    yawFront = VecUtil.toWrongYaw(nextFrontPos.subtract(beforeFront));
                    rollFront = (float) -nextFront.getRoll();
                }
                if (rearMoveSq > 1e-6) {
                    yawRear = VecUtil.toWrongYaw(nextRearPos.subtract(beforeRear));
                    rollRear = (float) -nextRear.getRoll();
                }

                Vec3d deltaCenter = nextFrontPos.subtract(position).scale(config.offsetRear)
                        .subtract(nextRearPos.subtract(position).scale(config.offsetFront))
                        .scale(-1/(config.offsetFront-config.offsetRear));

                Vec3d bogeyDelta = nextFrontPos.subtract(nextRearPos);

                if (bogeyDelta.lengthSquared() > 1e-6) {
                    yaw = VecUtil.toWrongYaw(bogeyDelta);
                    double horizDist = Math.sqrt(bogeyDelta.x * bogeyDelta.x + bogeyDelta.z * bogeyDelta.z);
                    pitch = (float) Math.toDegrees(FastMath.atan2(bogeyDelta.y, horizDist));
                }

                roll = (float) Simulation.calculateRoll(rollFront, rollRear);
                position = position.add(deltaCenter);

                if (Math.abs(distance) < 1e-6) {
                    yawFront = yaw;
                    yawRear = yaw;
                    rollFront = roll;
                    rollRear = roll;
                }

                // 无论多微小，只要发生了移动，继承拓扑边，防止脱轨
                lastFrontEdge = nextFront.getTopoEdge();
                lastFrontT = nextFront.getTopoT();
                lastRearEdge = nextRear.getTopoEdge();
                lastRearT = nextRear.getTopoT();
            }

            if (isReversed) {
                yawFront += 180;
                yawRear += 180;
                rollFront = -rollFront;
                rollRear = -rollRear;
                roll = -roll;
            }

            if (DegreeFuncs.delta(yawFront, yaw) > 90 || DegreeFuncs.delta(yawFront, yawRear) > 90) {
                yawFront = yaw;
                yawRear = yaw;
                rollFront = roll;
                rollRear = roll;
            }
        } else {
            ITrack trackFront = MovementTrack.findTrack(config.world, positionFront, yawFront, config.gauge.value());
            ITrack trackRear = MovementTrack.findTrack(config.world, positionRear, yawRear, config.gauge.value());
            if (trackFront == null || trackRear == null) {
                return;
            }

            boolean isTable = false;
            if (Math.abs(distance) < 0.0001) {
                TileRailBase frontBase = trackFront instanceof TileRailBase ? (TileRailBase) trackFront : null;
                TileRailBase rearBase  = trackRear instanceof TileRailBase ? (TileRailBase) trackRear : null;
                isTable = checkTileType(frontBase, TrackItems.TURNTABLE)
                        || checkTileType(rearBase, TrackItems.TURNTABLE)
                        || checkTileType(frontBase, TrackItems.TRANSFERTABLE)
                        || checkTileType(rearBase, TrackItems.TRANSFERTABLE);
                if (!isTable) {
                    return;
                }
            }

            boolean isReversed = distance < 0;

            if (isReversed) {
                distance = -distance;
                yawFront += 180;
                yawRear += 180;
                rollFront = -rollFront;
                rollRear = -rollRear;
                roll = -roll;
            }

            IRPathingData nextFront = new IRPathingData(positionFront, rollFront);
            IRPathingData nextRear = new IRPathingData(positionRear, rollRear);
            trackFront.getNextPosition(nextFront, VecUtil.fromWrongYawPitch(distance, yawFront, pitch), config.gauge.value());
            trackRear.getNextPosition(nextRear, VecUtil.fromWrongYawPitch(distance, yawRear, pitch), config.gauge.value());
            Vec3d nextFrontPos = nextFront.getUMCPos();
            Vec3d nextRearPos = nextRear.getUMCPos();

            if (!nextFrontPos.equals(positionFront) && !nextRearPos.equals(positionRear)) {
                yawFront = VecUtil.toWrongYaw(nextFrontPos.subtract(positionFront));
                yawRear = VecUtil.toWrongYaw(nextRearPos.subtract(positionRear));
                rollFront = (float) -nextFront.getRoll();
                rollRear = (float) -nextRear.getRoll();

                Vec3d deltaCenter = nextFrontPos.subtract(position).scale(config.offsetRear)
                        .subtract(nextRearPos.subtract(position).scale(config.offsetFront))
                        .scale(-1/(config.offsetFront-config.offsetRear));

                Vec3d bogeyDelta = nextFrontPos.subtract(nextRearPos);
                yaw = VecUtil.toWrongYaw(bogeyDelta);
                roll = (float) Simulation.calculateRoll(rollFront, rollRear);
                double horizDist = Math.sqrt(bogeyDelta.x * bogeyDelta.x + bogeyDelta.z * bogeyDelta.z);
                pitch = (float) Math.toDegrees(FastMath.atan2(bogeyDelta.y, horizDist));
                position = position.add(deltaCenter);
            }

            if (isReversed) {
                yawFront += 180;
                yawRear += 180;
                rollFront = -rollFront;
                rollRear = -rollRear;
                roll = - roll;
            }

            if (isTable) {
                yawFront = yaw;
                yawRear = yaw;
                rollFront = roll;
                rollRear = roll;
            }

            if (DegreeFuncs.delta(yawFront, yaw) > 90 || DegreeFuncs.delta(yawFront, yawRear) > 90) {
                yawFront = yaw;
                yawRear = yaw;
                rollFront = roll;
                rollRear = roll;
            }
        }
    }

    public double forcesNewtons() {
        double gradeForceNewtons = config.massKg * -9.8 * Math.sin(Math.toRadians(pitch)) * Config.ConfigBalance.slopeMultiplier;
        return config.tractiveEffortNewtons(Speed.fromMinecraft(velocity)) + gradeForceNewtons;
    }

    public boolean atRest() {
        return velocity == 0 && Math.abs(forcesNewtons()) < frictionNewtons();
    }

    public double frictionNewtons() {
        double rollingResistanceNewtons = config.rollingResistanceCoefficient * (config.massKg * 9.8);
        double startingFriction = velocity == 0 ? 0.001 * config.massKg * 9.8 : 0;
        double blockResistanceNewtons = interferingResistance * 1000 * Config.ConfigDamage.blockHardness;

        double brakeAdhesionNewtons = config.designAdhesionNewtons * Math.min(1, Math.max(brakePressure, config.independentBrakePosition));

        this.sliding = false;
        if (brakeAdhesionNewtons > config.maximumAdhesionNewtons && Math.abs(velocity) > 0.01) {
            double kineticFriction = PhysicalMaterials.STEEL.kineticFriction(PhysicalMaterials.STEEL);
            brakeAdhesionNewtons = config.massKg * kineticFriction;
            this.sliding = true;
        }

        brakeAdhesionNewtons *= Config.ConfigBalance.brakeMultiplier;

        return rollingResistanceNewtons + blockResistanceNewtons + brakeAdhesionNewtons + directResistance + startingFriction;
    }

    private boolean checkTileType(TileRailBase base, TrackItems type) {
        return base != null
                && base.getParentTile() != null
                && base.getParentTile().info.settings.type == type;
    }
}
