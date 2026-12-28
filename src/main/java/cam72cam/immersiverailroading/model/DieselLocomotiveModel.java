package cam72cam.immersiverailroading.model;

import cam72cam.immersiverailroading.ConfigSound;
import cam72cam.immersiverailroading.entity.LocomotiveDiesel;
import cam72cam.immersiverailroading.gui.overlay.Readouts;
import cam72cam.immersiverailroading.library.ModelComponentType;
import cam72cam.immersiverailroading.model.components.ComponentProvider;
import cam72cam.immersiverailroading.model.components.ModelComponent;
import cam72cam.immersiverailroading.model.part.*;
import cam72cam.immersiverailroading.registry.LocomotiveDieselDefinition;
import cam72cam.immersiverailroading.util.MathUtil;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class DieselLocomotiveModel extends LocomotiveModel<LocomotiveDiesel, LocomotiveDieselDefinition> {
    private List<ModelComponent> components;
    private DieselExhaust exhaust;
    private Horn horn;
    private PartSound hornLow;
    private final PartSound idle;
    private final PartSound running;

    private Map<UUID, Float> runningFade = new HashMap<>();

    public DieselLocomotiveModel(LocomotiveDieselDefinition def) throws Exception {
        super(def);
        idle = def.isCabCar() ? null : new PartSound(def.idle, true, 80, ConfigSound.SoundCategories.Locomotive.Diesel::idle);
        running = def.isCabCar() || def.running == null ? null : new PartSound(def.running, true, 80, ConfigSound.SoundCategories.Locomotive.Diesel::running);
    }

    @Override
    protected void parseControllable(ComponentProvider provider, LocomotiveDieselDefinition def) {
        super.parseControllable(provider, def);
        addGauge(provider, ModelComponentType.GAUGE_TEMPERATURE_X, Readouts.TEMPERATURE);
        addGauge(provider, ModelComponentType.GAUGE_ENGINE_RPM_X, Readouts.ENGINE_RPM);
        addControl(provider, ModelComponentType.ENGINE_START_X);
        addControl(provider, ModelComponentType.HORN_CONTROL_X);
        addControl(provider, ModelComponentType.HORN_LOW_CONTROL_X);
        
        if (def.getDynamicBrakeNewton() != 0) {
            addControl(provider, ModelComponentType.DYNAMIC_BRAKE_X);
            addGauge(provider, ModelComponentType.GAUGE_DYNAMIC_BRAKE_X, Readouts.DYNAMIC_BRAKE);
        }
    }

    @Override
    protected void parseComponents(ComponentProvider provider, LocomotiveDieselDefinition def) {
        components = provider.parse(
                ModelComponentType.FUEL_TANK,
                ModelComponentType.ALTERNATOR,
                ModelComponentType.ENGINE_BLOCK,
                ModelComponentType.CRANKSHAFT,
                ModelComponentType.GEARBOX,
                ModelComponentType.FLUID_COUPLING,
                ModelComponentType.FINAL_DRIVE,
                ModelComponentType.TORQUE_CONVERTER
        );

        components.addAll(
                provider.parseAll(
                        ModelComponentType.PISTON_X,
                        ModelComponentType.FAN_X,
                        ModelComponentType.DRIVE_SHAFT_X
                )
        );

        rocking.include(components);

        exhaust = DieselExhaust.get(provider);
        horn = Horn.get(provider, rocking, def.horn, def.getHornSus());
        hornLow = new PartSound(def.getHornLow() != null ? def.getHornLow() : def.horn, def.getHornSus(),
                100, ConfigSound.SoundCategories.Locomotive.Diesel::horn);

        super.parseComponents(provider, def);
    }

    @Override
    protected void tick(LocomotiveDiesel stock) {
        super.tick(stock);
        exhaust.effects(stock);
        float hornVolume = stock.getHornTime() > 0 && (stock.isRunning() || stock.getDefinition().isCabCar())
                ? stock.getDefinition().getHornSus() ? stock.getHornTime() / 10f : 1
                : 0;
        horn.effects(stock, stock.isHornLow() ? 0 : hornVolume);
        hornLow.effects(stock, stock.isHornLow() ? hornVolume : 0);
        
        if (idle != null) {
            if (stock.isRunning()) {
                float volume = Math.max(0.1f, stock.getRelativeRPM());
                float pitchRange = stock.getDefinition().getEnginePitchRange();
                float pitch = (1-pitchRange) + stock.getRelativeRPM() * pitchRange;
                if (running == null) {
                    // Simple
                    idle.effects(stock, volume, pitch);
                } else {
                    boolean isThrottledUp = stock.getRelativeRPM() > 0.01;
                    float fade = runningFade.getOrDefault(stock.getUUID(), 0f);
                    fade += 0.05f * (isThrottledUp ? 1 : -1);
                    fade = MathUtil.clamp(fade, 0, 1);
                    runningFade.put(stock.getUUID(), fade);

                    idle.effects(stock, 1 - fade + 0.01f, 1);
                    running.effects(stock, fade + 0.01f, pitch);
                }
            } else {
                idle.effects(stock, false);
                if (running != null) {
                    running.effects(stock, false);
                    runningFade.put(stock.getUUID(), 0f);
                }
            }
        }
    }

    @Override
    protected void removed(LocomotiveDiesel stock) {
        super.removed(stock);
        horn.removed(stock);
        hornLow.removed(stock);
        if (idle != null) {
            idle.removed(stock);
        }
        if (running != null) {
            running.removed(stock);
        }
    }
}
