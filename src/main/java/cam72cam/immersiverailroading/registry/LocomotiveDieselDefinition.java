package cam72cam.immersiverailroading.registry;

import cam72cam.immersiverailroading.Config;
import cam72cam.immersiverailroading.ImmersiveRailroading;
import cam72cam.immersiverailroading.entity.LocomotiveDiesel;
import cam72cam.immersiverailroading.util.DataBlock;
import cam72cam.immersiverailroading.gui.overlay.GuiBuilder;
import cam72cam.immersiverailroading.library.Gauge;
import cam72cam.immersiverailroading.library.ValveGearConfig;
import cam72cam.immersiverailroading.model.DieselLocomotiveModel;
import cam72cam.immersiverailroading.model.StockModel;
import cam72cam.immersiverailroading.util.FluidQuantity;
import cam72cam.mod.fluid.Fluid;
import cam72cam.mod.resource.Identifier;

import java.io.IOException;
import java.util.*;

public class LocomotiveDieselDefinition extends LocomotiveDefinition {
    public SoundDefinition idle;
    public SoundDefinition running;
    public SoundDefinition horn;
    private SoundDefinition hornLow;
    private double fuelCapacity_l;
    private int fuelEfficiency;
    private Map<Fluid, Integer> overriddenFuels;
    private boolean hornSus;
    private float enginePitchRange;
    public boolean hasDynamicTractionControl;
    private int dynamicBrake;
    private boolean isLinkedDynBrakeThrottle;
    private boolean isLinkedBrakeDynBrake;
    private float rpmDelta;

    public LocomotiveDieselDefinition(String defID, DataBlock data) throws Exception {
        super(LocomotiveDiesel.class, defID, data);
    }

    @Override
    protected Identifier defaultDataLocation() {
        return new Identifier(ImmersiveRailroading.MODID, "rolling_stock/default/diesel.caml");
    }

    @Override
    public void loadData(DataBlock data) throws Exception {
        super.loadData(data);

        DataBlock properties = data.getBlock("properties");
        if (!isCabCar()) {
            fuelCapacity_l = properties.getValue("fuel_capacity_l").asInteger() * internal_inv_scale * Config.ConfigBalance.DieselLocomotiveTankMultiplier;
            fuelEfficiency = properties.getValue("fuel_efficiency_%").asInteger();
            List<DataBlock.Value> override = properties.getValues("fuel_override");
            if (override != null) {
                Map<Fluid, Integer> filter = new HashMap<>();
                for (DataBlock.Value value : override) {
                    String s = value.asString("");
                    if (s.contains(":")) {
                        // [fluid_name]:[burn_time]
                        String[] split = s.split(":");
                        Fluid fluid = Fluid.getFluid(split[0]);
                        if(fluid != null){
                            filter.put(fluid, Integer.valueOf(split[1]));
                        }
                    } else if (Config.ConfigBalance.dieselFuels.containsKey(s)) {
                        Fluid fluid = Fluid.getFluid(s);
                        if(fluid != null){
                            filter.put(fluid, Config.ConfigBalance.dieselFuels.get(s));
                        }
                    }
                }
                overriddenFuels = filter;
            } else {
                overriddenFuels = Collections.emptyMap();
            }
            hasDynamicTractionControl = properties.getValue("dynamic_traction_control").asBoolean();
            rpmDelta = properties.getValue("rpm_delta").asFloat(0.01f);
        } else {
            fuelCapacity_l = 0;
            overriddenFuels = Collections.emptyMap();
        }
        hornSus = properties.getValue("horn_sustained").asBoolean();
        dynamicBrake = properties.getValue("dynamic_brake_newton").asInteger(0);
        isLinkedDynBrakeThrottle = properties.getValue("isLinkedDynamicBrakeThrottle").asBoolean(false);
        isLinkedBrakeDynBrake = properties.getValue("isLinkedBrakeDynamicBrake").asBoolean(false);
        
        DataBlock sounds = data.getBlock("sounds");
        boolean hasCustom = sounds.getValue("file").asIdentifier() != null;

        idle = hasCustom ? null : SoundDefinition.getOrDefault(sounds, "idle");
        running = SoundDefinition.getOrDefault(sounds, "running");
        enginePitchRange = sounds.getValue("engine_pitch_range").asFloat();
        horn = SoundDefinition.getOrDefault(sounds, "horn");
        hornLow = SoundDefinition.getOrDefault(sounds, "horn_low");
    }

    @Override
    protected StockModel<?, ?> createModel() throws Exception {
        return new DieselLocomotiveModel(this);
    }

    @Override
    protected GuiBuilder getDefaultOverlay(DataBlock data) throws IOException {
        return readCabCarFlag(data) ?
                GuiBuilder.parse(new Identifier(ImmersiveRailroading.MODID, "gui/default/cab_car.caml")) :
                GuiBuilder.parse(new Identifier(ImmersiveRailroading.MODID, "gui/default/diesel.caml"));
    }

    @Override
    public StockModel<?, ?> getModel() {
        return (DieselLocomotiveModel) super.getModel();
    }

    //checks to see if horn is sustained, on by default
    public boolean getHornSus() {
        return hornSus;
    }

    public FluidQuantity getFuelCapacity(Gauge gauge) {
        FluidQuantity cap = FluidQuantity.FromLiters((int) Math.ceil(this.fuelCapacity_l * gauge.scale()) * Config.ConfigBalance.DieselLocomotiveTankMultiplier).min(FluidQuantity.FromBuckets(1));
        return Config.ConfigBalance.RoundStockTankToNearestBucket ? cap.roundBuckets() : cap;
    }

    public int getFuelEfficiency() {
        return this.fuelEfficiency;
    }


    public ValveGearConfig getValveGear() {
        return super.getValveGear() == null ? new ValveGearConfig(ValveGearConfig.ValveGearType.CONNECTING, null) : super.getValveGear();
    }

    public float getEnginePitchRange() {
        return enginePitchRange;
    }
    
    public int getDynamicBrakeNewton() {
        return (int) (dynamicBrake * cubic_inv_scale);
    }
    
    public boolean isLinkedDynBrakeThrottle() {
        return isLinkedDynBrakeThrottle;
    }

    public boolean isLinkedBrakeDynBrake() {
        return isLinkedBrakeDynBrake;
    }
    
    public Map<Fluid, Integer> getOverriddenFuels() {
        return overriddenFuels;
    }
    
    public SoundDefinition getHornLow() {
        return hornLow;
    }
    
    public float getRPMDelta() {
        return rpmDelta;
    }
}
