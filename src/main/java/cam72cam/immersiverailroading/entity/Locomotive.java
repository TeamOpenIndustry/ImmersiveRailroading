package cam72cam.immersiverailroading.entity;

import cam72cam.immersiverailroading.Config;
import cam72cam.immersiverailroading.IRItems;
import cam72cam.immersiverailroading.entity.physics.SimulationState;
import cam72cam.immersiverailroading.items.ItemRadioCtrlCard;
import cam72cam.immersiverailroading.items.ItemWirelessRemoteControl;
import cam72cam.immersiverailroading.library.*;
import cam72cam.immersiverailroading.model.part.Control;
import cam72cam.immersiverailroading.physics.MovementTrack;
import cam72cam.immersiverailroading.registry.LocomotiveDefinition;
import cam72cam.immersiverailroading.remote_control.RemoteControlData;
import cam72cam.immersiverailroading.thirdparty.trackapi.ITrack;
import cam72cam.immersiverailroading.tile.TileRailBase;
import cam72cam.immersiverailroading.util.MathUtil;
import cam72cam.immersiverailroading.util.Speed;
import cam72cam.mod.entity.Entity;
import cam72cam.mod.entity.Player;
import cam72cam.mod.entity.sync.TagSync;
import cam72cam.mod.item.ClickResult;
import cam72cam.mod.item.ItemStack;
import cam72cam.mod.math.Vec3i;
import cam72cam.mod.serialization.StrictTagMapper;
import cam72cam.mod.serialization.TagField;
import cam72cam.mod.world.World;
import de.poizzy.luaj.LuaValue;

import java.util.OptionalDouble;
import java.util.UUID;

public abstract class Locomotive extends FreightTank{
	public int brakeCooldown;
	
	@TagField("deadMansSwitch")
	private boolean deadMansSwitch;
	private int deadManChangeTimeout;

	@TagSync
	@TagField("THROTTLE")
	private float throttle = 0;

	@TagSync
	@TagField("REVERSER")
	private float reverser = 0;

	@TagSync
	@TagField("AIR_BRAKE")
	private float trainBrakePosition = 0;
	private float trainBrakeInternal = 0;
	public boolean trainBrakeDelta = false;
	
	private boolean fullBrake = false;
	private boolean emergencyBrake = false;
	
	@TagSync
	@TagField("EMERGENCY")
	private boolean emergency = false;
	
	// TODO How many decimal places?
    @TagSync(floatPrecision = 5)
    @TagField("MAIN_AIR_RESERVOIR")
    private float mainAirReservoir = !Config.ImmersionConfig.brakeMode.equals(BrakeMode.REALISTIC) ? 1 : 0;
    
    @TagSync
    @TagField("COMPRESSOR")
    private boolean isLowAir = false;

    @TagSync
    @TagField("COMPRESSOR_ACTIVE")
    public boolean compressorActive = true;

	@TagSync
	@TagField("HORN")
	protected int hornTime = 0;

	@TagSync
	@TagField(value = "HORN_PLAYER", mapper = StrictTagMapper.class)
	protected UUID hornPlayer = null;
	
	@TagSync
	@TagField(value = "HORN_PULL")
	public float hornPull;
	
	@TagSync
	@TagField("HORN_LOW")
	protected boolean hornLow = false;

	@TagSync
	@TagField("BELL")
	private int bellTime = 0;
	private boolean bellControl = false;

	private int bellKeyTimeout;

	@TagSync
	@TagField("cogging")
	private boolean cogging = false;

	@TagSync
    @TagField("slipping")
    public boolean slipping = false;
	
    @TagSync
    @TagField("sanding")
    public boolean isSanding = false;
    private boolean sandingKey = false;
    private int sandingKeyTimeout = 0;
    private int sandTime = 0;
    
    //Lua Start  
    @TagSync
    @TagField("localMaxSpeed")
    public double localMaxSpeed = -1;

    @TagSync
    @TagField("localTraction")
    public double localTraction = -1;

    @TagSync
    @TagField("localHorsepower")
    public double localHorsepower = -1;
    
    @TagSync
    @TagField("localWatt")
    public double localWatt = -1;
    
    // TODO Steam rework
    //@TagSync
    //@TagField("localPowerMultiplier")
    //public double localPowerMultiplier = -1;
    
    @TagSync
    @TagField("localTractiveEffort")
    public double localTractiveEffort = -1;
    
    //Lua End

	/*
	 * 
	 * Stock Definitions
	 * 
	 */
	
	@Override
	public LocomotiveDefinition getDefinition() {
		return super.getDefinition(LocomotiveDefinition.class);
	}

	/*
	 * 
	 * EntityRollingStock Overrides
	 */

	@Override
	public boolean openGui(Player player) {
		return false;
	}

	@Override
	public void handleKeyPress(Player source, KeyTypes key, boolean disableIndependentThrottle) {

		if (disableIndependentThrottle) {
			switch (key) {
				case THROTTLE_UP:
					key = KeyTypes.REVERSER_UP;
					break;
				case THROTTLE_ZERO:
					key = KeyTypes.REVERSER_ZERO;
					break;
				case THROTTLE_DOWN:
					key = KeyTypes.REVERSER_DOWN;
					break;
				case REVERSER_UP:
				case REVERSER_ZERO:
				case REVERSER_DOWN:
					return;
			}
        } else if (getDefinition().isLinkedBrakeThrottle()) {
            switch (key) {
                case THROTTLE_UP:
                    if (getTrainBrakePos() > 0) {
                        key = KeyTypes.TRAIN_BRAKE_DOWN;
                    }
                    break;
                case THROTTLE_ZERO:
                    setTrainBrake(0);
                    break;
                case THROTTLE_DOWN:
                    if (getThrottle() == 0) {
                        key = KeyTypes.TRAIN_BRAKE_UP;
                    }
                    break;
                case TRAIN_BRAKE_UP:
                case TRAIN_BRAKE_ZERO:
                case TRAIN_BRAKE_DOWN:
                    return;
            }
        }

		boolean linkThrottleReverser = forceLinkThrottleReverser() || disableIndependentThrottle;

		switch(key) {
			case HORN:
			case HORN_LOW:
			    setHorn(10, source.getUUID(), key == KeyTypes.HORN_LOW);
			    break;
			case BELL:
				if (this.getDefinition().toggleBell) {
					if (bellKeyTimeout == 0) {
						bellTime = bellTime != 0 ? 0 : 10;
						bellKeyTimeout = 10;
					}
				} else {
					setBell(10);
				}
            break;
		case THROTTLE_UP:
			setThrottle(getThrottle() + getThrottleDelta());
			break;
		case THROTTLE_ZERO:
			setThrottle(0f);
			break;
		case THROTTLE_DOWN:
			setThrottle(getThrottle() - getThrottleDelta());
			break;
		case REVERSER_UP:
			if (linkThrottleReverser) {
				float mixed = getThrottle() * (getReverser() >= 0 ? 1 : -1);
				if (mixed < 0) {
					setRealThrottle(-mixed - getThrottleDelta());
					setReverser(-1);
				} else {
					setRealThrottle(mixed + getThrottleDelta());
					setReverser(1);
				}
			} else {
				setReverser(getReverser() + getReverserDelta());
			}
			break;
		case REVERSER_ZERO:
			if (linkThrottleReverser) {
				setRealThrottle(0);
			}
			setReverser(0f);
			break;
		case REVERSER_DOWN:
			if (linkThrottleReverser) {
				float mixed = getThrottle() * (getReverser() >= 0 ? 1 : -1);
				if (mixed > 0) {
					setRealThrottle(mixed - getThrottleDelta());
					setReverser(1);
				} else {
					setRealThrottle(-mixed + getThrottleDelta());
					setReverser(-1);
				}
			} else {
				setReverser(getReverser() - getReverserDelta());
			}
			break;
		case TRAIN_BRAKE_UP:
		    if (emergencyBrake) {
		        break;
		    }

		    float current = getTrainBrakePos() + getBrakeDelta();
		    if (!fullBrake) {
		        if (current >= 1.0f) {
		            setTrainBrake(0.99f);
		            fullBrake = true;
		            brakeCooldown = 20;
		            break;
		        }
                if (hasBrakeNotches()) {
                    if (brakeCooldown > 0) {
                        break;
                    }
                    brakeCooldown = 3;
                }
		        setTrainBrake(current);
		        break;
		    }
            if (brakeCooldown > 0) {
                break;
            }
		    setTrainBrake(1f);
		    fullBrake = false;
		    emergencyBrake = true;
		    break;
		case TRAIN_BRAKE_ZERO:
			setTrainBrake(0f);
			emergencyBrake = false;
			fullBrake = false;
			break;
		case TRAIN_BRAKE_DOWN:
		    if (hasBrakeNotches()) {
	            if (brakeCooldown > 0) {
	                break;
	            }
                brakeCooldown = 3;
            }
			setTrainBrake(getTrainBrakePos() - getBrakeDelta());
			fullBrake = false;
            emergencyBrake = false;
			break;
		case DEAD_MANS_SWITCH:
			if (deadManChangeTimeout == 0 && getWorld().isServer) {
				deadMansSwitch = !deadMansSwitch;
				if (deadMansSwitch) {
					source.sendMessage(ChatText.DEADMANS_SWITCH_ENABLED.getMessage());
				} else {
					source.sendMessage(ChatText.DEADMANS_SWITCH_DISABLED.getMessage());
				}
				this.deadManChangeTimeout = 5;
			}
			break;
		case SANDING:
            if (sandingKeyTimeout == 0) {
                sandingKey = !sandingKey;
                sandingKeyTimeout = 5;
                
                getDefinition().getModel().getControls(ModelComponentType.SANDING_CONTROL_X).stream().forEach(c -> setControlPosition(c, sandingKey ? 1 : 0));
            }
            break;
		default:
			super.handleKeyPress(source, key, disableIndependentThrottle);
		}
	}

	protected boolean forceLinkThrottleReverser() {
		return false;
	}


	protected float getReverserDelta() {
		return 1f / getDefinition().getReverserNotches();
	}

	public void onDrag(Control<?> component, double newValue) {
		super.onDrag(component, newValue);
		//System.out.println("DRAG " + component + ": "+ getControlPosition(component));
		switch (component.part.type) {
			case THROTTLE_X:
				setThrottle(getControlPosition(component));
				break;
			case TRAIN_BRAKE_X:
				if (getDefinition().isLinearTrainBrakeControl()) {
				    float controlPos = getControlPosition(component);
                    if (controlPos < 1.0f) {
                        emergencyBrake = false;
                        fullBrake = false;
                    }
		            if (emergencyBrake) {
		                break;
		            }

		            if (!fullBrake) {
		                if (controlPos >= 1.0f) {
		                    setTrainBrake(0.99f);
		                    fullBrake = true;
		                    brakeCooldown = 20;
		                    break;
		                }
		                setTrainBrake(controlPos);
		                break;
		            }
		            if (brakeCooldown > 0) {
		                break;
		            }
		            setTrainBrake(1f);
		            fullBrake = false;
		            emergencyBrake = true;
				}
				break;
			case REVERSER_X:
				setReverser((0.5f-getControlPosition(component))*2);
				break;
			case THROTTLE_BRAKE_X:
				// value 0     0.5     1
				// throt 0      0      1
				// brake 1      0      0
				setTrainBrake(1 - getControlPosition(component)*2);
				setThrottle(getControlPosition(component)*2 - 1);
				break;
            case COMPRESSOR_CONTROL_X:
                compressorActive = getControlPosition(component) > 0.5f;
                break;
		}
	}

	// TODO switch case
	@Override
	public void onDragRelease(Control<?> control) {
	    super.onDragRelease(control);
		if (control.part.type.equals(ModelComponentType.TRAIN_BRAKE_X) && !getDefinition().isLinearTrainBrakeControl()) {
		    setControlPosition(control, 0.5f);
		} else if (control.part.type.equals(ModelComponentType.COMPRESSOR_CONTROL_X)) {
            compressorActive = getControlPosition(control) > 0.5f;
		} else if (control.part.type.equals(ModelComponentType.EMERGENCY_X)) {
			setEmergency(getControlPosition(control) > 0.5);
		}
	}

	@Override
	protected float defaultControlPosition(Control<?> control) {
		switch (control.part.type) {
			case THROTTLE_BRAKE_X:
			case REVERSER_X:
				return 0.5f;
			case TRAIN_BRAKE_X:
				return getDefinition().isLinearTrainBrakeControl() ? 0 : 0.5f;
			case COMPRESSOR_CONTROL_X:
			    return 1;
			default:
				return super.defaultControlPosition(control);
		}
	}

    @Override
    public boolean playerCanDrag(Player player, Control<?> control) {
        if (!super.playerCanDrag(player, control)) {
        	return false;
		}
        switch (control.part.type) {
			case THROTTLE_X:
			case REVERSER_X:
			case TRAIN_BRAKE_X:
			case THROTTLE_BRAKE_X:
			case BELL_CONTROL_X:
			case WHISTLE_CONTROL_X:
			case HORN_CONTROL_X:
			case ENGINE_START_X:
			case SANDING_CONTROL_X:
			case COMPRESSOR_CONTROL_X:
				return player.hasPermission(Permissions.LOCOMOTIVE_CONTROL);
			default:
				return true;
		}
    }

    public ClickResult onClick(Player player, Player.Hand hand) {
		if (player.getHeldItem(hand).is(IRItems.ITEM_RADIO_CONTROL_CARD) && player.hasPermission(Permissions.LOCOMOTIVE_CONTROL)) {
			if (getWorld().isClient) {
				return ClickResult.ACCEPTED;
			}
			if(this.gauge.isModel() || this.getDefinition().getRadioCapability() || !Config.ConfigBalance.RadioEquipmentRequired) {
				ItemRadioCtrlCard.Data data = new ItemRadioCtrlCard.Data(player.getHeldItem(hand));
				if (player.isCrouching()) {
					player.sendMessage(data.linked == null ? ChatText.RADIO_NOLINK.getMessage() : ChatText.RADIO_UNLINK.getMessage());
					data.linked = null;
				} else {
					player.sendMessage(data.linked == null ? ChatText.RADIO_LINK.getMessage() : ChatText.RADIO_RELINK.getMessage());
					data.linked = this.getUUID();
				}
				data.write();
			}
			else {
				player.sendMessage(ChatText.RADIO_CANT_LINK.getMessage(this.getDefinition().name()));
			}
			return ClickResult.ACCEPTED;
		}
		if (player.getHeldItem(hand).is(IRItems.ITEM_WIRELESS_REMOTECONTROL ) && player.hasPermission(Permissions.LOCOMOTIVE_CONTROL)) {
            if (getWorld().isClient) {
                return ClickResult.ACCEPTED;
            }
            if(this.gauge.isModel() || this.getDefinition().getRadioCapability() || !Config.ConfigBalance.RadioEquipmentRequired) {
                ItemWirelessRemoteControl.Data data = new ItemWirelessRemoteControl.Data(player.getHeldItem(hand));
                if (player.isCrouching()) {
                    player.sendMessage(data.linked == null ? ChatText.WIRELESS_REMOTECONTROL_NOLINK.getMessage() : ChatText.WIRELESS_REMOTECONTROL_UNLINK.getMessage());
                    data.linked = null;
                } else {
                    player.sendMessage(data.linked == null ? ChatText.WIRELESS_REMOTECONTROL_LINK.getMessage() : ChatText.WIRELESS_REMOTECONTROL_RELINK.getMessage());
                    data.linked = this.getUUID();
                }
                data.write();
            } else {
                player.sendMessage(ChatText.WIRELESS_REMOTECONTROL_CANTLINK.getMessage(this.getDefinition().name()));;
            }
            return ClickResult.ACCEPTED;
        }
		return super.onClick(player, hand);
	}

    @Override
	public boolean canFitPassenger(Entity passenger) {
		if (passenger instanceof Player && !((Player) passenger).hasPermission(Permissions.BOARD_LOCOMOTIVE)) {
			return false;
		}
		return super.canFitPassenger(passenger);
	}

	@Override
	public void onTick() {
		super.onTick();
		
		if (getWorld().isServer) {
			sync.setInterval(5);
			for (Control<?> control : getDefinition().getModel().getControls(ModelComponentType.TRAIN_BRAKE_X)) {
				// Logic duplicated in Readouts#setValue
				if (!getDefinition().isLinearTrainBrakeControl()) {
					setTrainBrake(MathUtil.clamp(getTrainBrakePos() + (getControlPosition(control) - 0.5f) / 8, 0, 1));
				}
			}

			if (deadManChangeTimeout > 0) {
				deadManChangeTimeout -= 1;
			}
			if (bellKeyTimeout > 0) {
				bellKeyTimeout--;
			}
		    if (brakeCooldown > 0) {
		        brakeCooldown--;
		    }
			
			if (deadMansSwitch && !this.getCurrentSpeed().isZero()) {
				boolean hasDriverOnTrain = getTrain().stream()
											 .filter(t -> t instanceof Locomotive || t instanceof Tender)
											 .flatMap(t -> t.getPassengers().stream())
											 .anyMatch(Entity::isPlayer);
				if (!hasDriverOnTrain) {
					this.setThrottle(0);
					this.setTrainBrake(1);
				}
			}
			if (emergency) {
				this.setThrottle(0);
				this.setTrainBrake(1);
			}
			if (hornTime > 0) {
				hornTime--;
			} else if (hornPlayer != null) {
				hornPlayer = null;
			}
			if (hornTime == 0) {
				hornPull = 0;
			}
			OptionalDouble control = getDefinition().getModel().getControls(ModelComponentType.BELL_CONTROL_X).stream().mapToDouble(this::getControlPosition).max();
			if (control.isPresent() && control.getAsDouble() > 0) {
				bellTime = 10;
				bellControl = true;
			}
			if (bellTime > 0 && (!this.getDefinition().toggleBell || bellControl)) {
				bellTime--;
				if (bellTime == 0) {
					bellControl = false;
				}
			}
			
            setControlPosition("REVERSERFORWARD", getReverser() > 0 ? 1 : 0);
            setControlPosition("REVERSERNEUTRAL", getReverser() == 0 ? 1 : 0);
            setControlPosition("REVERSERBACKWARD", getReverser() < 0 ? 1 : 0);
            
            if (getDefinition().isCog() && getTickCount() % 20 == 0) {
                SimulationState state = getCurrentState();
                if (state != null) {
                    ITrack found = MovementTrack.findTrack(getWorld(), state.couplerPositionFront, state.yaw, gauge.value());
                    if (found instanceof TileRailBase) {
                        TileRailBase onTrack = (TileRailBase) found;
                        cogging = onTrack.isCog();
                    }
                }
            }           
            
            // Compressor
            if (providesElectricalPower()) {
                raiseMainAirReservoir();
            }
            
            if (!providesElectricalPower() && getTrainBrakePos() == 1 && getMainAirReservoir() > 0) {
                mainAirReservoir(-0.001f);
            }
		}

        this.distanceTraveled += simulateWheelSlip();
        
        isSanding = (sandingKey || isSandingWidgetActive()) && !(this instanceof HandCar);
        if (sandingKeyTimeout > 0) {
            sandingKeyTimeout--;
        }
        
        if (getWorld().isClient) {
            if (isSanding) {
                ItemStack stack = this.cargoItems.get(2);
                if (sandTime == 0) {
                    stack.setCount(stack.getCount() - 1);
                    sandTime = maxSandTime();
                }
                if (stack.getCount() > 0 || !Config.isFuelRequired(gauge)) {
                    sandTime--;
                }
            }
            
            if (getTickCount() % 10 == 0) {
                trainBrakeDelta();
            }
        }
	}
    
    public float getSandTimePercentage() {
        return (float) sandTime / maxSandTime();
    }
    
    private int maxSandTime() {
        return 1000 * Config.ConfigBalance.SandEfficiency;
    }
	
    public double speedPercent(Speed speed) {
        return Math.abs(speed.metric() / getDefinition().getMaxSpeed(gauge).metric());
    }
	@Override
	public Speed getCurrentSpeed() {
	    return slipping ? Speed.fromMinecraft((super.getCurrentSpeed().minecraft()
	            + simulateWheelSlip())) : super.getCurrentSpeed();
	}
	
	@Override
	public Speed getRealSpeed() {
		return super.getCurrentSpeed();
	}

	/** Force applied between the wheels and the rails */
	public abstract double getAppliedTractiveEffort(Speed speed);

	/** Maximum force that can be between the wheels and the rails before it slips */
	protected final double getStaticTractiveEffort() {        
        return getDefinition().getStartingTractionNewtons(gauge)
                * Config.ConfigBalance.tractionMultiplier * adhesionCoefficient();
    }
	
	public float adhesionCoefficient() {
        float adhMult = 1;
        World world = getWorld();
        Vec3i blockPos = getBlockPosition();
        if (world.isPrecipitating() && world.canSeeSky(blockPos)) {
            if (world.isRaining(blockPos))
                adhMult *= 0.7f;
            if (world.isSnowing(blockPos))
                adhMult *= 0.35f;
        }
        if (isSanding)
            adhMult *= 3;
        if (slipping)
            adhMult *= 0.5f;
        return adhMult;
    }
	
    protected double simulateWheelSlip() {
        double appliedTractiveEffort = Math.abs(getAppliedTractiveEffort(super.getCurrentSpeed()));
        double staticTractiveEffort = getStaticTractiveEffort();
        slipping = appliedTractiveEffort > staticTractiveEffort;

        if (cogging || !slipping)
            return 0;

        double adhesionFactor = appliedTractiveEffort / staticTractiveEffort;
        return Math.copySign((adhesionFactor) / 5, getReverser());
    }

    public double getTractiveEffortNewtons(Speed speed) {
        if (!this.isBuilt()
                || Math.abs(speed.minecraft()) > this.getDefinition().getMaxSpeed(gauge).minecraft()
                        && this.getDefinition().isSpeedLimiter())
            return 0;

        double appliedTractiveEffort = getAppliedTractiveEffort(speed);

        if (slipping) {
            appliedTractiveEffort *= 0.5;
        }
        return appliedTractiveEffort;
    }
    
    public float getCurrentTractiveEffort() {
        return (float) Math.min(1, Math.abs((getAppliedTractiveEffort(super.getCurrentSpeed()) / getDefinition().getScriptedStartingTractionNewtons(gauge, this))));
    }
    
    public void setCurrentTractiveEffort(double effort) {
        localTractiveEffort = effort;
    }
    
	@Override
	public float getBrakeSystemEfficiency() {
		if (cogging) {
			return 10;
		}
		return super.getBrakeSystemEfficiency();
	}

	@Override
	public float getBrakeAdhesionEfficiency() {
		if (cogging) {
			return 10;
		}
		return super.getBrakeAdhesionEfficiency();
	}
	/*
	 * 
	 * Misc Helper functions
	 */

	protected void copySettings(EntityRollingStock stock, boolean direction) {
		if (stock instanceof Locomotive) {
		    if (((Locomotive)stock).getDefinition().muliUnitCapable) {
		        ((Locomotive) stock).setRealThrottle(this.getThrottle());
		        ((Locomotive) stock).setRealReverser(this.getReverser() * (direction ? 1 : -1));
		    }
		}
	}
	
   protected void copyBrakeSetting(EntityRollingStock stock, boolean direction) {
        if (stock instanceof Locomotive) {
            ((Locomotive) stock).setRealTrainBrake(this.getTrainBrakePos());
        }
    }

	public float getThrottle() {
		return throttle;
	}
	public void setThrottle(float newThrottle) {
		setRealThrottle(newThrottle);
		if (this.getDefinition().muliUnitCapable) {
			this.mapTrain(this, true, false, this::copySettings);
		}
	}
	
	protected void setRealThrottle(float throttle) {
		float newThrottle = MathUtil.clamp(throttle, 0, 1);
		if (this.getThrottle() != newThrottle) {
		    getDefinition().getModel().getControls(ModelComponentType.THROTTLE_X).stream().forEach(c -> setControlPosition(c, newThrottle));
			this.throttle = newThrottle;
			getDefinition().getModel().getControls(ModelComponentType.THROTTLE_BRAKE_X).stream().forEach(c -> setControlPosition(c, getThrottle() / 2 + (1 - getTrainBrakePos()) / 2));
		}
	}
	
	public float getThrottleDelta() {
	    return 1f / getDefinition().getThrottleNotches();
	}
	
	public float getBrakeDelta() {
	    return 1f / (hasBrakeNotches() ? (float) getDefinition().getBrakeNotches() : 25f);
	}
	
	public boolean hasBrakeNotches() {
	    return getDefinition().getBrakeNotches() != 0;
	}

	public float getReverser() {
		return reverser;
	}
	public void setReverser(float newReverser) {
		setRealReverser(newReverser);
		if (this.getDefinition().muliUnitCapable) {
			this.mapTrain(this, true, false, this::copySettings);
		}
	}
	private void setRealReverser(float reverser){
		float newReverser = MathUtil.clamp(reverser, -1, 1);

		if (this.getReverser() != newReverser) {
		    getDefinition().getModel().getControls(ModelComponentType.REVERSER_X).stream().forEach(c -> setControlPosition(c, newReverser / -2 + 0.5f));
			this.reverser = newReverser;
		}
	}
	
	public void setHorn(int val, UUID uuid) {
	    setHorn(val, uuid, false);
	}

	public void setHorn(int val, UUID uuid, boolean isLow) {
		if (uuid == null) {
			// Legacy API
			hornPull = 1;
		}

		if (hornPlayer == null && uuid != null) {
			hornPlayer = uuid;
		}
		if (hornPlayer == null || hornPlayer.equals(uuid)) {
			hornTime = val;
			hornLow = isLow;
		}
	}

	public void setHorn(int time, float value) {
		hornTime = time;
		hornPull = value;
		hornLow = false;
	}
	
	public void setHorn(int time, float value, boolean isLow) {
	    setHorn(time, value);
        hornLow = isLow;
    }

	public int getHornTime() {
		return hornTime;
	}
	
	public boolean isHornLow() {
	    return hornLow;
	}

	public Entity getHornPlayer() {
		for (Entity pass : getPassengers()) {
			if (pass.getUUID().equals(hornPlayer)) {
				return pass;
			}
		}
		return null;
	}

	public float getHornPull() {
		if (getHornPlayer() != null) {
			return (getHornPlayer().getRotationPitch() + 90) / 180;
		}
		double control = getDefinition().getModel().getControls(ModelComponentType.WHISTLE_CONTROL_X).stream()
		        .mapToDouble(this::getControlPosition).max().orElse(0);

		return Math.max((float)control, hornPull);
	}

	public float getTrainBrakePos() {
		return trainBrakePosition;
	}
	
	public void setTrainBrake(float newTrainBrake) {
		setRealTrainBrake(newTrainBrake);
		this.mapTrain(this, true, false, this::copyBrakeSetting);
	}
	
	private void setRealTrainBrake(float trainBrake) {
		float newTrainBrake = MathUtil.clamp(trainBrake, 0, 1);
		if (this.getTrainBrakePos() != newTrainBrake) {
			if (getDefinition().isLinearTrainBrakeControl()) {
			    getDefinition().getModel().getControls(ModelComponentType.TRAIN_BRAKE_X).stream().forEach(c -> setControlPosition(c, newTrainBrake));
			}
			this.trainBrakePosition = newTrainBrake;
            getDefinition().getModel().getControls(ModelComponentType.THROTTLE_BRAKE_X).stream().forEach(c -> setControlPosition(c, getThrottle() / 2 + (1 - getTrainBrakePos()) / 2));
		}
	}
	
	public float getMainAirReservoir() {
        return mainAirReservoir;
    }

    public boolean isLowAir() {
        return isLowAir;
    }

    private void raiseMainAirReservoir() {
        if (getDefinition().isCabCar()) {
            return;
        }
        if (!getDefinition().hasCompressor()) {
            mainAirReservoir = 1;
            return;
        }
        if (!compressorActive) {
            return;
        }
        if (!isLowAir() && getMainAirReservoir() < 0.85) {
            isLowAir = true;
        } else if (isLowAir() && getMainAirReservoir() >= 1.0) {
            isLowAir = false;
        }
        if (!isLowAir()) {
            return;
        }
        mainAirReservoir(0.0005f);
    }
    
    public void mainAirReservoir(float pressureDelta) {
        float newMainReservoir = getMainAirReservoir() + pressureDelta;
        newMainReservoir = Math.min(1, Math.max(0, newMainReservoir));
        mainAirReservoir = newMainReservoir;
    }
    
    // Client-side only
    public void trainBrakeDelta() {
        float brakePressure = getBrakePressure();
        if (brakePressure < this.trainBrakeInternal) {
            trainBrakeDelta = true;
        } else {
            trainBrakeDelta = false;
        }
        this.trainBrakeInternal = brakePressure;
    }

	public int getBell() {
		return bellTime;
	}
	
	public void setBell(int newBell) {
		this.bellTime = newBell;
	}

	public abstract boolean providesElectricalPower();

	@Override
	public boolean hasElectricalPower() {
		return super.hasElectricalPower() || providesElectricalPower();
	}

	public float ambientTemperature() {
	    // null during registration
		return internal != null ? getWorld().getTemperature(getBlockPosition()) : 0f;
	}
	
    public boolean isSandingWidgetActive() {
        return getDefinition().getModel().getControls(ModelComponentType.SANDING_CONTROL_X).stream().anyMatch(c -> getControlPosition(c) > 0.5f);
    }

    public void setSanding(boolean sanding) {
        isSanding = sanding;
    }
    
    public void setEmergency(boolean emergency) {
        this.emergency = emergency;
    	if (emergency) {
        	setThrottle(0);
        	setTrainBrake(1);
        	if (!getCurrentSpeed().isZero()) {
        		setSanding(true);
        	} else {
        		setSanding(false);
        	}
    	}
	}
    
    public boolean getEmergency() {
    	return emergency;
    }
    
    public LuaValue getPerformance(LuaValue type) {
        String strType = type.tojstring();
        switch (strType) {
            case "max_speed_kmh":
                return LuaValue.valueOf(this.localMaxSpeed == -1 ? getDefinition().getMaxSpeed(gauge).metric() : this.localMaxSpeed);
            case "watt":
                return LuaValue.valueOf(this.localWatt == -1 ? getDefinition().getWatt(gauge) : this.localWatt);
            case "traction":
                return LuaValue.valueOf(this.localTraction == -1 ? getDefinition().getStartingTractionNewtons(gauge) : this.localTraction);
            // TODO Steam Rework
            //case "power_multiplier":
            //    return LuaValue.valueOf(this.localPowerMultiplier == -1 ? this.getDefinition().getPowerMultiplier() : this.localPowerMultiplier);
            default:
                return LuaValue.valueOf(0);
        }
    }

    public void setPerformance(LuaValue performanceType, LuaValue val) {
        String type = performanceType.tojstring();
        double newValue = val.todouble();
        switch (type) {
            case "max_speed_kmh":
                this.localMaxSpeed = newValue;
                break;
            case "watt":
                this.localWatt = newValue;
                break;
            case "tractive_effort_lbf":
                this.localTraction = newValue;
                break;
            case "horsepower":
                this.localHorsepower = newValue;
                break;
            // TODO Steam rework
            //case "power_multiplier":
            //    this.localPowerMultiplier = newValue;
            //    break;
        }
    }
    
	public RemoteControlData getRemoteControlData() {
		RemoteControlData data = new RemoteControlData();
		
        data.throttle = getThrottle();
        data.brakePressure = getBrakePressure();
        data.indBrake = getIndependentBrake();
        data.reverser = getReverser();
        data.speed = getCurrentSpeed();
        data.emergency = getEmergency();
        data.horn = hornPull;
        data.sanding = sandingKey;
        data.tractiveEffort = getCurrentTractiveEffort();
        data.brakeCylPressure = getBrakeCylinderPressure();
        data.engine = getEngineState();

	    return data;
	}
}
