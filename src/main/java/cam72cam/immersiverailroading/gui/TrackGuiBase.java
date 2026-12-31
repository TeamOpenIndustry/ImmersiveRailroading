package cam72cam.immersiverailroading.gui;

import cam72cam.immersiverailroading.items.ItemTrackBlueprint;
import cam72cam.immersiverailroading.items.nbt.RailSettings;
import cam72cam.immersiverailroading.library.GuiTypes;
import cam72cam.immersiverailroading.net.ItemRailUpdatePacket;
import cam72cam.immersiverailroading.tile.TileRailPreview;
import cam72cam.immersiverailroading.util.MultiSwitchBranch;
import cam72cam.immersiverailroading.util.MultiSwitchInfo;
import cam72cam.mod.MinecraftClient;
import cam72cam.mod.entity.Player;
import cam72cam.mod.gui.screen.IScreen;
import cam72cam.mod.item.ItemStack;

import java.util.function.Consumer;

abstract class TrackGuiBase implements IScreen {
    private final TileRailPreview te;
    protected final RailSettings.Mutable settings;
    protected final MultiSwitchInfo.Mutable multiSwitchInfo;
    protected RailSettings.Mutable selectedWaySettings;
    protected int multiSwitchBranchSelected;
    private int targetGuiOpenType;
    protected boolean unlockGuiTurnDegree;

    protected TrackGuiBase(TileRailPreview te) {
        this.te = te;
        ItemStack stack = (te != null ? te.getItem() : MinecraftClient.getPlayer().getHeldItem(Player.Hand.PRIMARY)).copy();
        settings = RailSettings.from(stack).mutable();
        multiSwitchInfo = MultiSwitchInfo.from(stack).mutable();
        ItemTrackBlueprint.Data data = new ItemTrackBlueprint.Data(stack);
        targetGuiOpenType = data.guiOpenType;
        unlockGuiTurnDegree = data.unlockGuiTurnDegree;
        selectWay(data.multiSwitchBranchSelected);
    }

    protected final void selectWay(int i) {
        if (i < 0) i = 0;
        if (i > multiSwitchInfo.multiSwitchBranches.size()) i = multiSwitchInfo.multiSwitchBranches.size();
        multiSwitchBranchSelected = i;
        selectedWaySettings = i == 0 ? settings : multiSwitchInfo.multiSwitchBranches.get(i - 1).settings().mutable();
    }

    protected void applyLocal(Consumer<RailSettings.Mutable> mod) {
        mod.accept(selectedWaySettings);
        syncMultiSwitchInfo();
    }

    private void copyGlobals(RailSettings.Mutable branch) {
        branch.gauge = settings.gauge;
        branch.track = settings.track;
        branch.railBed = settings.railBed;
        branch.railBedFill = settings.railBedFill;
        branch.isPreview = settings.isPreview;
        branch.isGradeCrossing = settings.isGradeCrossing;
    }

    protected void syncMultiSwitchInfo() {
        if (multiSwitchBranchSelected <= 0) return;
        int idx = multiSwitchBranchSelected - 1;
        if (idx >= multiSwitchInfo.multiSwitchBranches.size()) return;
        RailSettings merged = selectedWaySettings.immutable().with(this::copyGlobals);
        multiSwitchInfo.multiSwitchBranches.set(idx,
                multiSwitchInfo.multiSwitchBranches.get(idx).with(m -> m.settings = merged));
    }

    private void propagateGlobalsToBranches() {
        for (int i = 0; i < multiSwitchInfo.multiSwitchBranches.size(); i++) {
            MultiSwitchBranch branch = multiSwitchInfo.multiSwitchBranches.get(i);
            multiSwitchInfo.multiSwitchBranches.set(i, branch.with(m -> m.settings = m.settings.with(this::copyGlobals)));
        }
    }

    protected void openTrackGui(int guiOpenType) {
        targetGuiOpenType = guiOpenType;
        onClose();
        if (te != null) {
            GuiTypes.RAIL_PREVIEW.open(MinecraftClient.getPlayer(), te.getPos());
        } else {
            GuiTypes.RAIL.open(MinecraftClient.getPlayer());
        }
    }

    protected void saveSettings() {
        propagateGlobalsToBranches();
        RailSettings railSettings = settings.immutable();
        MultiSwitchInfo branches = multiSwitchInfo.immutable();
        new ItemRailUpdatePacket(te != null ? te.getPos() : null, railSettings, branches,
                targetGuiOpenType, unlockGuiTurnDegree, multiSwitchBranchSelected).sendToServer();

        // Update client data here in order to avoid networking lag
        Player player = MinecraftClient.getPlayer();
        ItemStack clientStack = te != null ? te.getItem() : player.getHeldItem(Player.Hand.PRIMARY);
        railSettings.write(clientStack);
        branches.write(clientStack);
        ItemTrackBlueprint.Data.writeTo(clientStack, targetGuiOpenType, unlockGuiTurnDegree, multiSwitchBranchSelected);
        if (te != null) {
            te.setItem(clientStack, player);
        } else {
            player.setHeldItem(Player.Hand.PRIMARY, clientStack);
        }
    }
}
