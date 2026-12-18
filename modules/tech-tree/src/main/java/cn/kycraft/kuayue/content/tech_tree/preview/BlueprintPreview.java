package cn.kycraft.kuayue.content.tech_tree.preview;

import cn.kycraft.kuayue.content.tech_tree.NodeLocation;
import cn.kycraft.kuayue.content.tech_tree.TechTreeSystem;
import cn.kycraft.kuayue.content.tech_tree.net.TreeSnapshot;

import cn.kycraft.lattice.rendering.models.mc.backend.GuiModelPreview;
import cn.kycraft.lattice.rendering.models.mc.scene.BlockModelSource;
import cn.kycraft.lattice.rendering.models.mc.scene.MinecraftModelSources;
import cn.kycraft.lattice.rendering.models.mc.scene.SchematicModelData;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import org.jetbrains.annotations.Nullable;

import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Blueprint previews of the table, built from the {@code assets/kuayue/blueprints} files.
 *
 * <p>Only the files shipped in that directory are rendered: they are read as bundled resources (there is
 * no filesystem path for a jar entry), decoded through Lattice's {@code SchematicModelData} and handed to
 * {@link GuiModelPreview}, which draws the model into its own framebuffer with its own camera.</p>
 *
 * <p>Nothing is placed in the world, so the preview is one draw call onto the desktop rectangle.</p>
 *
 * <p>This class only loads; the camera and input live in {@link CarModelScene}, which is what keeps the
 * preview independent of the tech tree and reusable from another host.</p>
 */
public final class BlueprintPreview {

    /** Directory of the shipped blueprints, relative to the {@code kuayue} namespace. */
    private static final String DIRECTORY = "blueprints";

    /** Currently shipped blueprint, used until the table selects another one. */
    public static final ResourceLocation DEFAULT = ResourceLocation.fromNamespaceAndPath("kuayue", "test_ss8");

    /** Guards compound cache transitions (decode/open/closeAll) across the maps below. */
    private static final Object LOCK = new Object();

    private static final Map<ResourceLocation, GuiModelPreview> OPEN = new ConcurrentHashMap<>();
    /** Decoded block sources, kept for the world-space scene renderer. */
    private static final Map<ResourceLocation, BlockModelSource> SOURCES = new ConcurrentHashMap<>();

    /** Decoded structures, so the world-space renderer can draw the same blocks without re-reading the file. */
    private static final Map<ResourceLocation, List<net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo>> BLOCKS = new ConcurrentHashMap<>();

    private BlueprintPreview() {
    }

    /** Opens (or reuses) the preview of one blueprint; null when the resource is missing or unreadable. */
    @Nullable
    public static GuiModelPreview open(ResourceLocation blueprint) {
        ResourceLocation id = blueprint == null ? DEFAULT : blueprint;
        synchronized (LOCK) {
            ensureDecoded(id);
            GuiModelPreview preview = OPEN.get(id);
            if (preview != null && !preview.isClosed()) return preview;
            GuiModelPreview created = create(id);
            if (created == null) return null;
            GuiModelPreview previous = OPEN.put(id, created);
            if (previous != null && previous != created && !previous.isClosed()) {
                previous.close();
            }
            return created;
        }
    }

    /**
     * Decodes a blueprint once and keeps its blocks and model source.
     *
     * <p>Separate from {@link #open} because the two consumers are independent: the GUI preview caches a
     * framebuffer, while the world scene needs the {@code BlockModelSource} itself. Folding both into
     * {@code open} meant a cached preview skipped decoding, leaving the source cache empty.</p>
     */
    private static void ensureDecoded(ResourceLocation blueprint) {
        if (SOURCES.containsKey(blueprint)) return;
        synchronized (LOCK) {
            if (SOURCES.containsKey(blueprint)) return;
            GuiModelPreview created = create(blueprint);
            if (created != null) {
                GuiModelPreview existing = OPEN.putIfAbsent(blueprint, created);
                if (existing != null && !existing.isClosed()) {
                    created.close();
                } else if (existing != null) {
                    OPEN.put(blueprint, created);
                }
            }
        }
    }

    @Nullable
    private static GuiModelPreview create(ResourceLocation blueprint) {
        var minecraft = net.minecraft.client.Minecraft.getInstance();
        var level = minecraft.level;
        if (level == null) return null;
        Optional<Resource> resource = minecraft.getResourceManager().getResource(blueprintFile(blueprint));
        if (resource.isEmpty()) {
            TechTreeSystem.LOGGER.warn("Blueprint {} is missing from {}", blueprint, DIRECTORY);
            return null;
        }
        // The shipped blueprint references train-part blocks. If the part module is absent (scheduling
        // used to run without it) the decoder rejects the whole file, so say which module is missing
        // instead of only logging a bare palette error.
        // Train-part modules contribute the blocks a KuaYue blueprint references. Resolving their beans is
        // best-effort: a blueprint made of vanilla blocks must still decode when the part module is not on
        // this classpath (the single-module dev run), so this only warms them up.
        // Part blocks come from another module whose classes are not linkable here in the dev client, so
        // ask the registry instead of touching their holders.
        if (!net.minecraft.core.registries.BuiltInRegistries.BLOCK.containsKey(
                ResourceLocation.fromNamespaceAndPath("kuayue", "ss8_cowcatcher"))) {
            TechTreeSystem.LOGGER.warn("Blueprint {} references train-part blocks that are not registered",
                    blueprint);
        }
        try (InputStream stream = resource.get().open()) {
            CompoundTag root = NbtIo.readCompressed(stream,
                    NbtAccounter.create(SchematicModelData.MAX_NBT_BYTES));
            var decoded = SchematicModelData.structure(root, level.holderLookup(Registries.BLOCK), 0);
            BlockModelSource source = MinecraftModelSources.blocks(level, decoded);
            BLOCKS.put(blueprint, List.copyOf(decoded));
            SOURCES.put(blueprint, source);
            GuiModelPreview preview = new GuiModelPreview(source);
            TechTreeSystem.LOGGER.info("Blueprint {} decoded into {} block infos", blueprint, decoded.size());
            return preview;
        } catch (Exception error) {
            TechTreeSystem.LOGGER.warn("Blueprint {} could not be decoded", blueprint, error);
            return null;
        }
    }

    /**
     * Decoded block model source of a blueprint, or null when it was never decoded.
     *
     * <p>Handed to Lattice's {@code ModelDisplayTarget}, which owns it afterwards; a second caller must not
     * close it.</p>
     */
    public static BlockModelSource source(ResourceLocation blueprint) {
        ResourceLocation id = blueprint == null ? DEFAULT : blueprint;
        ensureDecoded(id);
        return SOURCES.get(id);
    }

    /**
     * Decodes a blueprint into a new block source, uncached.
     *
     * <p>Lattice's {@code SceneModels} takes ownership of the source and closes it with the scene, so a
     * source that has already been handed to one scene cannot be mounted again. Each scene therefore gets
     * its own decode.</p>
     */
    @Nullable
    public static BlockModelSource freshSource(ResourceLocation file) {
        if (file == null) return null;
        var minecraft = net.minecraft.client.Minecraft.getInstance();
        var level = minecraft.level;
        if (level == null) return null;
        Optional<Resource> resource = minecraft.getResourceManager().getResource(file);
        if (resource.isEmpty()) return null;
        try (InputStream stream = resource.get().open()) {
            CompoundTag root = NbtIo.readCompressed(stream,
                    NbtAccounter.create(SchematicModelData.MAX_NBT_BYTES));
            var palette = root.contains("palettes", net.minecraft.nbt.Tag.TAG_LIST)
                    ? root.getList("palettes", net.minecraft.nbt.Tag.TAG_LIST).getList(0)
                    : root.getList("palette", net.minecraft.nbt.Tag.TAG_COMPOUND);
            var missing = new java.util.LinkedHashSet<String>();
            for (int i = 0; i < palette.size(); i++) {
                CompoundTag state = palette.getCompound(i);
                String name = state.getString("Name");
                ResourceLocation id = ResourceLocation.tryParse(name);
                if (id != null && BuiltInRegistries.BLOCK.containsKey(id)) continue;
                missing.add(name);
                state.putString("Name", "minecraft:air");
                state.remove("Properties");
            }
            if (!missing.isEmpty()) TechTreeSystem.LOGGER.warn("Blueprint {} skips unavailable blocks {}", file, missing);
            var decoded = sliceIfNeeded(file, SchematicModelData.structure(root, level.holderLookup(Registries.BLOCK), 0)
                    .stream().filter(block -> !block.state().isAir()).toList());
            if (decoded.isEmpty()) return null;
            TechTreeSystem.LOGGER.info("Blueprint {} decoded into {} block infos", file, decoded.size());
            return MinecraftModelSources.blocks(level, decoded);
        } catch (Exception error) {
            TechTreeSystem.LOGGER.warn("Blueprint {} could not be decoded", file, error);
            return null;
        }
    }

    /**
     * Decoded blocks of a blueprint, or an empty list when it was never opened.
     *
     * <p>Used by {@link BlueprintBlockRenderer}: drawing the structure as real blocks needs the block states
     * and positions, which the preview pipeline keeps private.</p>
     */
    public static List<net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo>
    blocks(ResourceLocation blueprint) {
        if (blueprint == null) return List.of();
        return BLOCKS.getOrDefault(blueprint, List.of());
    }

    /** {@code kuayue:test_ss8} -> {@code kuayue:blueprints/test_ss8.nbt}. */
    public static ResourceLocation blueprintFile(ResourceLocation blueprint) {
        return ResourceLocation.fromNamespaceAndPath(blueprint.getNamespace(),
                DIRECTORY + "/" + blueprint.getPath() + ".nbt");
    }

    /** Matches the blueprint items awarded by the tree to bundled vehicle structures. */
    @Nullable
    public static ResourceLocation vehicleFile(TreeSnapshot.NodeView node) {
        NodeLocation location = node.location();
        if (location.groupId().equals(ResourceLocation.fromNamespaceAndPath("kuayue", "carriage_blueprint_group"))
                && location.name().startsWith("node_")) {
            ResourceLocation file = vehicleFile(location.name().substring("node_".length()));
            if (file != null) return file;
        }
        for (var stack : node.blueprints()) {
            ResourceLocation item = BuiltInRegistries.ITEM.getKey(stack.getItem());
            if (!item.getNamespace().equals("kuayue")) continue;
            ResourceLocation file = vehicleFile(item.getPath());
            if (file != null) return file;
        }
        return null;
    }

    @Nullable
    private static ResourceLocation vehicleFile(String itemPath) {
        String vehicle = switch (itemPath) {
            case "head_df5_blueprint" -> "df5";
            case "head_df11_blueprint" -> "df11";
            case "head_df11g_blueprint" -> "df11g";
            case "head_df21_blueprint" -> "df21_modern";
            case "head_hxd3d_blueprint" -> "hxd3d";
            case "head_jy290_blueprint" -> "jy290";
            case "head_ss3_blueprint" -> "ss3";
            case "head_ss8_blueprint" -> "ss8";
            default -> null;
        };
        return vehicle == null ? null : ResourceLocation.fromNamespaceAndPath("kuayue", "schematic/" + vehicle + ".nbt");
    }

    /** Decodes a schematic file into its non-air structure blocks, cached by file id. */
    public static List<net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo>
    decodeBlocks(ResourceLocation file) {
        if (file == null) return List.of();
        List<net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo> cached = BLOCKS.get(file);
        if (cached != null) return cached;
        synchronized (LOCK) {
            cached = BLOCKS.get(file);
            if (cached != null) return cached;
            var minecraft = net.minecraft.client.Minecraft.getInstance();
            var level = minecraft.level;
            if (level == null) return List.of();
            Optional<Resource> resource = minecraft.getResourceManager().getResource(file);
            if (resource.isEmpty()) {
                BLOCKS.put(file, List.of());
                return List.of();
            }
            try (InputStream stream = resource.get().open()) {
                CompoundTag root = NbtIo.readCompressed(stream,
                        NbtAccounter.create(SchematicModelData.MAX_NBT_BYTES));
                var palette = root.contains("palettes", net.minecraft.nbt.Tag.TAG_LIST)
                        ? root.getList("palettes", net.minecraft.nbt.Tag.TAG_LIST).getList(0)
                        : root.getList("palette", net.minecraft.nbt.Tag.TAG_COMPOUND);
                for (int i = 0; i < palette.size(); i++) {
                    CompoundTag state = palette.getCompound(i);
                    ResourceLocation id = ResourceLocation.tryParse(state.getString("Name"));
                    if (id != null && BuiltInRegistries.BLOCK.containsKey(id)) continue;
                    state.putString("Name", "minecraft:air");
                    state.remove("Properties");
                }
                var decoded = List.copyOf(sliceIfNeeded(file, SchematicModelData.structure(root, level.holderLookup(Registries.BLOCK), 0)
                        .stream().filter(block -> !block.state().isAir()).toList()));
                BLOCKS.put(file, decoded);
                return decoded;
            } catch (Exception error) {
                TechTreeSystem.LOGGER.warn("Blueprint {} could not be decoded for 2D preview", file, error);
                BLOCKS.put(file, List.of());
                return List.of();
            }
        }
    }

    /**
     * DF11G is a twin-section locomotive: longitudinally slice it in half along its longest
     * horizontal axis so previews display a single section.
     */
    private static List<net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo>
    sliceIfNeeded(ResourceLocation file,
                  List<net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo> blocks) {
        if (file == null || blocks.isEmpty() || !file.getPath().contains("df11g")) return blocks;
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (var b : blocks) {
            int x = b.pos().getX();
            int z = b.pos().getZ();
            if (x < minX) minX = x;
            if (x > maxX) maxX = x;
            if (z < minZ) minZ = z;
            if (z > maxZ) maxZ = z;
        }
        boolean sliceX = (maxX - minX) >= (maxZ - minZ);
        int mid = sliceX ? (minX + maxX) / 2 : (minZ + maxZ) / 2;
        return blocks.stream()
                .filter(b -> sliceX ? b.pos().getX() <= mid : b.pos().getZ() <= mid)
                .toList();
    }

    /** Releases every open preview; a world change invalidates all of their GPU resources. */
    public static void closeAll() {
        synchronized (LOCK) {
            for (GuiModelPreview preview : OPEN.values()) {
                if (!preview.isClosed()) preview.close();
            }
            OPEN.clear();
            BLOCKS.clear();
            SOURCES.clear();
        }
        Blueprint2DPreview.clear();
    }
}
