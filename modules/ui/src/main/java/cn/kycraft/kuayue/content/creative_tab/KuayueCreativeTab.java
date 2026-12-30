package cn.kycraft.kuayue.content.creative_tab;

import cn.kycraft.kuayue.packs.ParcelManifest;
import cn.kycraft.kuayue.packs.bootstrap.KuaYuePackBootstrap;
import cn.kycraft.kuayue.packs.bootstrap.StartupPackSnapshot;
import cn.kycraft.kuayue.packs.origin.PackOriginIndex;
import cn.kycraft.kuayue.packs.origin.SystemOriginTagIds;
import cn.kycraft.kuayue.packs.runtime.PackResourceSnapshotter;
import cn.kycraft.kuayue.packs.state.PackRuntimeState;
import cn.kycraft.lattice.core.resource.source.ResourceSnapshot;
import cn.kycraft.lattice.rendering.models.mc.scene.SchematicModelData;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.annotation.Nullable;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * A creative tab that centrally manages the sections of all active KuaYue train packs.
 *
 * <p>The tab's content is organized as a two-level hierarchy:</p>
 * <ul>
 *     <li>a {@link Section} corresponds to one train pack and owns the pack's display name;</li>
 *     <li>a {@link Page} corresponds to one parcel ({@code parcel.json}) of that pack and owns
 *     the blueprint schematics stored below the parcel root.</li>
 * </ul>
 *
 * <p>By default, every active pack contributes one section, in snapshot order, and each
 * section's pages follow the parcel order declared in the pack manifest. Pages whose parcel
 * claims no creative items are hidden, and sections left without any visible page are omitted.
 * Calling {@link KuayueTabBuilder#pack(String, String)} restricts the tab to the explicitly
 * listed packs. The client opens on a catalog view listing sections and their pages with a
 * model search box and a favorites sidebar, and renders the selected section and page through
 * LDLib2 in either a blueprint preview view or an item grid view, while the item grid keeps the
 * vanilla creative inventory interaction and the chin offers a quick-acquire Create schematic
 * item for the current parcel. Parcels may own multiple schematics; the page exposes all of them
 * in sorted order and the blueprint preview can switch between them.</p>
 */
public class KuayueCreativeTab extends CreativeModeTab {

    /** Default blueprint directory, interpreted relative to each parcel root. */
    public static final String DEFAULT_BLUEPRINT_PATH = "assets/kuayue/schematic";

    /** Panel texture drawn while the blueprint preview view is active. */
    public static final ResourceLocation BLUEPRINT_BACKGROUND = ResourceLocation.fromNamespaceAndPath(
            "kuayue",
            "textures/gui/container/creative_inventory/tab_items_blueprint.png"
    );
    /** Panel texture drawn while the item grid view is active. */
    public static final ResourceLocation ITEMS_BACKGROUND = ResourceLocation.fromNamespaceAndPath(
            "kuayue",
            "textures/gui/container/creative_inventory/tab_items_ky.png"
    );
    /** Panel texture drawn while the catalog view is active. */
    public static final ResourceLocation CATALOG_BACKGROUND = ResourceLocation.fromNamespaceAndPath(
            "kuayue",
            "textures/gui/container/creative_inventory/tab_items_catalog.png"
    );

    private static final Logger LOGGER = LoggerFactory.getLogger(KuayueCreativeTab.class);
    private static final String SCHEMATIC_EXTENSION = ".nbt";
    /** Maximum compressed blueprint size accepted from a pack snapshot. */
    private static final int MAX_COMPRESSED_BLUEPRINT_BYTES = 512 * 1024;
    /** Number of decoded schematic blueprints retained per page. */
    private static final int PAGE_BLUEPRINT_CACHE_SIZE = 4;

    @Nullable
    private final List<PackBinding> packBindings;
    private final String defaultBlueprintPath;
    @Nullable
    private volatile List<Section> sections;

    protected KuayueCreativeTab(CreativeModeTab.Builder builder) {
        super(builder);
        if (builder instanceof KuayueTabBuilder kuayueTabBuilder) {
            this.packBindings = kuayueTabBuilder.packBindings == null
                    ? null
                    : List.copyOf(kuayueTabBuilder.packBindings);
            this.defaultBlueprintPath = kuayueTabBuilder.defaultBlueprintPath;
        } else {
            // Registered through Lattice's standard CreativeTabReg, which starts from a plain
            // vanilla builder: manage every active pack with the default blueprint path.
            this.packBindings = null;
            this.defaultBlueprintPath = DEFAULT_BLUEPRINT_PATH;
        }
    }

    /**
     * Keeps the blueprint tab visible in the creative inventory even when no item stacks have
     * been assigned to its pages yet.
     */
    @Override
    public boolean hasAnyItems() {
        return true;
    }

    /**
     * Returns the vanilla creative panel texture as the tab's background. The LDLib2 panel
     * redraws the full 221x136 custom texture (main panel plus the left chin) shifted 26 pixels
     * to the left, so the vanilla blit only needs an aligned rounded-corner backdrop behind it.
     */
    @Override
    public ResourceLocation getBackgroundTexture() {
        return ResourceLocation.withDefaultNamespace(
                "textures/gui/container/creative_inventory/tab_items.png"
        );
    }

    /**
     * Returns every section managed by this tab, loaded lazily on first access.
     *
     * <p>When no explicit packs were added through {@link KuayueTabBuilder#pack(String)},
     * all active packs in the startup snapshot become sections. Each section's pages follow
     * the parcel order of its pack manifest, and each page loads its blueprints only from
     * that parcel's own root. Pages whose parcel claims no items are hidden, and sections
     * with no remaining pages are omitted.</p>
     *
     * @return an unmodifiable list of sections, or an empty list when no pack snapshot is
     *         available or the selected packs are not active
     */
    public List<Section> getSections() {
        List<Section> cached = sections;
        if (cached != null) {
            return cached;
        }
        synchronized (this) {
            cached = sections;
            if (cached == null) {
                StartupPackSnapshot snapshot = KuaYuePackBootstrap.snapshot().orElse(null);
                if (snapshot == null) {
                    return List.of();
                }
                cached = buildSections(snapshot);
                sections = cached;
            }
        }
        return cached;
    }

    private List<Section> buildSections(StartupPackSnapshot snapshot) {
        List<Section> built = new ArrayList<>();
        if (packBindings != null) {
            for (PackBinding binding : packBindings) {
                if (isPackExcluded(binding.packId())) {
                    continue;
                }
                StartupPackSnapshot.ManagedPackRoot root = snapshot.resourceRoot(binding.packId());
                if (root == null) {
                    continue;
                }
                Section section = buildSection(root, binding.blueprintPath());
                if (!section.getPages().isEmpty()) {
                    built.add(section);
                }
            }
        } else {
            for (StartupPackSnapshot.ManagedPackRoot root : snapshot.resourceRoots()) {
                if (isPackExcluded(root.id())) {
                    continue;
                }
                Section section = buildSection(root, defaultBlueprintPath);
                if (!section.getPages().isEmpty()) {
                    built.add(section);
                }
            }
        }
        return Collections.unmodifiableList(built);
    }

    private static boolean isPackExcluded(String packId) {
        return PackRuntimeState.isRegistrationSelectionFinalized()
                && !PackRuntimeState.registeredPackIds().contains(packId);
    }

    private static Section buildSection(
            StartupPackSnapshot.ManagedPackRoot root,
            String blueprintPath
    ) {
        List<Page> pages = new ArrayList<>();
        // Captured roots are emitted in manifest parcel order. The parcel manifest map is a
        // copy and does not guarantee iteration order, so walk the roots to keep page order.
        for (PackResourceSnapshotter.CapturedRoot captured : root.capture().roots()) {
            String parcelId = captured.parcelId();
            if (parcelId == null) {
                continue;
            }
            ParcelManifest parcel = root.parcels().get(parcelId);
            if (parcel == null) {
                continue;
            }
            Page page = new Page(
                    root.id(),
                    parcel.id(),
                    parcel.nameKey(),
                    parcel.descriptionKey(),
                    blueprintPath
            );
            if (page.getItems().isEmpty()) {
                continue;
            }
            pages.add(page);
        }
        return new Section(root.id(), pages);
    }

    /**
     * Scans the blueprint directory of one KuaYue train pack across all the pack's roots
     * and reads every Create schematic ({@code .nbt}) file below it.
     *
     * <p>When the same relative blueprint path exists in several roots, the higher-rank root
     * wins.</p>
     *
     * @param packName      pack ID declared in {@code pack.json}
     * @param blueprintPath blueprint directory inside the pack as a logical resource path, for
     *                      example {@code assets/kuayue/schematic}; a resource location such as
     *                      {@code kuayue:schematic} is accepted as shorthand
     * @return decoded schematics keyed by their path relative to {@code blueprintPath}, or an
     *         empty map when the pack, directory, or blueprint files are unavailable
     * @see #loadSchematics(String, String, String)
     */
    public static Map<String, StructureTemplate> loadSchematics(String packName, String blueprintPath) {
        Objects.requireNonNull(packName, "packName");
        Objects.requireNonNull(blueprintPath, "blueprintPath");
        return loadSchematicsFromRoots(packName, blueprintPath, null);
    }

    /**
     * Scans the blueprint directory of one parcel inside a KuaYue train pack and reads every
     * Create schematic ({@code .nbt}) file below it.
     *
     * <p>Only the captured root belonging to {@code parcelId} is searched, so blueprints are
     * owned by their page and are not borrowed from other parcels or the pack root.</p>
     *
     * @param packName      pack ID declared in {@code pack.json}
     * @param parcelId      parcel ID declared in {@code parcel.json}
     * @param blueprintPath blueprint directory inside the parcel root, interpreted as in
     *                      {@link #loadSchematics(String, String)}
     * @return decoded schematics keyed by their path relative to {@code blueprintPath}, or an
     *         empty map when the pack, parcel, directory, or blueprint files are unavailable
     */
    public static Map<String, StructureTemplate> loadSchematics(
            String packName,
            String parcelId,
            String blueprintPath
    ) {
        Objects.requireNonNull(packName, "packName");
        Objects.requireNonNull(parcelId, "parcelId");
        Objects.requireNonNull(blueprintPath, "blueprintPath");
        return loadSchematicsFromRoots(packName, blueprintPath, parcelId);
    }

    private static Map<String, StructureTemplate> loadSchematicsFromRoots(
            String packName,
            String blueprintPath,
            @Nullable String parcelId
    ) {
        Map<String, BlueprintData> data = loadBlueprintDataFromRoots(packName, blueprintPath, parcelId);
        if (data.isEmpty()) {
            return Map.of();
        }
        Map<String, StructureTemplate> blueprints = new LinkedHashMap<>();
        for (Map.Entry<String, BlueprintData> entry : data.entrySet()) {
            blueprints.put(entry.getKey(), entry.getValue().template());
        }
        return Collections.unmodifiableMap(blueprints);
    }

    private record BlueprintScope(
            String packName,
            String directory,
            List<PackResourceSnapshotter.CapturedRoot> roots
    ) {
        boolean matches(String logicalPath) {
            return logicalPath.startsWith(directory + "/")
                    && logicalPath.endsWith(SCHEMATIC_EXTENSION);
        }

        String relativePath(String logicalPath) {
            return logicalPath.substring(directory.length() + 1);
        }

        String logicalPath(String relativePath) {
            return directory + "/" + relativePath;
        }
    }

    @Nullable
    private static BlueprintScope resolveBlueprintScope(
            String packName,
            String blueprintPath,
            @Nullable String parcelId
    ) {
        StartupPackSnapshot snapshot = KuaYuePackBootstrap.snapshot().orElse(null);
        if (snapshot == null) {
            return null;
        }
        if (isPackExcluded(packName)) {
            return null;
        }
        StartupPackSnapshot.ManagedPackRoot pack = snapshot.resourceRoot(packName);
        if (pack == null) {
            return null;
        }
        String directory = normalizeBlueprintDirectory(blueprintPath);
        if (directory.isEmpty()) {
            return null;
        }
        List<PackResourceSnapshotter.CapturedRoot> roots = new ArrayList<>();
        for (PackResourceSnapshotter.CapturedRoot root : pack.capture().roots()) {
            if (parcelId != null && !parcelId.equals(root.parcelId())) {
                continue;
            }
            roots.add(root);
        }
        return new BlueprintScope(packName, directory, List.copyOf(roots));
    }

    private static Map<String, BlueprintData> loadBlueprintDataFromRoots(
            String packName,
            String blueprintPath,
            @Nullable String parcelId
    ) {
        BlueprintScope scope = resolveBlueprintScope(packName, blueprintPath, parcelId);
        if (scope == null) {
            return Map.of();
        }
        Map<String, BlueprintData> blueprints = new LinkedHashMap<>();
        for (PackResourceSnapshotter.CapturedRoot root : scope.roots()) {
            try (ResourceSnapshot resources = root.source().capture()) {
                for (ResourceSnapshot.LocatedResourceFile file : resources.files()) {
                    String logicalPath = file.descriptor().logicalPath();
                    if (!scope.matches(logicalPath)) {
                        continue;
                    }
                    BlueprintData blueprint = readBlueprint(file);
                    if (blueprint != null) {
                        blueprints.put(scope.relativePath(logicalPath), blueprint);
                    }
                }
            } catch (IOException failure) {
                LOGGER.warn(
                        "Unable to capture pack {} root {} while scanning blueprints under {}",
                        packName,
                        root.rootId(),
                        scope.directory(),
                        failure
                );
            }
        }
        return Collections.unmodifiableMap(blueprints);
    }

    private static List<String> loadBlueprintPathsFromRoots(
            String packName,
            String blueprintPath,
            @Nullable String parcelId
    ) {
        BlueprintScope scope = resolveBlueprintScope(packName, blueprintPath, parcelId);
        if (scope == null) {
            return List.of();
        }
        LinkedHashSet<String> paths = new LinkedHashSet<>();
        for (PackResourceSnapshotter.CapturedRoot root : scope.roots()) {
            try (ResourceSnapshot resources = root.source().capture()) {
                for (ResourceSnapshot.LocatedResourceFile file : resources.files()) {
                    String logicalPath = file.descriptor().logicalPath();
                    if (scope.matches(logicalPath)) {
                        paths.add(scope.relativePath(logicalPath));
                    }
                }
            } catch (IOException failure) {
                LOGGER.warn(
                        "Unable to capture pack {} root {} while scanning blueprints under {}",
                        packName,
                        root.rootId(),
                        scope.directory(),
                        failure
                );
            }
        }
        return List.copyOf(paths);
    }

    @Nullable
    private static BlueprintData readBlueprintFromRoots(
            String packName,
            String blueprintPath,
            @Nullable String parcelId,
            String relativePath
    ) {
        BlueprintScope scope = resolveBlueprintScope(packName, blueprintPath, parcelId);
        if (scope == null) {
            return null;
        }
        String logicalPath = scope.logicalPath(relativePath);
        BlueprintData found = null;
        for (PackResourceSnapshotter.CapturedRoot root : scope.roots()) {
            try (ResourceSnapshot resources = root.source().capture()) {
                for (ResourceSnapshot.LocatedResourceFile file : resources.files()) {
                    if (!logicalPath.equals(file.descriptor().logicalPath())) {
                        continue;
                    }
                    BlueprintData blueprint = readBlueprint(file);
                    if (blueprint != null) {
                        found = blueprint;
                    }
                }
            } catch (IOException failure) {
                LOGGER.warn(
                        "Unable to capture pack {} root {} while reading blueprint {}",
                        packName,
                        root.rootId(),
                        logicalPath,
                        failure
                );
            }
        }
        return found;
    }

    @Nullable
    private static BlueprintData readBlueprint(ResourceSnapshot.LocatedResourceFile file) {
        try (InputStream input = file.open()) {
            byte[] nbt = CreativeSchematicFiles.readBounded(input, MAX_COMPRESSED_BLUEPRINT_BYTES);
            if (nbt == null) {
                LOGGER.warn(
                        "Skipping schematic blueprint {}: compressed size exceeds {} bytes",
                        file.descriptor().logicalPath(),
                        MAX_COMPRESSED_BLUEPRINT_BYTES
                );
                return null;
            }
            CompoundTag root = NbtIo.readCompressed(
                    new ByteArrayInputStream(nbt),
                    NbtAccounter.create(SchematicModelData.MAX_NBT_BYTES)
            );
            StructureTemplate template = new StructureTemplate();
            template.load(BuiltInRegistries.BLOCK.asLookup(), root);
            return new BlueprintData(template, nbt);
        } catch (IOException | RuntimeException failure) {
            LOGGER.warn(
                    "Skipping unreadable schematic blueprint {}",
                    file.descriptor().logicalPath(),
                    failure
            );
            return null;
        }
    }

    private static String normalizeBlueprintDirectory(String blueprintPath) {
        String normalized = blueprintPath.trim().replace('\\', '/');
        while (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        int colon = normalized.indexOf(':');
        if (colon > 0
                && !normalized.startsWith("assets/")
                && !normalized.startsWith("data/")) {
            normalized = "assets/"
                    + normalized.substring(0, colon)
                    + "/"
                    + normalized.substring(colon + 1);
        }
        return normalized;
    }

    /**
     * Finds the page of the registered {@link KuayueCreativeTab} matching the given pack and
     * parcel IDs. Used by the server to validate quick-acquire blueprint requests against the
     * authoritative pack snapshot instead of trusting client-supplied paths.
     *
     * @param packId  pack ID declared in {@code pack.json}
     * @param parcelId parcel ID declared in {@code parcel.json}
     * @return the matching page, or an empty optional when no registered tab exposes it
     */
    static Optional<Page> findPage(String packId, String parcelId) {
        for (CreativeModeTab tab : BuiltInRegistries.CREATIVE_MODE_TAB) {
            if (!(tab instanceof KuayueCreativeTab kuayueTab)) {
                continue;
            }
            for (Section section : kuayueTab.getSections()) {
                if (!section.getPackId().equals(packId)) {
                    continue;
                }
                for (Page page : section.getPages()) {
                    if (page.getParcelId().equals(parcelId)) {
                        return Optional.of(page);
                    }
                }
            }
        }
        return Optional.empty();
    }

    private record PackBinding(String packId, String blueprintPath) {
    }

    private record BlueprintData(StructureTemplate template, byte[] nbt) {
        private BlueprintData {
            Objects.requireNonNull(template, "template");
            Objects.requireNonNull(nbt, "nbt");
        }
    }

    /**
     * One section of a creative tab, corresponding to one train pack.
     */
    public static final class Section {

        private final String packId;
        private final List<Page> pages;

        Section(String packId, List<Page> pages) {
            this.packId = packId;
            this.pages = List.copyOf(pages);
        }

        /** Returns the ID of the pack represented by this section. */
        public String getPackId() {
            return packId;
        }

        /**
         * Returns the visible pages owned by this section in pack manifest parcel order. Pages
         * whose parcel claims no items are hidden and therefore not included.
         */
        public List<Page> getPages() {
            return pages;
        }

        /**
         * Returns the page at the given index.
         *
         * @param index zero-based page index
         * @return the page, or {@code null} when the index is out of range
         */
        @Nullable
        public Page getPage(int index) {
            return index >= 0 && index < pages.size() ? pages.get(index) : null;
        }
    }

    /**
     * One page of a section, corresponding to one parcel of the pack manifest.
     *
     * <p>The page owns the schematic blueprints found below its parcel root and the items
     * claimed by that parcel. Both are loaded lazily on first access and cached per page.</p>
     */
    public static final class Page {

        private final String packId;
        private final String parcelId;
        private final String nameKey;
        @Nullable
        private final String descriptionKey;
        private final String blueprintPath;
        private final Map<String, BlueprintData> blueprintCache =
                new LinkedHashMap<>(PAGE_BLUEPRINT_CACHE_SIZE, 0.75f, true) {
                    @Override
                    protected boolean removeEldestEntry(Map.Entry<String, BlueprintData> eldest) {
                        return size() > PAGE_BLUEPRINT_CACHE_SIZE;
                    }
                };
        @Nullable
        private volatile List<String> schematicPaths;
        @Nullable
        private volatile List<ItemStack> items;

        Page(
                String packId,
                String parcelId,
                String nameKey,
                @Nullable String descriptionKey,
                String blueprintPath
        ) {
            this.packId = packId;
            this.parcelId = parcelId;
            this.nameKey = nameKey;
            this.descriptionKey = descriptionKey;
            this.blueprintPath = blueprintPath;
        }

        /** Returns the ID of the pack that owns this page. */
        public String getPackId() {
            return packId;
        }

        /** Returns the parcel ID declared in {@code parcel.json}. */
        public String getParcelId() {
            return parcelId;
        }

        /** Returns the translation key of the parcel display name. */
        public String getNameKey() {
            return nameKey;
        }

        /** Returns the translation key of the parcel description, or {@code null} when unset. */
        @Nullable
        public String getDescriptionKey() {
            return descriptionKey;
        }

        /** Returns the blueprint directory searched below this parcel's root. */
        public String getBlueprintPath() {
            return blueprintPath;
        }

        @Nullable
        private BlueprintData blueprintData(String relativePath) {
            if (relativePath == null) {
                return null;
            }
            synchronized (blueprintCache) {
                BlueprintData cached = blueprintCache.get(relativePath);
                if (cached != null) {
                    return cached;
                }
            }
            BlueprintData loaded = readBlueprintFromRoots(packId, blueprintPath, parcelId, relativePath);
            if (loaded == null) {
                return null;
            }
            synchronized (blueprintCache) {
                blueprintCache.put(relativePath, loaded);
            }
            return loaded;
        }

        /**
         * Returns every schematic blueprint found below this page's parcel root, decoding
         * blueprints on demand and retaining only a bounded number of decoded copies.
         *
         * @return an unmodifiable map of relative blueprint path to decoded schematic, or an
         *         empty map when no readable blueprints exist
         * @see #loadSchematics(String, String, String)
         */
        public Map<String, StructureTemplate> getSchematics() {
            List<String> paths = getSchematicPaths();
            if (paths.isEmpty()) {
                return Map.of();
            }
            Map<String, StructureTemplate> loaded = new LinkedHashMap<>();
            for (String path : paths) {
                BlueprintData data = blueprintData(path);
                if (data != null) {
                    loaded.put(path, data.template());
                }
            }
            return Collections.unmodifiableMap(loaded);
        }

        /**
         * Returns all readable schematic blueprint paths owned by this page, sorted by their
         * relative path. A parcel may contain more than one schematic; the UI lets the player
         * cycle through them in the blueprint preview.
         *
         * @return an unmodifiable list of relative blueprint paths in sorted order, or an empty
         *         list when no blueprint is available
         */
        public List<String> getSchematicPaths() {
            List<String> cached = schematicPaths;
            if (cached == null) {
                synchronized (this) {
                    cached = schematicPaths;
                    if (cached == null) {
                        List<String> paths = new ArrayList<>(
                                loadBlueprintPathsFromRoots(packId, blueprintPath, parcelId)
                        );
                        paths.sort(Comparator.naturalOrder());
                        cached = Collections.unmodifiableList(paths);
                        schematicPaths = cached;
                    }
                }
            }
            return cached;
        }

        /**
         * Returns the decoded schematic blueprint for one relative path owned by this page.
         *
         * @param relativePath relative blueprint path as returned by
         *                     {@link #getSchematicPaths()}
         * @return the decoded schematic, or an empty optional when the path is unknown
         */
        public Optional<StructureTemplate> getSchematic(String relativePath) {
            BlueprintData data = blueprintData(relativePath);
            return data == null ? Optional.empty() : Optional.of(data.template());
        }

        /**
         * Returns the raw compressed NBT bytes for one relative blueprint path owned by this
         * page, suitable for writing a Create schematic file.
         *
         * @param relativePath relative blueprint path as returned by
         *                     {@link #getSchematicPaths()}
         * @return a fresh copy of the blueprint's bytes, or an empty optional when the path is
         *         unknown
         */
        public Optional<byte[]> getSchematicBytes(String relativePath) {
            BlueprintData data = blueprintData(relativePath);
            return data == null ? Optional.empty() : Optional.of(data.nbt().clone());
        }

        /**
         * Returns the relative blueprint path of the schematic shown first in this page's
         * preview, chosen as the alphabetically first relative path.
         *
         * @return the primary blueprint path, or an empty optional when no blueprint is
         *         available
         */
        public Optional<String> getPrimarySchematicPath() {
            List<String> paths = getSchematicPaths();
            return paths.isEmpty() ? Optional.empty() : Optional.of(paths.get(0));
        }

        /**
         * Returns the raw compressed NBT bytes of the primary schematic, suitable for writing a
         * Create schematic item or file.
         *
         * @return a fresh copy of the primary blueprint's bytes, or an empty optional when no
         *         blueprint is available
         */
        public Optional<byte[]> getPrimarySchematicBytes() {
            List<String> paths = getSchematicPaths();
            return paths.isEmpty() ? Optional.empty() : getSchematicBytes(paths.get(0));
        }

        /**
         * Returns the blueprint schematic shown first in this page's preview, chosen as the
         * alphabetically first relative blueprint path.
         *
         * @return the primary schematic, or an empty optional when no blueprint is available
         */
        public Optional<StructureTemplate> getPrimarySchematic() {
            List<String> paths = getSchematicPaths();
            return paths.isEmpty() ? Optional.empty() : getSchematic(paths.get(0));
        }

        /**
         * Returns the creative item stacks belonging to this parcel, loaded lazily on first
         * access.
         *
         * <p>Items are resolved from the pack origin index first, so they follow the origin
         * index's item ID order. When no origin index is available, the generated parcel origin
         * tag is used instead.</p>
         *
         * @return an unmodifiable list of single-count item stacks, or an empty list when the
         *         parcel claims no items or its identity is invalid
         */
        public List<ItemStack> getItems() {
            List<ItemStack> cached = items;
            if (cached == null) {
                synchronized (this) {
                    cached = items;
                    if (cached == null) {
                        cached = loadItems();
                        if (!cached.isEmpty()) {
                            items = cached;
                        }
                    }
                }
            }
            return cached;
        }

        private List<ItemStack> loadItems() {
            ResourceLocation parcelLocation = ResourceLocation.tryParse(parcelId);
            if (parcelLocation == null) {
                return List.of();
            }
            PackOriginIndex origin = KuaYuePackBootstrap.originIndex().orElse(null);
            if (origin != null) {
                List<ItemStack> resolved = new ArrayList<>();
                for (PackOriginIndex.Product product : origin.sortedItems()) {
                    if (!packId.equals(product.packId())
                            || !parcelLocation.equals(product.parcelId())) {
                        continue;
                    }
                    Item item = BuiltInRegistries.ITEM.get(product.id());
                    if (item != Items.AIR) {
                        resolved.add(new ItemStack(item));
                    }
                }
                if (!resolved.isEmpty()) {
                    return Collections.unmodifiableList(resolved);
                }
            }
            List<Item> taggedItems = new ArrayList<>();
            try {
                TagKey<Item> tag = TagKey.create(
                        Registries.ITEM,
                        SystemOriginTagIds.parcel(packId, parcelLocation)
                );
                BuiltInRegistries.ITEM.getTag(tag).ifPresent(holders -> {
                    for (Holder<Item> holder : holders) {
                        Item item = holder.value();
                        if (item != Items.AIR) {
                            taggedItems.add(item);
                        }
                    }
                });
            } catch (IllegalArgumentException ignored) {
                return List.of();
            }
            if (taggedItems.isEmpty()) {
                return List.of();
            }
            taggedItems.sort(Comparator.comparing(
                    item -> BuiltInRegistries.ITEM.getKey(item).toString()
            ));
            List<ItemStack> resolved = new ArrayList<>(taggedItems.size());
            for (Item item : taggedItems) {
                resolved.add(new ItemStack(item));
            }
            return Collections.unmodifiableList(resolved);
        }
    }

    /**
     * Builder for {@link KuayueCreativeTab}.
     *
     * <p>Without any {@link #pack(String)} call, the tab automatically manages one section per
     * active pack. Each call to {@link #pack(String)} or {@link #pack(String, String)} adds an
     * explicit section instead, in call order.</p>
     */
    public static class KuayueTabBuilder extends CreativeModeTab.Builder {

        @Nullable
        private List<PackBinding> packBindings;
        private String defaultBlueprintPath = KuayueCreativeTab.DEFAULT_BLUEPRINT_PATH;

        public KuayueTabBuilder(Row row, int column) {
            super(row, column);
            withTabFactory(KuayueCreativeTab::new);
            // The LDLib2 UI draws the section/page title bars and scrollbar itself.
            noScrollBar();
            hideTitle();
        }

        /**
         * Sets the default blueprint directory used by sections that do not specify one.
         *
         * @param blueprintPath blueprint directory inside each parcel root, interpreted as in
         *                      {@link #loadSchematics(String, String)}
         * @return this builder
         */
        public KuayueTabBuilder blueprintPath(String blueprintPath) {
            this.defaultBlueprintPath = Objects.requireNonNull(blueprintPath, "blueprintPath");
            return this;
        }

        /**
         * Adds an explicit section for a KuaYue train pack using the current default blueprint
         * directory.
         *
         * @param packName pack ID declared in {@code pack.json}
         * @return this builder
         */
        public KuayueTabBuilder pack(String packName) {
            Objects.requireNonNull(packName, "packName");
            return pack(packName, defaultBlueprintPath);
        }

        /**
         * Adds an explicit section for a KuaYue train pack and the blueprint directory its
         * parcel pages preview.
         *
         * @param packName      pack ID declared in {@code pack.json}
         * @param blueprintPath blueprint directory inside each parcel root, interpreted as in
         *                      {@link #loadSchematics(String, String)}
         * @return this builder
         */
        public KuayueTabBuilder pack(String packName, String blueprintPath) {
            Objects.requireNonNull(packName, "packName");
            Objects.requireNonNull(blueprintPath, "blueprintPath");
            if (packBindings == null) {
                packBindings = new ArrayList<>();
            }
            packBindings.add(new PackBinding(packName, blueprintPath));
            return this;
        }
    }
}
