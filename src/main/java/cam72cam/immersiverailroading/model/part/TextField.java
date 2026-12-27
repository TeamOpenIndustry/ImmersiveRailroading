package cam72cam.immersiverailroading.model.part;

import cam72cam.immersiverailroading.entity.EntityMoveableRollingStock;
import cam72cam.immersiverailroading.font.FontManager;
import cam72cam.immersiverailroading.library.ModelComponentType;
import cam72cam.immersiverailroading.library.TextFieldConfig;
import cam72cam.immersiverailroading.model.ModelState;
import cam72cam.immersiverailroading.model.animation.StockAnimation;
import cam72cam.immersiverailroading.model.components.ComponentProvider;
import cam72cam.immersiverailroading.model.components.ModelComponent;
import cam72cam.immersiverailroading.registry.EntityRollingStockDefinition;
import cam72cam.immersiverailroading.util.TextBuilder;
import cam72cam.mod.model.common.mesh.Model;
import cam72cam.mod.render.opengl.RenderState;
import cam72cam.mod.render.opengl.VBO;
import util.Matrix4;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class TextField<ENTITY extends EntityMoveableRollingStock> {
    private final static Pattern regex = Pattern.compile("^TEXTFIELD_([^_]+)");
    public final String name;
    public final TextFieldConfig config;
    public Map<UUID, VBO> model;
    private final Map<UUID, Long> renderedRevisions = new HashMap<>();
    private final TextBuilder builder;
    private final String modelId;
    private final ModelState state;

    public static <T extends EntityMoveableRollingStock> List<TextField<T>> get(EntityRollingStockDefinition def, ComponentProvider provider, ModelState state, ModelComponentType type, Model model) {
        return provider.parseAll(type).stream().map(c -> new TextField<T>(def, c, model, state)).toList();
    }

    public static <T extends EntityMoveableRollingStock> List<TextField<T>> get(EntityRollingStockDefinition def, ComponentProvider provider, ModelState state, ModelComponentType type, Model model, ModelComponentType.ModelPosition pos) {
        return provider.parseAll(type, pos).stream().map(c -> new TextField<T>(def, c, model, state)).toList();
    }

    public TextField(EntityRollingStockDefinition definition, ModelComponent component, Model model, ModelState state) {
        String object = component.modelIDs.stream().findFirst().orElseThrow();
        Matcher matcher = regex.matcher(object);
        if (!matcher.find()) {
            throw new RuntimeException();
        }
        this.name = matcher.group(1);

        config = definition.textFieldConfig.get(name);

        if (config == null) {
            throw new RuntimeException(String.format("Textfield \"%s\" couldn't be initiated, maybe config/model name mismatch?", name));
        }

        TextFieldConfig.Definition fieldDef = config.getDefinition();
        this.modelId = component.modelIDs.iterator().next();

        fieldDef.initRenderData(object, model);
        this.builder = new TextBuilder(fieldDef);
        this.model = new HashMap<>();

        this.state = state;
    }

    public void render(ENTITY stock, RenderState renderState, float partialTicks) {
        TextFieldConfig.State content = stock.textfieldData.get(name);
        VBO vbo = model.get(stock.getUUID());
        long revision = stock.getTextFieldRevision(name);
        if (vbo == null || renderedRevisions.getOrDefault(stock.getUUID(), -1L) != revision) {
            if (vbo != null) vbo.free();
            vbo = builder.build(content);
            model.put(stock.getUUID(), vbo);
            renderedRevisions.put(stock.getUUID(), revision);
        }

        Matrix4 anim = state.getGroupMatrix(stock, modelId, partialTicks);

        if (anim != null) renderState.model_view().multiply(anim);

        try (VBO.Binding binding = vbo.bind(renderState.texture(FontManager.getTexture()))) {
            binding.draw();
        }
    }


    public void removed(ENTITY stock) {
        model.remove(stock.getUUID()).free();
    }
}
