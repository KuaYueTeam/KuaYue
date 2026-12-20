package cn.kycraft.kuayue.content.booking;

import com.google.gson.JsonParser;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.GsonHelper;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Client API for program entries declared in assets/&lt;namespace&gt;/kuayue_os/programs/*.json.
 * The optional folder field names a submenu under Programs.
 */
public final class KuaYueOsPrograms {
    private static final Map<ResourceLocation, Function<Context, Screen>> ENTRY_POINTS = new ConcurrentHashMap<>();
    private static final System.Logger LOGGER = System.getLogger(KuaYueOsPrograms.class.getName());
    private static final List<KuaYueOsSession.Program> EXTRA_BUILT_INS = new java.util.concurrent.CopyOnWriteArrayList<>();

    private KuaYueOsPrograms() { }

    /**
     * Registers built-in programs owned by a content module. Call before the KuaYueOS program
     * list is loaded; entries with the same id as a core built-in replace it.
     */
    public static void registerBuiltIns(List<KuaYueOsSession.Program> programs) {
        Objects.requireNonNull(programs, "programs");
        EXTRA_BUILT_INS.clear();
        EXTRA_BUILT_INS.addAll(programs);
    }

    /** A program should call close() from its screen's onClose() to return to KuaYueOS. */
    public record Context(String user, Runnable close) { }

    /** Register from client initialization, before opening KuaYueOS. */
    public static void register(ResourceLocation entryPoint, Function<Context, Screen> factory) {
        Objects.requireNonNull(entryPoint, "entryPoint");
        Objects.requireNonNull(factory, "factory");
        if (entryPoint.getNamespace().equals("kuayue") || ENTRY_POINTS.putIfAbsent(entryPoint, factory) != null) {
            throw new IllegalArgumentException("KuaYueOS entry point is reserved or already registered: " + entryPoint);
        }
    }

    static List<KuaYueOsSession.Program> load(ResourceManager resources) {
        List<KuaYueOsSession.Program> programs = new ArrayList<>();
        programs.addAll(KuaYueOsSession.BUILT_INS);
        // A content module may register its own definitions for built-in programs; they win by id.
        for (var registered : EXTRA_BUILT_INS) {
            programs.removeIf(program -> program.id().equals(registered.id()));
            programs.add(registered);
        }
        for (var file : resources.listResources("kuayue_os/programs", id -> id.getPath().endsWith(".json")).entrySet()) {
            try (var reader = file.getValue().openAsReader()) {
                var json = JsonParser.parseReader(reader).getAsJsonObject();
                var id = file.getKey().withPath(path -> path.substring("kuayue_os/programs/".length(), path.length() - 5));
                var entry = ResourceLocation.parse(GsonHelper.getAsString(json, "entry"));
                var title = GsonHelper.getAsString(json, "title").strip();
                if (title.isEmpty()) throw new IllegalArgumentException("Empty program title");
                var icon = ResourceLocation.parse(GsonHelper.getAsString(json, "icon", "kuayue:program"));
                int order = GsonHelper.getAsInt(json, "order", 100);
                var builtIn = programs.stream()
                        .filter(program -> program.id().equals(id)).findFirst();
                if (builtIn.isPresent()) {
                    var program = builtIn.get();
                    if (!entry.equals(id)) throw new IllegalArgumentException("Invalid built-in entry: " + entry);
                    programs.remove(program);
                    programs.add(new KuaYueOsSession.Program(id, title, icon, order,
                            GsonHelper.getAsString(json, "folder", program.folder()).strip(), program.open()));
                } else {
                    var factory = ENTRY_POINTS.get(entry);
                    if (factory == null) throw new IllegalArgumentException("Unknown program entry: " + entry);
                    programs.add(new KuaYueOsSession.Program(id, title, icon, order,
                            GsonHelper.getAsString(json, "folder", "").strip(), os -> factory.apply(new Context(os.user, () -> os.close(os.program(id))))));
                }
            } catch (IOException | RuntimeException e) {
                LOGGER.log(System.Logger.Level.WARNING, "Cannot load KuaYueOS program " + file.getKey(), e);
            }
        }
        programs.sort(Comparator.comparingInt(KuaYueOsSession.Program::order)
                .thenComparing(KuaYueOsSession.Program::id));
        return List.copyOf(programs);
    }
}
