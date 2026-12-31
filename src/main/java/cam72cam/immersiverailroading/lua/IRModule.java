package cam72cam.immersiverailroading.lua;

import cam72cam.immersiverailroading.ConfigSound;
import cam72cam.immersiverailroading.ImmersiveRailroading;
import cam72cam.immersiverailroading.entity.*;
import cam72cam.immersiverailroading.gui.overlay.Readouts;
import cam72cam.immersiverailroading.gui.overlay.Stat;
import cam72cam.immersiverailroading.library.unit.PressureDisplayType;
import cam72cam.immersiverailroading.library.unit.SpeedDisplayType;
import cam72cam.immersiverailroading.library.unit.TemperatureDisplayType;
import cam72cam.immersiverailroading.net.SoundPacket;
import cam72cam.mod.ModCore;
import cam72cam.mod.math.Vec3d;
import cam72cam.mod.resource.Identifier;
import de.poizzy.luaj.LuaTable;
import de.poizzy.luaj.LuaValue;
import de.poizzy.luaj.annotations.LuaFunction;
import de.poizzy.luaj.lib.LuaModule;

import java.util.*;

import static de.poizzy.luaj.LuaValue.*;

public class IRModule implements LuaModule {
    private final EntityScriptableRollingStock stock;
    private LuaValue env;

    public IRModule(EntityScriptableRollingStock stock) {
        this.stock = stock;
    }

    @Override
    public String name() {
        return "IR";
    }

    @Override
    public void init(LuaTable self, LuaValue name, LuaValue env) {
        this.env = env;
    }

    @LuaFunction
    public LuaValue setCG(LuaValue ctrl, LuaValue value) {
        String control = ctrl.tojstring();
        float val = value.tofloat();

        stock.setControlPosition(control, val);
        return NIL;
    }

    @LuaFunction
    public LuaValue getCG(LuaValue control) {
        float pos = stock.getControlPosition(control.tojstring());
        return LuaValue.valueOf(pos);
    }

    @LuaFunction
    public LuaValue getPaint() {
        return LuaValue.valueOf(stock.getTexture());
    }

    @LuaFunction
    public LuaValue setPaint(LuaValue textureName) {
        stock.setTexture(textureName.tojstring());
        return NIL;
    }

    @LuaFunction
    public LuaValue getReadout(LuaValue readout) {
        Readouts readouts = Readouts.valueOf(readout.tojstring().toUpperCase());
        float value = readouts.getValue(stock);
        return LuaValue.valueOf(value);
    }
    
    @LuaFunction
    public LuaValue getStat(LuaValue stat) {
        Stat stats = Stat.valueOf(stat.tojstring().toUpperCase());
        String value = stats.getValue(stock);
        return LuaValue.valueOf(value);
    }
    
    @LuaFunction
    public LuaValue getStat(LuaValue stat, LuaValue digit) {
        Stat stats = Stat.valueOf(stat.tojstring().toUpperCase());
        String value = stats.getValue(stock, digit.toint());
        return LuaValue.valueOf(value);
    }
    
    @LuaFunction
    public LuaValue setPerformance(LuaValue performanceType, LuaValue val) {
        if (stock instanceof Locomotive loco) {
            loco.setPerformance(performanceType, val);
        }
        return NIL;
    }

    @LuaFunction
    public LuaValue getPerformance(LuaValue type) {
        if (stock instanceof Locomotive loco) {
            return loco.getPerformance(type);
        }
        return LuaValue.valueOf(0);
    }

    @LuaFunction
    public LuaValue couplerEngaged(LuaValue position, LuaValue engaged) {
        EntityCoupleableRollingStock.CouplerType type = EntityCoupleableRollingStock.CouplerType.valueOf(position.tojstring().toUpperCase());
        stock.setCouplerEngaged(type, engaged.toboolean());
        return NIL;
    }

    @LuaFunction
    public LuaValue setThrottle(LuaValue value) {
        if (stock instanceof Locomotive loco) {
            loco.setThrottle(value.tofloat());
        }
        return NIL;
    }

    @LuaFunction
    public LuaValue getThrottle() {
        if (stock instanceof Locomotive loco) {
            return LuaValue.valueOf(loco.getThrottle());
        }
        return LuaValue.valueOf(0);
    }

    @LuaFunction
    public LuaValue setReverser(LuaValue value) {
        if (stock instanceof Locomotive loco) {
            loco.setReverser(value.tofloat());
        }
        return NIL;
    }

    @LuaFunction
    public LuaValue getReverser() {
        if (stock instanceof Locomotive loco) {
            return LuaValue.valueOf(loco.getReverser());
        }
        return LuaValue.valueOf(0);
    }

    @LuaFunction
    public LuaValue setTrainBrake(LuaValue value) {
        if (stock instanceof Locomotive loco) {
           loco.setTrainBrake(value.tofloat());
        }
        return NIL;
    }

    @LuaFunction
    public LuaValue getTrainBrake() {
        if (stock instanceof Locomotive loco) {
            float brake = loco.getTrainBrakePos();
            return LuaValue.valueOf(brake);
        }
        return (LuaValue.valueOf(0));
    }

    @LuaFunction
    public LuaValue setIndependentBrake(LuaValue value) {
        stock.setIndependentBrake(value.tofloat());
        return NIL;
    }

    @LuaFunction
    public LuaValue getIndependentBrake() {
        return LuaValue.valueOf(stock.getIndependentBrake());
    }

    @LuaFunction
    public LuaValue setGlobal(LuaValue control, LuaValue value) {
        stock.mapTrain(stock, false, stock -> stock.setControlPosition(control.tojstring(), value.tofloat()));
        return NIL;
    }
    
    @LuaFunction
    public LuaValue setDynamicBrake(LuaValue value) {
        if (stock instanceof LocomotiveDiesel diesel) {
            diesel.setDynamicBrake(value.tofloat());
        }
        return NIL;
    }
    
    @LuaFunction
    public LuaValue getDynamicBrake() {
        if (stock instanceof LocomotiveDiesel diesel) {
            return LuaValue.valueOf(diesel.getDynamicBrake());
        }
        return LuaValue.valueOf(0);
    }
    
    @LuaFunction
    public LuaValue setHandBrake(LuaValue value) {
        stock.setHandBrake(value.tofloat());
        return NIL;
    }

    @LuaFunction
    public LuaValue getHandBrake() {
        return LuaValue.valueOf(stock.getHandBrake());
    }
    
    @LuaFunction
    public LuaValue setSanding(LuaValue value) {
        if (stock instanceof Locomotive loco) {
            loco.setSanding(value.toboolean());
        }
        return NIL;
    }
    
    @LuaFunction
    public LuaValue isSanding() {
        if (stock instanceof Locomotive loco) {
            return LuaValue.valueOf(loco.isSanding);
        }
        return LuaValue.valueOf(false);
    }

    @LuaFunction
    public LuaValue setTractiveEffort(LuaValue value) {
        if (stock instanceof Locomotive loco) {
            loco.setCurrentTractiveEffort(value.tofloat());
        }
        return NIL;
    }
    
    @LuaFunction
    public LuaValue getTractiveEffort() {
        if (stock instanceof Locomotive loco) {
            return LuaValue.valueOf(loco.getCurrentTractiveEffort());
        }
        return LuaValue.valueOf(0);
    }


    @LuaFunction
    public LuaValue setTag(LuaValue tag) {
        stock.setEntityTag(tag.tojstring());
        return NIL;
    }

    @LuaFunction
    public LuaValue getTag() {
        return LuaValue.valueOf(stock.tag);
    }

    @LuaFunction
    public LuaTable getTrainConsist() {
        List<EntityCoupleableRollingStock> train = stock.getTrain();

        LuaTable consist = new LuaTable();

        for (EntityCoupleableRollingStock rollingStock : train) {
            LuaTable stockTable = new LuaTable();

            stockTable.set("UUID", LuaValue.valueOf(stock.getUUID().toString()));
            stockTable.set("coupledFront", LuaValue.valueOf(stock.coupledFront.toString()));
            stockTable.set("coupledBack", LuaValue.valueOf(stock.coupledBack.toString()));

            consist.set(rollingStock.getDefinitionID(), stockTable);
        }

        return consist;
    }
    
    @LuaFunction
    public LuaTable getTrain() {
        Collection<EntityCoupleableRollingStock.DirectionalStock> train = stock.getDirectionalTrain(false);

        LuaTable consist = new LuaTable();

        int i = 1;
        for (EntityCoupleableRollingStock.DirectionalStock rollingStock : train) {
            LuaTable stockTable = new LuaTable();

            stockTable.set("UUID", LuaValue.valueOf(rollingStock.stock().getUUID().toString()));
            //stockTable.set("stock", ((EntityScriptableRollingStock) rollingStock.stock()).getGlobals()); // TODO replacement
            stockTable.set("ID", LuaValue.valueOf(rollingStock.stock().getDefinitionID()));
            stockTable.set("coupledFront", rollingStock.stock().coupledFront != null ? LuaValue.valueOf(rollingStock.stock().coupledFront.toString()) : LuaValue.NIL);
            stockTable.set("coupledBack", rollingStock.stock().coupledBack != null ? LuaValue.valueOf(rollingStock.stock().coupledBack.toString()) : LuaValue.NIL);
            stockTable.set("flipped", LuaValue.valueOf(!rollingStock.direction()));

            consist.set(i++, stockTable);
        }

        return consist;
    }

    @LuaFunction
    public LuaValue isTurnedOn() {
        return LuaValue.valueOf(stock.getEngineState());
    }

    @LuaFunction
    public LuaValue engineStartStop(LuaValue bool) {
       if (stock instanceof LocomotiveDiesel diesel) {
           diesel.setTurnedOn(bool.toboolean());
       }
       return NIL;
    }

    public LuaValue newParticle() {
        // Currently Disabled
        return NIL;
    }

    @LuaFunction
    public LuaValue getStockPosition() {
        return VectorModule.convertToLua(stock.getPosition(), env);
    }

//    @LuaFunction
//    public LuaValue getStockMatrix() {
//        return ScriptVectorUtil.constructMatrix4Table(stock.getModelMatrix());
//    }
    
    @LuaFunction
    public LuaValue isCoupled(LuaValue position) { //IR.isCoupled("front"/"back")
        EntityCoupleableRollingStock.CouplerType positionType = EntityCoupleableRollingStock.CouplerType.valueOf(position.tojstring().toUpperCase());

        return LuaValue.valueOf(stock.isCoupled(positionType));
    }

    @LuaFunction
    public LuaTable getCoupled(LuaValue type) {
        LuaTable table = new LuaTable();
        String sType = type.tojstring();

        EntityCoupleableRollingStock rollingStock = stock.getCoupled(EntityCoupleableRollingStock.CouplerType.valueOf(sType.toUpperCase()));
        if (rollingStock == null) {
            return LuaValue.tableOf(LuaValue.NILS); // Rolling Stock is null which makes me return NIL
        }
        EntityCoupleableRollingStock.CouplerType coupler = stock.getCouplerFor(rollingStock);
        UUID uuid = rollingStock.getUUID();
        String defID = rollingStock.getDefinitionID();
        String tag = rollingStock.tag;

        table.set("coupler", coupler.toString());
        table.set("uuid", uuid.toString());
        table.set("defID", defID);
        table.set("tag", tag);
        /*
        TODO replacement
        Globals globals = ((EntityScriptableRollingStock) rollingStock).getGlobals();
        if (globals == null) {
            table.set("stock", LuaValue.NIL); // Fill "stock" with Lua NIL to avoid Cascaded NPE
        } else {
            table.set("stock", globals);
        }
        */
        return table;
    }

    @LuaFunction
    public LuaValue isBuilt() {
        return LuaValue.valueOf(stock.isBuilt());
    }

    @LuaFunction
    public LuaValue playSound(LuaValue identifier, LuaValue luaPos, LuaValue volume) {
        Vec3d pos;
        if (luaPos != LuaValue.NIL) {
            Vec3d objPos = VectorModule.convertToJava(luaPos);
            pos = stock.getPosition().add(objPos);
        } else {
            pos = stock.getPosition();
        }

        if (volume == LuaValue.NIL) {
            volume = LuaValue.valueOf(1);
        }

        Identifier sound = new Identifier(ImmersiveRailroading.MODID, identifier.tojstring());

        if (!sound.canLoad()) {
            ModCore.error("[Lua] Sound file %s does not exist! Not playing sound.", sound.toString());
            return NIL;
        }

        new SoundPacket(sound, pos, stock.getVelocity(), volume.tofloat(), 1, 10, ConfigSound.SoundCategories.controls(), SoundPacket.PacketSoundCategory.SCRIPTED).sendToObserving(stock);
        return NIL;
    }

    @LuaFunction
    public LuaValue getObjectPos(LuaValue name) {
        Optional<String> object = stock.getDefinition().getModel().model.groups().stream().filter(s -> s.contains(name.toString())).findFirst();

        if (object.isEmpty()) {
            return LuaValue.NIL;
        }

        Vec3d center = stock.getDefinition().getModel().model.centerOfGroups(Collections.singletonList(object.get()));
        return VectorModule.convertToLua(center, env);
    }

    @LuaFunction
    public LuaValue getPassengerCount() {
        return LuaValue.valueOf(stock.getPassengerCount());
    }

    @LuaFunction
    public LuaValue isStockFlipped() {
        Collection<EntityCoupleableRollingStock.DirectionalStock> train = stock.getDirectionalTrain(false);

        boolean flipped = false;
        for (EntityCoupleableRollingStock.DirectionalStock directionalStock : train) {
            if (directionalStock.stock().getUUID().equals(stock.getUUID())) {
                flipped = !directionalStock.direction();
                break;
            }
        }

        return LuaValue.valueOf(flipped);
    }

    @LuaFunction
    public LuaValue getSpeed(LuaValue unit) {
        double kmh = stock.getCurrentSpeed().metric();
        if (unit.isnil()) {
            return LuaValue.valueOf(kmh);
        }
        SpeedDisplayType type = SpeedDisplayType.valueOf(unit.tojstring());
        return LuaValue.valueOf(type.convertFromKmh(kmh));
    }

    @LuaFunction
    public LuaValue getTemperature(LuaValue unit) {
        float temp;
        switch (stock) {
            case LocomotiveSteam steam -> temp = steam.getBoilerTemperature();
            case LocomotiveDiesel diesel -> temp = diesel.getEngineTemperature();
            default -> temp = 0;
        }

        if (unit.isnil()) {
            return valueOf(temp);
        }

        TemperatureDisplayType type = TemperatureDisplayType.valueOf(unit.tojstring());
        return valueOf(type.convertFromCelcius(temp));
    }
    
    // TODO consider unit
    @LuaFunction
    public LuaValue setBoilerTemperature(LuaValue temp) {
        if (stock instanceof LocomotiveSteam steam) {
            steam.setBoilerTemperature(temp.tofloat());
        }
        return NIL;
    }
    
    // TODO consider unit
    @LuaFunction
    public LuaValue getBoilerTemperature() {
        if (stock instanceof LocomotiveSteam steam) {
            LuaValue.valueOf(steam.getBoilerTemperature());
        }
        return LuaValue.valueOf(0);
    }

    @LuaFunction
    public LuaValue getBoilerPressure(LuaValue unit) {
        float pressure = 0.0f;
        if (stock instanceof LocomotiveSteam steam) {
            pressure = steam.getBoilerPressure();
        }

        if (unit.isnil()) {
            return valueOf(pressure);
        }

        PressureDisplayType type = PressureDisplayType.valueOf(unit.tojstring());

        return valueOf(type.convertFromPSI(pressure));
    }
    
    @LuaFunction
    public LuaValue setLiquidCargoAmount(LuaValue amount, LuaValue liquid) {
        if (stock instanceof FreightTank tank) {
            tank.setLiquidAmount(amount.toint(), liquid.toString());
        }
        return NIL;
    }
    
    @LuaFunction
    public LuaValue setBoilerPressure(LuaValue value) {
        if (stock instanceof LocomotiveSteam steam) {
            steam.setBoilerPressureBar(value.tofloat());  
        }
        return NIL;
    }
    
    @LuaFunction
    public LuaValue getBoilerPressure() {
        if (stock instanceof LocomotiveSteam steam) {
            return LuaValue.valueOf(steam.getBoilerPressure());
        }
        return LuaValue.valueOf(0);
    }
    
    @LuaFunction
    public LuaValue setMaxBoilerPressure(LuaValue value) {
        if (stock instanceof LocomotiveSteam steam) {
            steam.setMaxBoilerPressure(value.tofloat());
        }
        return NIL;
    }
    
    @LuaFunction
    public LuaValue getMaxBoilerPressure() {
        if (stock instanceof LocomotiveSteam steam) {
            return LuaValue.valueOf(steam.getMaxBoilerPSI());
        }
        return LuaValue.valueOf(0);
    }

    @LuaFunction
    public LuaValue isSliding() {
        return LuaValue.valueOf(stock.isSliding());
    }

    @LuaFunction
    public LuaValue getBrakePressure() {
        return LuaValue.valueOf(stock.getBrakePressure());
    }
    
    @LuaFunction
    public LuaValue setBrakeCylinderPressure(LuaValue value) {
        stock.setBrakeCylinderPressure(value.tofloat());
        return NIL;
    }
    
    @LuaFunction
    public LuaValue getBrakeCylinderPressure() {
        return LuaValue.valueOf(stock.getBrakeCylinderPressure());
    }
    
    @LuaFunction
    public LuaValue getCargoPercent() {
        if (stock instanceof Freight freight) {
            return LuaValue.valueOf(freight.getPercentCargoFull());
        }
        return LuaValue.valueOf(0);
    }
    
    @LuaFunction
    public LuaValue getLiquidCargoAmount() {
        if (stock instanceof FreightTank tank) {
            return LuaValue.valueOf(tank.getLiquidAmount());
        }
        return LuaValue.valueOf(0);
    }
    
    @LuaFunction
    public LuaValue getMaxLiquidCargoAmount() {
        if (stock instanceof FreightTank tank) {
            return LuaValue.valueOf(tank.getTankCapacity().MilliBuckets());
        }
        return LuaValue.valueOf(0);
    }
    
    @LuaFunction
    public LuaValue getLiquidCargoType() {
        if (stock instanceof FreightTank tank) {
            String type = tank.getLiquidType();
            return LuaValue.valueOf(type != null ? type : "");
        }
        return LuaValue.valueOf("");
    }

    @LuaFunction
    public LuaValue getWeight() {
        return LuaValue.valueOf(stock.getWeight());
    }
    
    @LuaFunction
    public LuaValue setBrakingWeight(LuaValue value) {
        stock.setBrakingWeight(value.todouble());
        return NIL;
    }
    
    @LuaFunction
    public LuaValue getBrakingWeight() {
        return LuaValue.valueOf(stock.getBrakingWeight());
    }
    
    @LuaFunction
    public LuaValue setBrakeCylinderRate(LuaValue value) {
        stock.setBrakeCylRate(value.tofloat());
        return NIL;
    }
    
    @LuaFunction
    public LuaValue setBrakeCylinderRate() {
        return LuaValue.valueOf(stock.getBrakeCylRate());
    }
    
    @LuaFunction
    public LuaValue getDistanceTraveled() {
        return LuaValue.valueOf(stock.distanceTraveledReal);
    }
    
    @LuaFunction
    public LuaValue setGuiText(LuaValue identifier, LuaValue value) {
        stock.setGuiText(identifier.tostring(), value.tostring());
        return NIL; 
    }

}
