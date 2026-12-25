package cam72cam.immersiverailroading;

import cam72cam.immersiverailroading.entity.*;
import cam72cam.immersiverailroading.entity.physics.chrono.ServerChronoState;
import cam72cam.immersiverailroading.gui.AugmentFilterGUI;
import cam72cam.immersiverailroading.gui.GlobalRailwayMap;
import cam72cam.immersiverailroading.gui.overlay.GuiBuilder;
import cam72cam.immersiverailroading.items.ItemPaintBrush;
import cam72cam.immersiverailroading.library.*;
import cam72cam.immersiverailroading.model.StockModel;
import cam72cam.immersiverailroading.multiblock.*;
import cam72cam.immersiverailroading.net.*;
import cam72cam.immersiverailroading.net.offline.*;
import cam72cam.immersiverailroading.registry.DefinitionManager;
import cam72cam.immersiverailroading.registry.EntityRollingStockDefinition;
import cam72cam.immersiverailroading.remote_control.RemoteControlData;
import cam72cam.immersiverailroading.remote_control.WirelessRemoteControlClient;
import cam72cam.immersiverailroading.remote_control.WirelessRemoteControlServer;
import cam72cam.immersiverailroading.render.SmokeParticle;
import cam72cam.immersiverailroading.render.block.RailBaseModel;
import cam72cam.immersiverailroading.render.item.*;
import cam72cam.immersiverailroading.render.multiblock.MBBlueprintRender;
import cam72cam.immersiverailroading.render.multiblock.TileMultiblockRender;
import cam72cam.immersiverailroading.render.rail.RailPreviewRender;
import cam72cam.immersiverailroading.thirdparty.CompatLoader;
import cam72cam.immersiverailroading.tile.TileMultiblock;
import cam72cam.immersiverailroading.tile.TileRail;
import cam72cam.immersiverailroading.tile.TileRailGag;
import cam72cam.immersiverailroading.tile.TileRailPreview;
import cam72cam.immersiverailroading.render.util.VolumetricCurveRenderer;
import cam72cam.immersiverailroading.track.graph.WorldData;
import cam72cam.immersiverailroading.util.IRFuzzy;
import cam72cam.mod.MinecraftClient;
import cam72cam.mod.ModCore;
import cam72cam.mod.ModEvent;
import cam72cam.mod.config.ConfigFile;
import cam72cam.mod.entity.*;
import cam72cam.mod.event.ClientEvents;
import cam72cam.mod.event.CommonEvents;
import cam72cam.mod.input.Keyboard;
import cam72cam.mod.input.Keyboard.KeyCode;
import cam72cam.mod.math.Vec3d;
import cam72cam.mod.net.Packet;
import cam72cam.mod.net.PacketDirection;
import cam72cam.mod.render.*;
import cam72cam.mod.render.opengl.RenderState;
import cam72cam.mod.resource.Identifier;
import cam72cam.mod.sound.Audio;
import cam72cam.mod.text.Command;
import cam72cam.mod.world.World;

import java.util.UUID;
import java.util.Random;
import java.util.function.Function;

public class ImmersiveRailroading extends ModCore.Mod {
    public static final String MODID = "immersiverailroading";

	public static final Random RANDOM = new Random();
	public static final int ENTITY_SYNC_DISTANCE = 512;
	private static ImmersiveRailroading instance;

	public ImmersiveRailroading() {
		instance = this;
	}

	@Override
	public String modID() {
		return MODID;
	}

	@Override
	public void commonEvent(ModEvent event) {
		CompatLoader.common(event);

		switch (event) {
			case CONSTRUCT:
				CommonEvents.WorldData.SAVE.subscribe(WorldData::save);
				CommonEvents.WorldData.LOAD.subscribe(WorldData::load);
				CommonEvents.WorldData.UNLOAD.subscribe(WorldData::unload);
				CommonEvents.World.UNLOAD.subscribe(netWorld -> {
					World world = World.get(netWorld);
					if (world != null && world.isClient) {
						WorldData.unload(world, null);
					}
				});
				World.onTick(WorldData::tick);

				CommonEvents.WorldData.SAVE.subscribe(VehiclePersistence::save);
				CommonEvents.WorldData.LOAD.subscribe(VehiclePersistence::load);

				EntityRegistry.register(ImmersiveRailroading.instance, CarFreight::new, ImmersiveRailroading.ENTITY_SYNC_DISTANCE);
				EntityRegistry.register(ImmersiveRailroading.instance, CarPassenger::new, ImmersiveRailroading.ENTITY_SYNC_DISTANCE);
				EntityRegistry.register(ImmersiveRailroading.instance, CarTank::new, ImmersiveRailroading.ENTITY_SYNC_DISTANCE);
				EntityRegistry.register(ImmersiveRailroading.instance, HandCar::new, ImmersiveRailroading.ENTITY_SYNC_DISTANCE);
				EntityRegistry.register(ImmersiveRailroading.instance, LocomotiveDiesel::new, ImmersiveRailroading.ENTITY_SYNC_DISTANCE);
				EntityRegistry.register(ImmersiveRailroading.instance, LocomotiveSteam::new, ImmersiveRailroading.ENTITY_SYNC_DISTANCE);
				EntityRegistry.register(ImmersiveRailroading.instance, Tender::new, ImmersiveRailroading.ENTITY_SYNC_DISTANCE);

				Packet.register(BuildableStockSyncPacket::new, PacketDirection.ServerToClient);
				Packet.register(ItemRailUpdatePacket::new, PacketDirection.ClientToServer);
				Packet.register(MRSSyncPacket::new, PacketDirection.ServerToClient);
				Packet.register(MultiblockSelectCraftPacket::new, PacketDirection.ClientToServer);
				Packet.register(PreviewRenderPacket::new, PacketDirection.ServerToClient);
				Packet.register(SoundPacket::new, PacketDirection.ServerToClient);
				Packet.register(KeyPressPacket::new, PacketDirection.ClientToServer);
				Packet.register(ItemTrackExchangerUpdatePacket::new, PacketDirection.ClientToServer);
				Packet.register(ClientPartDragging.DragPacket::new, PacketDirection.ClientToServer);
				Packet.register(ClientPartDragging.SeatPacket::new, PacketDirection.ClientToServer);
				Packet.register(GuiBuilder.ControlChangePacket::new, PacketDirection.ClientToServer);
				Packet.register(ItemPaintBrush.PaintBrushPacket::new, PacketDirection.ClientToServer);
				Packet.register(AugmentFilterGUI.AugmentFilterChangePacket::new, PacketDirection.ClientToServer);
				Packet.register(RemoteControlServerPacket::new, PacketDirection.ServerToClient);
				Packet.register(RemoteControlClientPacket::new, PacketDirection.ClientToServer);
				Packet.register(RemoteControlActivePacket::new, PacketDirection.ClientToServer);
				Packet.register(TrackRegionPacket::new, PacketDirection.ServerToClient);
				Packet.register(TrackCircuitMarkersPacket::new, PacketDirection.ServerToClient);
				Packet.register(TrackCircuitOccupancyPacket::new, PacketDirection.ServerToClient);
				Packet.register(TrackRegionDeltaPacket::new, PacketDirection.ServerToClient);
				Packet.register(TrackRegionRequestPacket::new, PacketDirection.ClientToServer);
				Packet.register(VehicleRequestPacket::new, PacketDirection.ClientToServer);
				Packet.register(VehicleSyncPacket::new, PacketDirection.ServerToClient);
				Packet.register(MapLocomotiveLinkPacket::new, PacketDirection.ClientToServer);
				Packet.register(SwitchChangePacket::new, PacketDirection.ClientToServer);

				ServerChronoState.register();
				cam72cam.mod.entity.EntityPool.register(new cam72cam.mod.entity.IEntityPoolPolicy() {
					@Override
					public boolean isEnabled() {
						return Config.ConfigDebug.enableEntityPool;
					}

					@Override
					public boolean shouldPool(CustomEntity self) {
						return self instanceof EntityCoupleableRollingStock;
					}

					@Override
					public double getSpawnDistanceSq() {
						return Config.ConfigDebug.offlineStockViewDistance * Config.ConfigDebug.offlineStockViewDistance;
					}

					@Override
					public double getDespawnDistanceSq() {
						int additional = 32;
						return (Config.ConfigDebug.offlineStockViewDistance + additional)
								* (Config.ConfigDebug.offlineStockViewDistance + additional);
					}

					@Override
					public int getProximityInterval() {
						return Config.ConfigDebug.offlineStockViewRefreshFreq;
					}

					@Override
					public void onEntitySpawned(ModdedEntity e) {
						CustomEntity self = e.getSelf();
						if (self instanceof EntityCoupleableRollingStock stock) {
							stock.keepLoaded();
						}
					}
				});
				WirelessRemoteControlServer.init();

				IRBlocks.register();
				IRItems.register();
				GuiTypes.register();
				DamageTypes.register();

				Command.register(new IRCommand());

				break;
			case INITIALIZE:
				Config.init();
				ConfigFile.sync(Config.class);
				ConfigFile.sync(ConfigGraphics.class);
				ConfigFile.sync(ConfigSound.class);
				ConfigFile.sync(ConfigPermissions.class);

				DefinitionManager.initDefinitions();
				break;
			case FINALIZE:
				Permissions.register();

				MultiblockRegistry.register(SteamHammerMultiblock.NAME, new SteamHammerMultiblock());
				MultiblockRegistry.register(PlateRollerMultiblock.NAME, new PlateRollerMultiblock());
				MultiblockRegistry.register(RailRollerMultiblock.NAME, new RailRollerMultiblock());
				MultiblockRegistry.register(BoilerRollerMultiblock.NAME, new BoilerRollerMultiblock());
				MultiblockRegistry.register(CastingMultiblock.NAME, new CastingMultiblock());
				IRFuzzy.applyFallbacks();
				break;
		}

	}

	@Override
	public void clientEvent(ModEvent event) {
		switch (event) {
			case CONSTRUCT:
				BlockRender.register(IRBlocks.BLOCK_RAIL, RailBaseModel::getModel, TileRail.class);
				BlockRender.registerModelOnly(IRBlocks.BLOCK_RAIL_GAG, RailBaseModel::getModel, TileRailGag.class);
				BlockRender.register(IRBlocks.BLOCK_RAIL_PREVIEW, RailPreviewRender::render, TileRailPreview.class);
				BlockRender.register(IRBlocks.BLOCK_MULTIBLOCK, TileMultiblockRender::render, TileMultiblock.class);

				ItemRender.register(IRItems.ITEM_PLATE, new PlateItemModel());
				ItemRender.register(IRItems.ITEM_AUGMENT, new RailAugmentItemModel());
				ItemRender.register(IRItems.ITEM_RAIL, new RailItemRender());
				ItemRender.register(IRItems.ITEM_CAST_RAIL, new RailCastItemRender());
				ItemRender.register(IRItems.ITEM_TRACK_BLUEPRINT, new TrackBlueprintItemModel());
				ItemRender.register(IRItems.ITEM_ROLLING_STOCK_COMPONENT, new StockItemComponentModel());
				ItemRender.register(IRItems.ITEM_ROLLING_STOCK, new StockItemModel());
				ItemRender.register(IRItems.ITEM_LARGE_WRENCH, ObjItemRender.getModelFor(new Identifier(MODID, "models/item/wrench/wrench.obj"), new Vec3d(0.5, 0, 0.5), 2));
				ItemRender.register(IRItems.ITEM_CONDUCTOR_WHISTLE, ObjItemRender.getModelFor(new Identifier(MODID, "models/item/whistle.obj"), new Vec3d(0.5, 0.75, 0.5), 0.1f));
				ItemRender.register(IRItems.ITEM_GOLDEN_SPIKE, ObjItemRender.getModelFor(new Identifier(MODID, "models/item/goldenspike/goldenspike.obj"), new Vec3d(0.5, 0.5, 0.5), 0.1f));
				ItemRender.register(IRItems.ITEM_HOOK, ObjItemRender.getModelFor(new Identifier(MODID, "models/item/brake_stick.obj"), new Vec3d(0.5, 0, 0.5), 2));
				ItemRender.register(IRItems.ITEM_SWITCH_KEY, ObjItemRender.getModelFor(new Identifier(MODID, "models/item/switch_key/switch_key.obj"), new Vec3d(0.5, 0, 0.5), 1));
				ItemRender.register(IRItems.ITEM_PAINT_BRUSH, ObjItemRender.getModelFor(new Identifier(MODID, "models/item/paint_brush.obj"), new Vec3d(0.5, 0.25, 0.5), 3));
				ItemRender.register(IRItems.ITEM_RADIO_CONTROL_CARD, new Identifier(MODID, "items/radio_card"));
				ItemRender.register(IRItems.ITEM_MANUAL, new Identifier(MODID, "items/engineerslexicon"));
				ItemRender.register(IRItems.ITEM_TRACK_CIRCUIT_RECEIVER, new Identifier("minecraft", "items/comparator"));
				ItemRender.register(IRItems.ITEM_TRACK_CIRCUIT_TRANSMITTER, new Identifier("minecraft", "items/repeater"));
				ItemRender.register(IRItems.ITEM_TRACK_CIRCUIT_INSULATOR, new Identifier("minecraft", "items/quartz"));
				ItemRender.register(IRItems.ITEM_TRACK_EXCHANGER, new TrackExchangerModel());
				ItemRender.register(IRItems.ITEM_WIRELESS_REMOTECONTROL, ObjItemRender.getModelFor(new Identifier(MODID, "models/item/wireless_remotecontrol/wireless_remotecontrol.obj"), new Vec3d(0.5, 0.5, 0.5), 1));

				IEntityRender<EntityMoveableRollingStock> stockRender = new IEntityRender<EntityMoveableRollingStock>() {
					@Override
					public void render(EntityMoveableRollingStock entity, RenderState state, float partialTicks) {
						StockModel<?, ?> renderer = entity.getDefinition().getModel();
						if (renderer != null) {
							renderer.renderEntity(entity, state, partialTicks);
						}
					}

					@Override
					public void postRender(EntityMoveableRollingStock entity, RenderState state, float partialTicks) {
						StockModel<?, ?> renderer = entity.getDefinition().getModel();
						if (renderer != null) {
							renderer.postRenderEntity(entity, state, partialTicks);
						}
					}
				};
				EntityRenderer.register(LocomotiveSteam.class, stockRender);
				EntityRenderer.register(LocomotiveDiesel.class, stockRender);
				EntityRenderer.register(CarPassenger.class, stockRender);
				EntityRenderer.register(CarFreight.class, stockRender);
				EntityRenderer.register(CarTank.class, stockRender);
				EntityRenderer.register(Tender.class, stockRender);
				EntityRenderer.register(HandCar.class, stockRender);

				Function<KeyTypes, Runnable> onKeyPress = type -> () -> {
					UUID target = WirelessRemoteControlClient.getLoco();
					if (target != null) {
						new KeyPressPacket(type, target).sendToServer(); // Remote control
					} else if (MinecraftClient.getPlayer().getRiding() instanceof EntityRollingStock) {
						new KeyPressPacket(type).sendToServer();
					}
				};
				Keyboard.registerKey("ir_keys.increase_throttle", KeyCode.NUMPAD8, "key.categories." + ImmersiveRailroading.MODID, onKeyPress.apply(KeyTypes.THROTTLE_UP));
				Keyboard.registerKey("ir_keys.zero_throttle", KeyCode.NUMPAD5, "key.categories." + ImmersiveRailroading.MODID, onKeyPress.apply(KeyTypes.THROTTLE_ZERO));
				Keyboard.registerKey("ir_keys.decrease_throttle", KeyCode.NUMPAD2, "key.categories." + ImmersiveRailroading.MODID, onKeyPress.apply(KeyTypes.THROTTLE_DOWN));
				Keyboard.registerKey("ir_keys.increase_reverser", KeyCode.NUMPAD9, "key.categories." + ImmersiveRailroading.MODID, onKeyPress.apply(KeyTypes.REVERSER_UP));
				Keyboard.registerKey("ir_keys.zero_reverser", KeyCode.NUMPAD6, "key.categories." + ImmersiveRailroading.MODID, onKeyPress.apply(KeyTypes.REVERSER_ZERO));
				Keyboard.registerKey("ir_keys.decrease_reverser", KeyCode.NUMPAD3, "key.categories." + ImmersiveRailroading.MODID, onKeyPress.apply(KeyTypes.REVERSER_DOWN));
				Keyboard.registerKey("ir_keys.increase_brake", KeyCode.NUMPAD7, "key.categories." + ImmersiveRailroading.MODID, onKeyPress.apply(KeyTypes.TRAIN_BRAKE_UP));
				Keyboard.registerKey("ir_keys.zero_brake", KeyCode.NUMPAD4, "key.categories." + ImmersiveRailroading.MODID, onKeyPress.apply(KeyTypes.TRAIN_BRAKE_ZERO));
				Keyboard.registerKey("ir_keys.decrease_brake", KeyCode.NUMPAD1, "key.categories." + ImmersiveRailroading.MODID, onKeyPress.apply(KeyTypes.TRAIN_BRAKE_DOWN));
				Keyboard.registerKey("ir_keys.increase_independent_brake", KeyCode.NUMPAD7, "key.categories." + ImmersiveRailroading.MODID, onKeyPress.apply(KeyTypes.INDEPENDENT_BRAKE_UP));
				Keyboard.registerKey("ir_keys.zero_independent_brake", KeyCode.NUMPAD4, "key.categories." + ImmersiveRailroading.MODID, onKeyPress.apply(KeyTypes.INDEPENDENT_BRAKE_ZERO));
				Keyboard.registerKey("ir_keys.decrease_independent_brake", KeyCode.NUMPAD1, "key.categories." + ImmersiveRailroading.MODID, onKeyPress.apply(KeyTypes.INDEPENDENT_BRAKE_DOWN));
				Keyboard.registerKey("ir_keys.horn", KeyCode.NUMPADENTER, "key.categories." + ImmersiveRailroading.MODID, onKeyPress.apply(KeyTypes.HORN));
				Keyboard.registerKey("ir_keys.dead_mans_switch", KeyCode.MULTIPLY, "key.categories." + ImmersiveRailroading.MODID, onKeyPress.apply(KeyTypes.DEAD_MANS_SWITCH));
				Keyboard.registerKey("ir_keys.start_stop_engine", KeyCode.ADD, "key.categories." + ImmersiveRailroading.MODID, onKeyPress.apply(KeyTypes.START_STOP_ENGINE));
				Keyboard.registerKey("ir_keys.bell", KeyCode.SUBTRACT, "key.categories." + ImmersiveRailroading.MODID, onKeyPress.apply(KeyTypes.BELL));
				Keyboard.registerKey("ir_keys.config", KeyCode.DIVIDE, "key.categories." + ImmersiveRailroading.MODID, () -> GuiTypes.CONFIG.open(MinecraftClient.getPlayer()));
				Keyboard.registerKey("ir_keys.global_map", KeyCode.N, "key.categories." + ImmersiveRailroading.MODID, () -> GuiTypes.GLOBAL_RAILWAY_MAP.open(MinecraftClient.getPlayer()));

				Audio.setSoundChannels(ConfigSound.customAudioChannels);
				break;
			case SETUP:
				GlobalRender.registerItemMouseover(IRItems.ITEM_TRACK_BLUEPRINT, TrackBlueprintItemModel::renderMouseover);
				GlobalRender.registerRender(TrackBlueprintItemModel::renderAimedAir);
				GlobalRender.registerItemMouseover(IRItems.ITEM_MANUAL, MBBlueprintRender::renderMouseover);
				GlobalRender.registerRender(VolumetricCurveRenderer::renderCircuitMarkers);
				GlobalRender.registerRender((state, pt) -> {
					if(MinecraftClient.getPlayer().getHeldItem(Player.Hand.PRIMARY).is(IRItems.ITEM_GOLDEN_SPIKE) ||
							MinecraftClient.getPlayer().getHeldItem(Player.Hand.PRIMARY).is(IRItems.ITEM_LARGE_WRENCH) ||
							MinecraftClient.getPlayer().getHeldItem(Player.Hand.SECONDARY).is(IRItems.ITEM_GOLDEN_SPIKE) ||
							MinecraftClient.getPlayer().getHeldItem(Player.Hand.SECONDARY).is(IRItems.ITEM_LARGE_WRENCH))
						VolumetricCurveRenderer.renderWireFrame(state, pt);
				});

				GlobalRender.registerOverlay((state, _) -> {
					Entity riding = MinecraftClient.getPlayer().getRiding();
					if (!(riding instanceof EntityRollingStock)) {
						return;
					}
					EntityRollingStock stock = (EntityRollingStock) riding;
					if (stock.getDefinition().getOverlay() != null) {
						stock.getDefinition().getOverlay().render(state, stock);
					}
				});

				// Remote Overlay
				WirelessRemoteControlClient.init();
		        GlobalRender.registerOverlay((state, _) -> {
		            UUID activeLoco = WirelessRemoteControlClient.getLoco();
		            if (activeLoco == null || WirelessRemoteControlClient.remoteGui == null) {
		                return;
		            }
		            RemoteControlData data = WirelessRemoteControlClient.getData();
		            if(data == null) {
		                return;
		            }
		            WirelessRemoteControlClient.remoteGui.render(state, data);
		        });

				ClientEvents.MOUSE_GUI.subscribe(evt -> {
					GlobalRailwayMap map = GlobalRailwayMap.current();
					if (map == null) return true;
					return map.handleMouse(evt);
				});

				ClientEvents.MOUSE_GUI.subscribe(evt -> {
					if (!MinecraftClient.isReady()) {
						return true;
					}

					// Remote control
					UUID activeLoco = WirelessRemoteControlClient.getLoco();
				    if (activeLoco != null) {
				        RemoteControlData data = WirelessRemoteControlClient.getData();
				        if (data != null) {
				            return WirelessRemoteControlClient.remoteGui.click(evt, data);
				        }
				    }

					Entity riding = MinecraftClient.getPlayer().getRiding();
					if (!(riding instanceof EntityRollingStock stock)) {
						return true;
					}
                    if (stock.getDefinition().getOverlay() != null) {
						return stock.getDefinition().getOverlay().click(evt, stock);
					}
					return true;
				});

				ClientEvents.TICK.subscribe(GuiBuilder::onClientTick);
				ClientEvents.TICK.subscribe(EntityRollingStockDefinition.ControlSoundsDefinition::cleanupStoppedSounds);
				ClientEvents.TICK.subscribe(WirelessRemoteControlClient::onClientTick);
				ClientEvents.TICK.subscribe(GlobalRailwayMap::onClientTick);

				Particles.SMOKE = Particle.register(SmokeParticle::new, SmokeParticle::renderAll);

				ClientPartDragging.register();
				break;
			case RELOAD:
				DefinitionManager.initDefinitions();
				break;
		}
	}

	@Override
	public void serverEvent(ModEvent event) {
	}
}
