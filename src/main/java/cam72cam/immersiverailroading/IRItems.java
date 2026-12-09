package cam72cam.immersiverailroading;

import cam72cam.immersiverailroading.items.*;
import cam72cam.immersiverailroading.items.ItemGoldenSpike;
import cam72cam.immersiverailroading.track.graph.TrackCircuitMarker.Kind;

public class IRItems {
	public static ItemRollingStock ITEM_ROLLING_STOCK = new ItemRollingStock();
	public static ItemRollingStockComponent ITEM_ROLLING_STOCK_COMPONENT = new ItemRollingStockComponent();
	public static ItemLargeWrench ITEM_LARGE_WRENCH = new ItemLargeWrench();
	public static ItemHook ITEM_HOOK = new ItemHook();
	public static ItemRailAugment ITEM_AUGMENT = new ItemRailAugment();
	public static final ItemTrackCircuitMarker ITEM_TRACK_CIRCUIT_RECEIVER = new ItemTrackCircuitMarker(Kind.RECEIVER);
	public static final ItemTrackCircuitMarker ITEM_TRACK_CIRCUIT_TRANSMITTER = new ItemTrackCircuitMarker(Kind.TRANSMITTER);
	public static final ItemTrackCircuitMarker ITEM_TRACK_CIRCUIT_INSULATOR = new ItemTrackCircuitMarker(Kind.INSULATOR);
	public static ItemTrackBlueprint ITEM_TRACK_BLUEPRINT = new ItemTrackBlueprint();
	public static ItemManual ITEM_MANUAL = new ItemManual();
	public static ItemRail ITEM_RAIL = new ItemRail();
	public static ItemPlate ITEM_PLATE = new ItemPlate();
	public static ItemCastRail ITEM_CAST_RAIL = new ItemCastRail();
	public static ItemConductorWhistle ITEM_CONDUCTOR_WHISTLE = new ItemConductorWhistle();
	public static ItemPaintBrush ITEM_PAINT_BRUSH = new ItemPaintBrush();
	public static ItemGoldenSpike ITEM_GOLDEN_SPIKE = new ItemGoldenSpike();
	public static ItemRadioCtrlCard ITEM_RADIO_CONTROL_CARD = new ItemRadioCtrlCard();
	public static ItemSwitchKey ITEM_SWITCH_KEY = new ItemSwitchKey();
	public static ItemTrackExchanger ITEM_TRACK_EXCHANGER = new ItemTrackExchanger();
	public static ItemWirelessRemoteControl ITEM_WIRELESS_REMOTECONTROL = new ItemWirelessRemoteControl();

	public static void register() {
		// loads static classes and ctrs
	}
}
