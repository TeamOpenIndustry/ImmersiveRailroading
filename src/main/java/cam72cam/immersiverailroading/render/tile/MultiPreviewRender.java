package cam72cam.immersiverailroading.render.tile;

import cam72cam.mod.util.collection.ExpireableMap;
import cam72cam.immersiverailroading.render.rail.RailRender;
import cam72cam.immersiverailroading.tile.TileRailPreview;
import cam72cam.immersiverailroading.track.BuilderBase;
import cam72cam.immersiverailroading.track.IIterableTrack;
import cam72cam.immersiverailroading.track.SwitchRenderData;
import cam72cam.immersiverailroading.util.RailInfo;
import cam72cam.mod.math.Vec3d;
import cam72cam.mod.math.Vec3i;
import cam72cam.mod.render.GlobalRender;
import cam72cam.mod.render.opengl.BlendMode;
import cam72cam.mod.render.opengl.RenderState;
import cam72cam.mod.world.World;
import org.apache.commons.lang3.tuple.Pair;

import java.util.List;

public class MultiPreviewRender {
    private static ExpireableMap<Pair<World, Vec3i>, TileRailPreview> previews = new ExpireableMap<>();

    static {
        GlobalRender.registerRender(MultiPreviewRender::render);
    }

    private static void render(RenderState state, float partialTicks) {
        state.blend(new BlendMode(BlendMode.GL_CONSTANT_ALPHA, BlendMode.GL_ONE).constantColor(1, 1, 1, 0.7f)).lightmap(1, 1);
        for (TileRailPreview preview : previews.values()) {
            RailInfo root = preview.getRailRenderInfo();
            if (root.settings.type.isSwitch()) {
                for (SwitchRenderData section : RailRender.getSplitSwitchSections(root)) {
                    Vec3i origin = preview.getPos().add(section.pos());
                    if (GlobalRender.getCameraPos(partialTicks).distanceTo(section.origin().add(preview.getPos())) < GlobalRender.getRenderDistance() + 50) {
                        RailRender.renderPreview(section.info(), preview.getWorld(), origin,
                                state.clone().translate(new Vec3d(origin)), null, section);
                    }
                }
                continue;
            }
            List<BuilderBase> subBuilders = ((IIterableTrack) root
                                                                     .getBuilder(preview.getWorld(), preview.getPos()))
                                                                     .getSubBuilders();
            for (BuilderBase builder : subBuilders) {
                RailInfo info = builder.info;
                Vec3d placementPosition = info.placementInfo.placementPosition.add(builder.pos);

                if (GlobalRender.getCameraPos(partialTicks).distanceTo(placementPosition) < GlobalRender.getRenderDistance() + 50) {
                    RenderState placementState = state.clone().translate(new Vec3d(builder.pos));
                    RailRender.renderPreview(info, preview.getWorld(), builder.pos, placementState, null);
                }
            }
        }
    }

    public static void add(TileRailPreview preview) {
        previews.put(Pair.of(preview.getWorld(), preview.getPos()), preview);
    }

    public static void remove(World world, Vec3i removed) {
        previews.put(Pair.of(world, removed), null);
    }
}
