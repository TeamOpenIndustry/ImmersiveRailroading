package cam72cam.immersiverailroading.render.rail;

import cam72cam.immersiverailroading.model.TrackModel;
import cam72cam.immersiverailroading.registry.DefinitionManager;
import cam72cam.mod.util.collection.ExpireableMap;
import cam72cam.immersiverailroading.track.VecYPR;
import cam72cam.mod.MinecraftClient;
import cam72cam.immersiverailroading.util.RailInfo;
import cam72cam.mod.math.Vec3d;
import cam72cam.mod.model.common.mesh.Model;
import cam72cam.mod.render.opengl.RenderState;
import cam72cam.mod.render.opengl.VBO;
import cam72cam.mod.world.World;

import java.util.List;

public class RailBuilderRender {
    private static final ExpireableMap<String, VBO> cache = new ExpireableMap<>((k, v) -> v.free());

    public static void renderRailBuilder(RailInfo info, List<VecYPR> renderData, RenderState state) {
        renderRailBuilder(info, renderData, state, null, null);
    }

    public static void renderRailBuilder(RailInfo info, List<VecYPR> renderData, RenderState state, World world, Vec3d worldOrigin) {
        TrackModel track = DefinitionManager.getTrack(info.settings.track, info.settings.gauge.value());
        if (track == null) {
            return;
        }

        VBO cached = cache.get(info.uniqueID);
        if (cached == null) {
            cached = track.getModel(info, renderData);
            cache.put(info.uniqueID, cached);
        }

        MinecraftClient.startProfiler("irTrackModel");
        List<Model.Chunk> chunks = cached.getChunks();
        try (VBO.Binding binding = cached.bind(state, info.settings.type.isTable(), !chunks.isEmpty())) {
            if (!chunks.isEmpty()) {
                if (world != null && worldOrigin != null) {
                    sampleChunkLights(binding, chunks, world, worldOrigin);
                } else {
                    binding.resetChunkLights();
                }
            }
            // Per-vertex light lets the whole model go out in one draw regardless of light variation.
            binding.draw();
        }
        MinecraftClient.endProfiler();
    }

    private static void sampleChunkLights(VBO.Binding binding, List<Model.Chunk> chunks, World world, Vec3d origin) {
        for (int i = 0; i < chunks.size(); i++) {
            Model.Chunk chunk = chunks.get(i);
            double x = origin.x + chunk.anchor.x;
            double y = origin.y + chunk.anchor.y;
            double z = origin.z + chunk.anchor.z;
            binding.setChunkLight(i, sampleLight(world, x, y, z));
        }
    }

    private static int sampleLight(World world, double x, double y, double z) {
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
            return 0;
        }
        return RailLightSampler.get(world, x, y, z);
    }
}
