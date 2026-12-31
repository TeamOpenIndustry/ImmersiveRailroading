package cam72cam.immersiverailroading.render.tile;

import cam72cam.mod.util.collection.ExpireableMap;
import cam72cam.immersiverailroading.ConfigGraphics;
import cam72cam.immersiverailroading.render.rail.RailRender;
import cam72cam.immersiverailroading.tile.TileRailPreview;
import cam72cam.immersiverailroading.track.BuilderBase;
import cam72cam.immersiverailroading.track.IIterableTrack;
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
        Vec3d cameraPos = GlobalRender.getCameraPos(partialTicks);
        for (TileRailPreview preview : previews.values()) {
            if (cameraPos.distanceTo(new Vec3d(preview.getPos())) > ConfigGraphics.TrackRenderDistance) {
                // TODO: remove this workaround-if-statement
                return;
            }
            List<BuilderBase> subBuilders = ((IIterableTrack) preview.getRailRenderInfo()
                                                                     .getBuilder(preview.getWorld(), preview.isAboveRails()
                                                                                                     ? preview.getPos().down()
                                                                                                     : preview.getPos()))
                                                                     .getSubBuilders();
            for (BuilderBase builder : subBuilders) {
                RailInfo info = builder.info;
                Vec3d placementPosition = info.placementInfo.placementPosition.add(builder.pos);

                if (cameraPos.distanceTo(placementPosition) < GlobalRender.getRenderDistance() + 50) {
                    RenderState placementState = state.clone().translate(placementPosition);

                    placementState.translate(0, -preview.getOriginPlacementInfoPos().y, 0);// TODO: is this enough?

                    RailRender.render(info, null, preview.getWorld(), builder.pos, true, placementState);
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
