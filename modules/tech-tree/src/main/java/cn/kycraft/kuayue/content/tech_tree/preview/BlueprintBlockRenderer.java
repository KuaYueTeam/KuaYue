package cn.kycraft.kuayue.content.tech_tree.preview;

import cn.kycraft.kuayue.content.tech_tree.TechTreeSystem;

import cn.kycraft.lattice.rendering.models.mc.scene.BlockModelSource;
import cn.kycraft.lattice.rendering.models.mc.scene.MinecraftModelSources;
import cn.kycraft.lattice.rendering.models.mc.scene.SchematicModelData;
import cn.kycraft.lattice.scene.SceneModels;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.List;

/**
 * Mounts a blueprint model in the world above a blueprint table using Lattice's world model scene.
 * Models share a unified world-space scale; the model rests at the bottom centre of its anchor, and
 * {@link #hit(Vec3, Vec3)} ray-tests clicks against it.
 */
public final class BlueprintBlockRenderer {

    /** Unified world-space scale (1 schematic block = 0.025 world blocks). */
    private static final float UNIFIED_SCALE = 0.025f;
    /** Safety cap on the longest axis in world blocks so oversized structures stay on the table. */
    private static final double MAX_EXTENT = 0.72;

    /** Extra lift above the block origin. */
    public static final float TOP_LIFT = 0.16f;

    private SceneModels scene;
    private SceneModels.Entry model;
    private AABB modelBounds;
    private Vec3 anchor;
    private float baseYaw;
    private float scale;
    private Matrix4f modelToWorld;

    /**
     * Mounts the blueprint file registered under {@code blueprint}, replacing any current model.
     *
     * @param table     table block position, for diagnostics
     * @param blueprint blueprint resource location resolved through {@link BlueprintPreview}
     * @param yaw       table yaw in degrees; the longer horizontal model axis is aligned to the board
     * @param anchor    world-space point where the bottom centre of the model rests
     */
    public void bind(BlockPos table, ResourceLocation blueprint, float yaw, Vec3 anchor) {
        close();
        var level = Minecraft.getInstance().level;
        if (level == null) return;
        var source = BlueprintPreview.freshSource(blueprint);
        if (source == null) {
            TechTreeSystem.LOGGER.warn("No model to mount on table {}", table);
            return;
        }
        mount(table, source, yaw, anchor, "Blueprint " + blueprint);
    }

    /**
     * Mounts a structure template schematic, replacing any current model.
     *
     * @param table    table block position, for diagnostics
     * @param template decoded schematic template
     * @param yaw      table yaw in degrees; the longer horizontal model axis is aligned to the board
     * @param anchor   world-space point where the bottom centre of the model rests
     */
    public void bind(BlockPos table, StructureTemplate template, float yaw, Vec3 anchor) {
        close();
        var level = Minecraft.getInstance().level;
        if (level == null) return;
        List<StructureBlockInfo> blocks;
        try {
            blocks = SchematicModelData.structure(template, level.holderLookup(Registries.BLOCK))
                    .stream().filter(block -> !block.state().isAir()).toList();
        } catch (RuntimeException failure) {
            TechTreeSystem.LOGGER.warn("Schematic could not be decoded for table {}", table, failure);
            return;
        }
        if (blocks.isEmpty()) {
            TechTreeSystem.LOGGER.warn("Schematic has no blocks to mount on table {}", table);
            return;
        }
        BlockModelSource source;
        try {
            source = MinecraftModelSources.blocks(level, blocks);
        } catch (RuntimeException failure) {
            TechTreeSystem.LOGGER.warn("Schematic could not be prepared for table {}", table, failure);
            return;
        }
        mount(table, source, yaw, anchor, "Schematic " + template.getSize());
    }

    private void mount(BlockPos table, BlockModelSource source, float yaw, Vec3 anchor, String label) {
        var level = Minecraft.getInstance().level;
        if (level == null) {
            source.close();
            return;
        }
        var dimensions = source.dimensions().orElse(null);
        if (dimensions == null || dimensions.longestAxis() <= 0) {
            source.close();
            return;
        }

        SceneModels opened = null;
        boolean adopted = false;
        try {
            opened = SceneModels.open(level);
            var entry = opened.add(source, Vec3.ZERO);
            adopted = true;
            int minX = source.geometryElements().stream().mapToInt(element -> element.x()).min().orElse(0);
            int minY = source.geometryElements().stream().mapToInt(element -> element.y()).min().orElse(0);
            int minZ = source.geometryElements().stream().mapToInt(element -> element.z()).min().orElse(0);
            modelBounds = new AABB(minX, minY, minZ,
                    minX + dimensions.length(), minY + dimensions.height(), minZ + dimensions.width());
            this.anchor = anchor;
            baseYaw = dimensions.width() > dimensions.length() ? yaw + 90f : yaw;
            double longest = Math.max(1.0, dimensions.longestAxis());
            scale = (float) Math.min(UNIFIED_SCALE, MAX_EXTENT / longest);
            model = entry;
            updateTransform();
            entry.visible(true);
            scene = opened;
        } catch (RuntimeException failure) {
            if (opened != null) opened.close();
            if (!adopted) source.close();
            model = null;
            modelToWorld = null;
            TechTreeSystem.LOGGER.warn("{} could not be mounted on table {}", label, table, failure);
        }
    }

    /** Removes the mounted model and releases its scene/source. */
    public void close() {
        if (scene != null) scene.close();
        scene = null;
        model = null;
        modelToWorld = null;
    }

    /**
     * Tests whether the view segment from the camera eye to a board point passes through the model.
     *
     * @param eye        world-space camera position
     * @param boardPoint world-space point under the cursor on the board plane
     * @return {@code true} when the mounted model lies between the eye and the board point
     */
    public boolean hit(Vec3 eye, Vec3 boardPoint) {
        if (modelToWorld == null || modelBounds == null) return false;
        Matrix4f inverse = new Matrix4f(modelToWorld).invert();
        Vec3 start = localPoint(inverse, eye);
        Vec3 end = localPoint(inverse, boardPoint);
        return modelBounds.contains(start) || modelBounds.clip(start, end).isPresent();
    }

    private static Vec3 localPoint(Matrix4f inverse, Vec3 point) {
        Vector3f local = inverse.transformPosition((float) point.x, (float) point.y, (float) point.z, new Vector3f());
        return new Vec3(local.x, local.y, local.z);
    }

    private void updateTransform() {
        Vec3 center = modelBounds.getCenter();
        Quaternionf baseQ = new Quaternionf().rotateY((float) Math.toRadians(baseYaw));
        // On the table, pivot at the bottom centre.
        modelToWorld = new Matrix4f()
                .translate((float) anchor.x, (float) anchor.y, (float) anchor.z)
                .rotate(baseQ)
                .scale(scale)
                .translate((float) -center.x, (float) -modelBounds.minY, (float) -center.z);
        model.transform(modelToWorld);
    }
}
