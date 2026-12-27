package cam72cam.immersiverailroading.render.rail;

import cam72cam.immersiverailroading.IRItems;
import cam72cam.immersiverailroading.tile.TileRailPreview;
import cam72cam.immersiverailroading.util.RailInfo;
import cam72cam.mod.MinecraftClient;
import cam72cam.mod.item.ItemStack;
import cam72cam.mod.math.Vec3d;
import cam72cam.mod.render.StandardModel;
import cam72cam.mod.render.opengl.BlendMode;
import util.Matrix4;

public class RailPreviewRender {
    public static StandardModel render(TileRailPreview te) {
        RailInfo info = te.getRailRenderInfo();
        if (info == null) {
            // Still loading...
            return null;
        }
		StandardModel model = new StandardModel();
        model.addCustom((state, pt) -> {
            MinecraftClient.startProfiler("tile_rail_preview");
            state.blend(new BlendMode(BlendMode.GL_CONSTANT_ALPHA, BlendMode.GL_ONE).constantColor(1, 1, 1, 0.7f)).lightmap(1, 1);
            // Table builders already include the full offset from the preview block.
            boolean lowerOrigin = te.isAboveRails() && !info.settings.type.isTable();
            if (lowerOrigin) {
                state.translate(0, -1, 0);
            }
            // Move to specified position
            Vec3d placementPosition = info.placementInfo.placementPosition;

            state.translate(placementPosition.x, placementPosition.y, placementPosition.z);
            if (!te.isMulti()) {
                RailRender.render(info, info.settings.type.isTable() ? null : te.getOriginPlacementInfoPos(),
                        te.getWorld(), lowerOrigin ? te.getPos().down() : te.getPos(), true, state);
            }
            MinecraftClient.endProfiler();
		});

        model.addItem(new ItemStack(IRItems.ITEM_GOLDEN_SPIKE, 1), new Matrix4().translate(0.5, 0.5, 0.5).scale(1, 1, 1));

    	return model;
	}
}
