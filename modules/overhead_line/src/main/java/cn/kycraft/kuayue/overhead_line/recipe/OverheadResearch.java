package cn.kycraft.kuayue.overhead_line.recipe;

import cn.kycraft.kuayue.content.tech_tree.*;
import cn.kycraft.kuayue.content.tech_tree.net.TechTreePushes;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

public final class OverheadResearch {
    private static final JsonObject INDEX = load();
    private static final JsonObject NODES = INDEX.getAsJsonObject("nodes");
    private static final JsonObject RECIPES = INDEX.getAsJsonObject("recipes");

    private static JsonObject load() {
        try (var in = OverheadResearch.class.getResourceAsStream("/kuayue/overhead_research.json")) {
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (Exception e) {
            throw new IllegalStateException("Cannot read overhead research index", e);
        }
    }

    public static void init() {
        RECIPES.entrySet().forEach(entry -> {
            if (!entry.getValue().isJsonNull() && !NODES.has(entry.getValue().getAsString()))
                LogUtils.getLogger().error("Denied recipe {}: unknown node {}", entry.getKey(), entry.getValue());
        });
        var bus = NeoForge.EVENT_BUS;
        bus.addListener(OverheadResearch::teach);
        bus.addListener((PlayerContainerEvent.Open event) -> {
            if (event.getEntity() instanceof ServerPlayer player)
                ResearchResultSlot.install(player, event.getContainer());
        });
        bus.addListener((PlayerEvent.PlayerLoggedInEvent e) -> joined(e.getEntity()));
        bus.addListener((PlayerEvent.PlayerRespawnEvent e) -> joined(e.getEntity()));
        MachineResearch.register();
    }

    private static void joined(Player entity) {
        if (entity instanceof ServerPlayer player) {
            ResearchResultSlot.install(player, player.inventoryMenu);
            syncRecipes(player);
            MachineResearch.refresh(player);
            TechTreePushes.send(player);
        }
    }

    private static void teach(PlayerInteractEvent.RightClickItem event) {
        var stack = event.getItemStack();
        var id = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getString("node");
        if (!matchesBlueprint(stack, id)) return;
        event.setCancellationResult(InteractionResult.sidedSuccess(event.getLevel().isClientSide));
        event.setCanceled(true);
        if (event.getEntity() instanceof ServerPlayer player
                && !(player instanceof net.neoforged.neoforge.common.util.FakePlayer)) {
            learn(player, id);
        }
    }

    static boolean learn(ServerPlayer player, String id) {
        if (!NODES.has(id)) return false;
        var node = TechTreeManager.get().getNode(NodeLocation.parseFull(id));
        if (node == null) return false;
        var state = PlayerProgress.of(player);
        if (!state.unlocked.add(node.location)) return false;
        state.visibleGroups.add(node.group.id);
        state.visibleNodes.add(node.location);
        node.next.forEach(next -> state.visibleNodes.add(next.location));
        node.nextGroups.forEach(group -> state.visibleGroups.add(group.id));
        Visibility.refresh(player, state);
        MachineResearch.refresh(player);
        TechTreePushes.send(player);
        return true;
    }

    public static Component nodeName(String id) {
        var view = ClientTreeState.nodes().get(NodeLocation.parseFull(id));
        return view == null ? Component.literal(id) : Component.translatable(view.nameKey());
    }

    static JsonObject machineOutputs(String machine) {
        return INDEX.getAsJsonObject("machines").getAsJsonObject(machine);
    }

    static void syncRecipes(ServerPlayer player) {
        var manager = player.serverLevel().getRecipeManager();
        var progress = PlayerProgress.of(player);
        RECIPES.entrySet().forEach(entry -> {
            if (entry.getValue().isJsonNull()) return;
            var node = entry.getValue().getAsString();
            var id = ResourceLocation.parse(entry.getKey());
            var holder = manager.byKey(id).orElse(null);
            if (holder == null || holder.value().isSpecial()) return;
            boolean unlocked = NODES.has(node) && progress.hasUnlocked(NodeLocation.parseFull(node));
            if (unlocked == player.getRecipeBook().contains(id)) return;
            if (unlocked) player.awardRecipes(java.util.List.of(holder));
            else player.resetRecipes(java.util.List.of(holder));
        });
    }

    static java.util.Set<String> nodes() {
        return NODES.keySet();
    }

    public static java.util.List<String> lockedNodes(ResourceLocation item) {
        return lockedNodes(item, id -> ClientTreeState.unlocked(NodeLocation.parseFull(id)));
    }

    static java.util.List<String> lockedNodes(ResourceLocation item, java.util.function.Predicate<String> known) {
        var value = INDEX.getAsJsonObject("results").get(item.toString());
        if (value == null) return java.util.List.of();
        var paths = value.getAsJsonArray().asList().stream().map(com.google.gson.JsonElement::getAsString).toList();
        return paths.stream().anyMatch(node -> node.isEmpty() || known.test(node))
                ? java.util.List.of() : paths;
    }

    public static String node(ResourceLocation id) {
        var value = RECIPES.get(id.toString());
        return value == null || value.isJsonNull() ? null : value.getAsString();
    }

    public static boolean allowed(Player player, ResourceLocation id) {
        String node = node(id);
        if (node == null) return true;
        if (!NODES.has(node)) return false;
        if (player instanceof ServerPlayer server)
            return server.isCreative() || PlayerProgress.of(server).hasUnlocked(NodeLocation.parseFull(node));
        return player.level().isClientSide && (player.isCreative() || ClientTreeState.unlocked(NodeLocation.parseFull(node)));
    }

    // Reserved for a future table reissue operation. Never grant a blueprint from this query.
    public static Optional<JsonObject> reissueCost(String node) {
        return Optional.ofNullable(NODES.getAsJsonObject(node)).map(n -> n.getAsJsonObject("item_consume").deepCopy());
    }

    public static boolean matchesBlueprint(ItemStack held, String node) {
        if (held.isEmpty() || node == null || !NODES.has(node)) return false;
        var item = BuiltInRegistries.ITEM.getKey(held.getItem()).toString();
        return NODES.getAsJsonObject(node).getAsJsonObject("blueprint").has(item)
                && node.equals(held.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getString("node"));
    }

}
