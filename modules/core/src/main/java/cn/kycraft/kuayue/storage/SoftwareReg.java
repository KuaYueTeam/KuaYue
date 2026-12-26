package cn.kycraft.kuayue.storage;

import cn.kycraft.lattice.registration.Reg;
import cn.kycraft.lattice.registration.core.RegisterContext;
import cn.kycraft.lattice.registration.core.ResourceLocationModifiers;
import cn.kycraft.lattice.registration.minecraft.item.ItemReg;
import cn.kycraft.lattice.registration.stages.RegistrationStage;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;

import java.util.*;
import java.util.function.BiConsumer;

/**
 * One installable application and its automatically registered {@code <name>_floppy} item.
 * Attach to the owning mod's Lattice registry before item registration on both sides.
 * For example {@code SoftwareReg.of("editor", "Editor", 20, EditorMenu::open).setParent(REGISTRY)}.
 * The parent supplies the namespace. The mod supplies its item model, translation and desktop icon.
 */
public final class SoftwareReg extends Reg<SoftwareReg, SoftwareReg.Entry> {
    private static final Map<ResourceLocation, Entry> CATALOG = new TreeMap<>();
    private final String name;
    private final String title;
    private final int order;
    private final BiConsumer<ServerPlayer, Workstation> launcher;
    private final ItemReg<Item> floppy;
    private ResourceLocation icon;
    private String folder = "铁路工具";
    private boolean retainSession;
    private Entry entry;

    /** Immutable runtime definition. A suite unlocks existing desktop windows with one disk. */
    public record Entry(ResourceLocation id, String title, int order, ResourceLocation icon,
                        String folder, boolean retainSession, ItemReg<Item> floppy,
                        BiConsumer<ServerPlayer, Workstation> launcher) {
        /** Only applications with a server launcher get their own desktop shortcut. */
        public boolean standalone() { return launcher != null; }
    }

    private SoftwareReg(String name, String title, int order, BiConsumer<ServerPlayer, Workstation> launcher) {
        this.name = Objects.requireNonNull(name);
        this.title = Objects.requireNonNull(title);
        this.order = order;
        this.launcher = launcher;
        floppy = ItemReg.<Item>of(name + "_floppy",
                properties -> new InstallationDisk(properties.stacksTo(1), getEntry().id())).setParent(this);
    }

    /** Declare an application whose launcher runs on the logical server. */
    public static SoftwareReg of(String name, String title, int order, BiConsumer<ServerPlayer, Workstation> launcher) {
        return new SoftwareReg(name, title, order, Objects.requireNonNull(launcher));
    }

    /** Declare the installation disk for a group of built-in desktop windows. */
    public static SoftwareReg suite(String name, String title) {
        return new SoftwareReg(name, title, 0, null);
    }

    /** Override the default textures/gui/booking/&lt;name&gt;.png icon. */
    public SoftwareReg icon(ResourceLocation icon) { this.icon = Objects.requireNonNull(icon); return this; }

    /** Set the start menu folder. An empty folder places the shortcut at the root. */
    public SoftwareReg folder(String folder) { this.folder = Objects.requireNonNull(folder); return this; }

    /** Keep this application's volatile session when its last foreground window closes. */
    public SoftwareReg retainSession() { retainSession = true; return this; }

    /** The child item registration, available before the item event for further configuration. */
    public ItemReg<Item> floppy() { return floppy; }

    /** Resolve the stable application id with the same inherited namespace as its disk. */
    public ResourceLocation resolveId() {
        return applyProperties(ResourceLocation.class, transform(ResourceLocationModifiers.ID,
                ResourceLocation.withDefaultNamespace(name)));
    }

    @Override public void register(RegisterContext<?> context) {
        context.onStage(RegistrationStage.REGISTER_EVENT, event -> {
            if (event.getRegistryKey() != Registries.ITEM) return;
            var id = resolveId();
            var texture = icon != null ? icon : id.withPath("textures/gui/booking/" + id.getPath() + ".png");
            var definition = new Entry(id, title, order, texture, folder, retainSession, floppy, launcher);
            if (CATALOG.putIfAbsent(id, definition) != null)
                throw new IllegalStateException("Duplicate workstation software " + id);
            entry = definition;
        });
    }

    @Override public Entry getEntry() {
        if (entry == null) throw new IllegalStateException("Software not registered: " + name);
        return entry;
    }

    /** Registered software in stable id order after the item registry event. */
    public static Collection<Entry> entries() { return Collections.unmodifiableCollection(CATALOG.values()); }

    /** Resolve an optional desktop entry. */
    public static Entry find(ResourceLocation id) { return CATALOG.get(id); }

    /** Reject unknown programs before changing the physical computer's state. */
    public static Entry require(ResourceLocation id) {
        var app = find(id);
        if (app == null) throw new IllegalArgumentException("缺少对应的软件模块");
        return app;
    }

    /** Namespaced wire id. Unqualified shortcut names cannot select an application. */
    public static Entry parse(String name) {
        var id = ResourceLocation.tryParse(name);
        if (id == null || !id.toString().equals(name)) throw new IllegalArgumentException("软件标识无效");
        return require(id);
    }

    /** Local software id for a built-in module. */
    public static ResourceLocation builtin(String path) {
        return ResourceLocation.fromNamespaceAndPath("kuayue", path);
    }

    /** Retain existing KuaYue disk keys and qualify add-on keys to avoid path collisions. */
    public static String key(ResourceLocation id) {
        return id.getNamespace().equals("kuayue") ? id.getPath() : id.toString();
    }

    /** Let the item handle the click before the normal computer desktop is opened. */
    public static boolean isFloppy(Item item) { return item instanceof InstallationDisk; }

    private static final class InstallationDisk extends Item {
        private final ResourceLocation id;

        InstallationDisk(Properties properties, ResourceLocation id) {
            super(properties);
            this.id = id;
        }

        @Override public InteractionResult useOn(UseOnContext context) {
            if (!(context.getLevel().getBlockEntity(context.getClickedPos()) instanceof Workstation.Terminal pc)
                    || !pc.computer()) return InteractionResult.PASS;
            if (context.getPlayer() instanceof ServerPlayer player) pc.offerInstall(player, id);
            return InteractionResult.sidedSuccess(context.getLevel().isClientSide);
        }
    }
}
