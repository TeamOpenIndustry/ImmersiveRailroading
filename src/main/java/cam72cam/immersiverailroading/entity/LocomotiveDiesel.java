package cam72cam.immersiverailroading.entity;

import cam72cam.immersiverailroading.Config;
import cam72cam.immersiverailroading.inventory.SlotFilter;
import cam72cam.immersiverailroading.library.GuiTypes;
import cam72cam.immersiverailroading.library.KeyTypes;
import cam72cam.immersiverailroading.library.ModelComponentType;
import cam72cam.immersiverailroading.library.Permissions;
import cam72cam.immersiverailroading.model.part.Control;
import cam72cam.immersiverailroading.registry.LocomotiveDieselDefinition;
import cam72cam.immersiverailroading.util.BurnUtil;
import cam72cam.immersiverailroading.util.FluidQuantity;
import cam72cam.immersiverailroading.util.MathUtil;
import cam72cam.immersiverailroading.util.Speed;
import cam72cam.mod.entity.Player;
import cam72cam.mod.entity.sync.TagSync;
import cam72cam.mod.fluid.Fluid;
import cam72cam.mod.fluid.FluidStack;
import cam72cam.mod.resource.TransferContext;
import cam72cam.mod.serialization.TagField;
import java.util.*;

public class LocomotiveDiesel extends Locomotive {

	private float relativeRPM;
	private float internalBurn = 0;
	private int turnOnOffDelay = 0;

	@TagSync
	@TagField("ENGINE_TEMPERATURE")
	private float engineTemperature;

	@TagSync
	@TagField("TURNED_ON")
	private boolean turnedOn = false;

	@TagSync
	@TagField("ENGINE_OVERHEATED")
	private boolean engineOverheated = false;
	
	@TagSync
    @TagField("DYNAMIC_BRAKE")
    private float dynamicBrakePosition = 0;

	private int throttleCooldown;
	private int reverserCooldown;

	public LocomotiveDiesel() {
		engineTemperature = ambientTemperature();
	}
	
	@Override
    public LocomotiveDieselDefinition getDefinition() {
        return super.getDefinition(LocomotiveDieselDefinition.class);
    }
	
    @Override
    public int getInventorySize() {
        return 3;
    }

	@Override
	public int getInventoryWidth() {
		return getDefinition().isCabCar() ? 0 : 3;
	}
	
	@Override
    protected void initContainerFilter() {
        cargoItems.filter.clear();
        cargoItems.filter.put(0, SlotFilter.FLUID_CONTAINER);
        cargoItems.filter.put(1, SlotFilter.FLUID_CONTAINER);
        cargoItems.filter.put(2, SlotFilter.SAND);
        cargoItems.defaultFilter = SlotFilter.NONE;
    }

	public float getEngineTemperature() {
		return engineTemperature;
	}
	
	private void setEngineTemperature(float temp) {
		engineTemperature = temp;
	}
	
	public void setTurnedOn(boolean value) {
		if (getEmergency() && value) {
			return;
		}
		turnedOn = value;
		getDefinition().getModel().getControls(ModelComponentType.ENGINE_START_X).stream().forEach(c -> setControlPosition(c, turnedOn ? 1 : 0));
	}
	
	public boolean isTurnedOn() {
		return turnedOn;
	}
	
	@Override
    public boolean getEngineState() {
        return isTurnedOn();
    }
	
	public void setEngineOverheated(boolean value) {
		engineOverheated = value;
	}
	
	public boolean isEngineOverheated() {
		return engineOverheated && Config.ConfigBalance.canDieselEnginesOverheat;
	}
	
	public boolean isRunning() {
		if (!Config.isFuelRequired(gauge)) {
			return isTurnedOn();
		}
		return isTurnedOn() && !isEngineOverheated() && this.getLiquidAmount() > 0;
	}
	
	@Override
	public boolean openGui(Player player) {
		if (!getDefinition().isCabCar() && player.hasPermission(Permissions.LOCOMOTIVE_CONTROL)) {
			GuiTypes.DIESEL_LOCOMOTIVE.open(player, this);
			return true;
		}
		return false;
	}

	/*
	 * Sets the throttle or brake on all connected diesel locomotives if the throttle or brake has been changed
	 */
	@Override
	public void handleKeyPress(Player source, KeyTypes key, boolean disableIndependentThrottle) {
	    super.handleKeyPress(source, key, disableIndependentThrottle);
	    if (key == KeyTypes.HORN || key == KeyTypes.HORN_LOW) {
	        releaseHorns(null);
	    }
        if (getDefinition().isLinkedDynBrakeThrottle()) {
            switch (key) {
                case THROTTLE_UP:
                    if (getDynamicBrake() > 0) {
                        key = KeyTypes.DYNAMIC_BRAKE_DOWN;
                    }
                    break;
                case THROTTLE_ZERO:
                    setDynamicBrake(0);
                    break;
                case THROTTLE_DOWN:
                    if (getThrottle() == 0) {
                        key = KeyTypes.DYNAMIC_BRAKE_UP;
                    }
                    break;
            }
        }
	    if (source.hasPermission(Permissions.BRAKE_CONTROL)) {
            float dynamicBrakeNotch = 0.04f;
            switch (key) {
                case DYNAMIC_BRAKE_UP:
                    setDynamicBrake(getDynamicBrake() + dynamicBrakeNotch);
                    break;
                case DYNAMIC_BRAKE_ZERO:
                    setDynamicBrake(0f);
                    break;
                case DYNAMIC_BRAKE_DOWN:
                    setDynamicBrake(getDynamicBrake() - dynamicBrakeNotch);
                    break;
                default:
                    break;
            }
            if (getDefinition().isLinkedBrakeDynBrake()) {
                switch (key) {
                    case TRAIN_BRAKE_UP:
                        if (brakeCooldown > 0) {
                            break;
                        }
                        brakeCooldown = hasBrakeNotches() ? 3 : 0;
                        setDynamicBrake(getDynamicBrake() + dynamicBrakeNotch);
                        break;
                    case TRAIN_BRAKE_ZERO:
                        setDynamicBrake(0f);
                        break;
                    case TRAIN_BRAKE_DOWN:
                        if (brakeCooldown > 0) {
                            break;
                        }
                        brakeCooldown = hasBrakeNotches() ? 3 : 0;
                        setDynamicBrake(getDynamicBrake() - dynamicBrakeNotch);
                        break;
                    default:
                        break;
                }
            }
        }
        
	    switch (key) {
		case START_STOP_ENGINE:
			if (turnOnOffDelay == 0) {
				turnOnOffDelay = 10;
				setTurnedOn(!isTurnedOn());
			}
			break;
		case REVERSER_UP:
		case REVERSER_ZERO:
		case REVERSER_DOWN:
			if (this.reverserCooldown > 0) {
				return;
			}
			reverserCooldown = 3;
			break;
		case THROTTLE_UP:
		case THROTTLE_ZERO:
		case THROTTLE_DOWN:
			if (this.throttleCooldown > 0) {
				break;
			}
			throttleCooldown = 2;
			break;
		default:
		    break;
		}
	}
	
	private boolean isMoveableHorn(Control<?> c) {
	    return c.part.type.equals(ModelComponentType.HORN_CONTROL_X) && (c.rotation || c.translation) && !c.toggle && !c.press;
	}
	
	private boolean isHornActive(Control<?> c) {
	    if (c.part.type != ModelComponentType.HORN_CONTROL_X
	            && c.part.type != ModelComponentType.HORN_LOW_CONTROL_X) {
	        return false;
	    }
	    float pos = getControlPosition(c);
	    return isMoveableHorn(c) ? pos < 0.4f || pos > 0.6f : pos > 0;
	}

	public void releaseHorns(Control<?> used) {
	    for (ModelComponentType type : new ModelComponentType[] {
	            ModelComponentType.HORN_CONTROL_X, ModelComponentType.HORN_LOW_CONTROL_X}) {
	        for (Control<?> c : getDefinition().getModel().getControls(type)) {
	            if (used == null || !c.controlGroup.equals(used.controlGroup)) {
	                setControlPosition(c, isMoveableHorn(c) ? 0.5f : 0);
	            }
	        }
	    }
	}

	@Override
	public boolean providesElectricalPower() {
		return this.isRunning();
	}

    @Override
	protected float getReverserDelta() {
		return 0.51f;
	}

	@Override
	public void setThrottle(float newThrottle) {
		int targetNotch = Math.round(newThrottle / getThrottleDelta());
		//issue #1526: when dragging or control with augment throttle glitches
		super.setThrottle(targetNotch * getThrottleDelta());
	}
	
	@Override
	public void setRealThrottle(float newThrottle) {
	    super.setRealThrottle(newThrottle);
	    getDefinition().getModel().getControls(ModelComponentType.THROTTLE_DYN_BRAKE_X).stream().forEach(c -> setControlPosition(c, getThrottle() / 2 + (1 - getDynamicBrake()) / 2));
	}

	@Override
	public void setReverser(float newReverser) {
		super.setReverser(Math.round(newReverser));

	}

	@Override
    public double getAppliedTractiveEffort(Speed speed) {
        if (isRunning() && (getEngineTemperature() > 75 || !Config.isFuelRequired(gauge))) {
            double maxPower_W = this.getDefinition().getScriptedWatt(gauge, this);
            double efficiency = 0.82; // Similar to a *lot* of imperial references
            double maxPowerAtSpeed = maxPower_W * efficiency / Math.max(1, Math.abs(speed.metersPerSecond()));
            double applied = maxPowerAtSpeed * relativeRPM * getReverser();
            
            if (localTractiveEffort != -1) {
                applied = Math.copySign(localTractiveEffort, getReverser()) * getDefinition().getScriptedStartingTractionNewtons(gauge, this);
            }
            
            if (getDefinition().hasDynamicTractionControl) {
                double max = getStaticTractiveEffort();
                if (Math.abs(applied) > max) {
                    return Math.copySign(max, applied) * 0.95;
                }
            }
            return applied;
        }
        return 0;
    }

	@Override
	public void onTick() {
		super.onTick();

		if (turnOnOffDelay > 0) {
			turnOnOffDelay -= 1;
		}
		
		LocomotiveDieselDefinition def = getDefinition();

		float absThrottle = Math.abs(this.getThrottle());
		if (this.relativeRPM > absThrottle) {
			this.relativeRPM -= Math.min(0.01f, this.relativeRPM - absThrottle);
		} else if (this.relativeRPM < absThrottle) {
			this.relativeRPM += Math.min(def.getRPMDelta(), absThrottle - this.relativeRPM);
		}
		if (getWorld().isClient) {
			return;
		}
		
		boolean high = false;
		boolean low = false;
		for (Control<?> c : def.getModel().getControls(ModelComponentType.HORN_CONTROL_X)) {
		    float pos = getControlPosition(c);
		    if (isMoveableHorn(c)) {
		        high |= pos > 0.6f;
		        low  |= pos < 0.4f;
		    } else {
		        high |= pos > 0;
		    }
		}
		for (Control<?> c : def.getModel().getControls(ModelComponentType.HORN_LOW_CONTROL_X)) {
		    low |= getControlPosition(c) > 0;
		}
		if (high || low) {
		    setHorn(10, hornPlayer, !high);
		}

		float engineTemperature = getEngineTemperature();
		float heatUpSpeed = 0.0029167f * Config.ConfigBalance.dieselLocoHeatTimeScale / 1.7f;
		float ambientDelta = engineTemperature - ambientTemperature();
		float coolDownSpeed = heatUpSpeed * Math.copySign((float)Math.pow(ambientDelta / 130, 2), ambientDelta);

		if (throttleCooldown > 0) {
			throttleCooldown--;
		}

		if (reverserCooldown > 0) {
			reverserCooldown--;
		}

		engineTemperature -= coolDownSpeed;
		
		if (this.getLiquidAmount() > 0 && isRunning()) {
			float consumption = Math.abs(getThrottle()) + 0.05f;
			float burnTime = def.getOverriddenFuels().getOrDefault(this.getLiquid(), 0);
			if (burnTime == 0) {
				burnTime = BurnUtil.getBurnTime(this.getLiquid());
			}
			if (burnTime == 0) {
				burnTime = 200;
			}
			burnTime *= def.getFuelEfficiency() / 100f;
			burnTime *= (Config.ConfigBalance.locoDieselFuelEfficiency / 100f);
			burnTime *= 10; // This is a workaround for the 10x tank size bug that existed for a long time and was tuned to

			while (internalBurn < 0 && this.getLiquidAmount() > 0) {
				internalBurn += burnTime;
				theTank.drain(new FluidStack(theTank.getContents().getFluid(), 1), TransferContext.EXECUTE);
			}
			
			consumption *= 100;
			consumption *= gauge.scale();
			
			internalBurn -= consumption;
			
			engineTemperature += heatUpSpeed * (Math.abs(getThrottle()) + 0.2f);
			
			if (engineTemperature > 150) {
				engineTemperature = 150;
				setEngineOverheated(true);
			}
		}
		
		if (engineTemperature < 100 && isEngineOverheated()) {
			setEngineOverheated(false);
		}

		setEngineTemperature(engineTemperature);
	}

	@Override
	public List<Fluid> getFluidFilter() {
		Set<Fluid> set = getDefinition().getOverriddenFuels().keySet();
		return set.isEmpty() ? BurnUtil.burnableFluids() : new ArrayList<>(set);
	}

	@Override
	public FluidQuantity getTankCapacity() {
		return this.getDefinition().getFuelCapacity(gauge);
	}
	
	@Override
	public void onDissassemble() {
		super.onDissassemble();
		setEngineTemperature(ambientTemperature());
		setEngineOverheated(false);
		setTurnedOn(false);
	}

	public float getRelativeRPM() {
		return relativeRPM;
	}
	
	@Override
	public void onDrag(Control<?> component, double newValue) {
	    super.onDrag(component, newValue);
	    switch (component.part.type) {
	        case TRAIN_BRAKE_X:
                if (getDefinition().isLinearTrainBrakeControl() && getDefinition().isLinkedBrakeDynBrake()) {
                    setDynamicBrake(getControlPosition(component));
                }
                break;
	        case DYNAMIC_BRAKE_X:
	            if (getDefinition().isLinearTrainBrakeControl()) {
	                setDynamicBrake(getControlPosition(component));
	            }
	            break;
            case THROTTLE_DYN_BRAKE_X:
                setDynamicBrake(1 - getControlPosition(component)*2);
                setThrottle(getControlPosition(component)*2 - 1);
                break;
	    }
	    if (isHornActive(component)) {
	        releaseHorns(component);
	    }
	}

	@Override
	public void onDragRelease(Control<?> component) {
		super.onDragRelease(component);
		if (component.part.type == ModelComponentType.ENGINE_START_X) {
			setTurnedOn(getDefinition().getModel().getControls(ModelComponentType.ENGINE_START_X).stream().allMatch(c -> getControlPosition(c) == 1));
		}
		if (component.part.type == ModelComponentType.REVERSER_X) {
			// Make sure reverser is sync'd
		    getDefinition().getModel().getControls(ModelComponentType.REVERSER_X).stream().forEach(c -> setControlPosition(c, getReverser() / -2 + 0.5f));
		}
		if (isMoveableHorn(component) && !getDefinition().getHornSus()) {
		    setControlPosition(component, 0.5f);
		}
		if (isHornActive(component)) {
		    releaseHorns(component);
		}
	}
	
	@Override
	protected float defaultControlPosition(Control<?> control) {
	    if (isMoveableHorn(control)) {
	        return 0.5f;
	    }
	    switch (control.part.type) {
            case THROTTLE_DYN_BRAKE_X:
                return 0.5f;
            default:
                return super.defaultControlPosition(control);
        }
	}
	
	@Override
	public boolean playerCanDrag(Player player, Control<?> control) {
	    switch (control.part.type) {
	        case DYNAMIC_BRAKE_X:
	        case THROTTLE_DYN_BRAKE_X:
	            return player.hasPermission(Permissions.LOCOMOTIVE_CONTROL);
	    }
	    return super.playerCanDrag(player, control);
	}
	
	@Override
    protected void copyBrakeSetting(final EntityRollingStock stock, final boolean direction) {
        if (stock instanceof LocomotiveDiesel && ((LocomotiveDiesel) stock).getDefinition().muliUnitCapable) {
            ((LocomotiveDiesel) stock).setRealDynamicBrake(this.getDynamicBrake());
        }
        super.copyBrakeSetting(stock, direction);
    }
	
	public float getDynamicBrake() {
        return (getDefinition().getDynamicBrakeNewton() != 0 ? dynamicBrakePosition : 0);
    }

    public double getDynamicBrakeMultiplier() {
        if (!turnedOn)
            return 0;
        double speed = speedPercent(getCurrentSpeed());
        return getDynamicBrake() * (speed < 0.1 ? speed / 0.1 : 1);
    }

    public int getDynamicBrakeNewton() {
        return (int) (getDefinition().getDynamicBrakeNewton() * gauge.scaleCubic());
    }

    public void setDynamicBrake(final float newDynamicBrakePos) {
        setRealDynamicBrake(newDynamicBrakePos);
        if (this.getDefinition().muliUnitCapable) {
            this.mapTrain(this, true, false, this::copyBrakeSetting);
        }
    }

    private void setRealDynamicBrake(float dynamicBrakePos) {
        float newDynamicBrakePos = MathUtil.clamp(dynamicBrakePos, 0, 1);
        if (this.getDynamicBrake() != newDynamicBrakePos) {
            if (getDefinition().isLinearTrainBrakeControl()) {
                getDefinition().getModel().getControls(ModelComponentType.DYNAMIC_BRAKE_X).stream().forEach(c -> setControlPosition(c, newDynamicBrakePos));
            }
            dynamicBrakePosition = newDynamicBrakePos;
            getDefinition().getModel().getControls(ModelComponentType.THROTTLE_DYN_BRAKE_X).stream().forEach(c -> setControlPosition(c, getThrottle() / 2 + (1 - getDynamicBrake()) / 2));
        }
    }
	
	@Override
	public void setEmergency(boolean emergency) {
		super.setEmergency(emergency);
		if (emergency) {
			setTurnedOn(false);
		}
	}
}