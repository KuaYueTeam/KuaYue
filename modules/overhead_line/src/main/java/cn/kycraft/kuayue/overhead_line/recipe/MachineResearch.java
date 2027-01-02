package cn.kycraft.kuayue.overhead_line.recipe;

import cn.kycraft.kuayue.content.tech_tree.NodeLocation;
import cn.kycraft.kuayue.content.tech_tree.PlayerProgress;
import com.simibubi.create.AllBlockEntityTypes;
import com.simibubi.create.api.event.BlockEntityBehaviourEvent;
import com.simibubi.create.content.kinetics.saw.SawBlockEntity;
import com.simibubi.create.content.processing.basin.BasinBlockEntity;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.filtering.FilteringBehaviour;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/** Server-wide last known research for offline machine owners. Online decisions always use live progress. */
final class MachineResearch extends SavedData {
    private static final String OWNER = "kuayue:overhead_owner";
    private final CompoundTag snapshots;

    private MachineResearch(CompoundTag snapshots) {
        this.snapshots = snapshots;
    }

    private static MachineResearch data(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(
                new Factory<>(() -> new MachineResearch(new CompoundTag()), (tag, provider) -> new MachineResearch(tag)),
                "kuayue_overhead_research");
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider provider) {
        return tag.merge(snapshots);
    }

    static void register() {
        var bus = NeoForge.EVENT_BUS;
        bus.addListener(MachineResearch::filters);
        bus.addListener((BlockEvent.EntityPlaceEvent event) -> {
            if (!(event.getEntity() instanceof ServerPlayer player) || player instanceof FakePlayer) return;
            var be = event.getLevel().getBlockEntity(event.getPos());
            if (be instanceof BasinBlockEntity || be instanceof SawBlockEntity)
                assign((SmartBlockEntity) be, player);
        });
        bus.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer player) refresh(player);
        });
        bus.addListener((PlayerTickEvent.Post e) -> {
            if (e.getEntity() instanceof ServerPlayer player && !(player instanceof FakePlayer)
                    && player.tickCount % 20 == 0) refresh(player);
        });
    }

    static void assign(SmartBlockEntity machine, ServerPlayer player) {
        machine.getPersistentData().putUUID(OWNER, player.getUUID());
        machine.setChanged();
        refresh(player);
    }

    static void refresh(ServerPlayer player) {
        var cache = data(player.serverLevel());
        var state = PlayerProgress.of(player);
        var snapshot = new CompoundTag();
        for (String id : OverheadResearch.nodes())
            if (state.hasUnlocked(NodeLocation.parseFull(id))) snapshot.putBoolean(id, true);
        String key = player.getUUID().toString();
        if (!snapshot.equals(cache.snapshots.getCompound(key))) {
            cache.snapshots.put(key, snapshot);
            cache.setDirty();
            if (!(player instanceof FakePlayer)) OverheadResearch.syncRecipes(player);
        }
    }

    static boolean allowed(SmartBlockEntity machine, String node) {
        if (!(machine.getLevel() instanceof ServerLevel level)) return false;
        var tag = machine.getPersistentData();
        if (!tag.hasUUID(OWNER)) return false;
        var owner = tag.getUUID(OWNER);
        var player = level.getServer().getPlayerList().getPlayer(owner);
        if (player != null) return PlayerProgress.of(player).hasUnlocked(NodeLocation.parseFull(node));
        return data(level).snapshots.getCompound(owner.toString()).getBoolean(node);
    }

    private static void filters(BlockEntityBehaviourEvent event) {
        event.forType(AllBlockEntityTypes.BASIN.get(), basin -> install(event, basin, BasinBlockEntity.class, "basin"));
        event.forType(AllBlockEntityTypes.SAW.get(), saw -> install(event, saw, SawBlockEntity.class, "saw"));
    }

    private static void install(BlockEntityBehaviourEvent event, SmartBlockEntity machine, Class<?> type, String kind) {
        var outputs = OverheadResearch.machineOutputs(kind);
        if (outputs == null) return;
        var filter = machine.getBehaviour(FilteringBehaviour.TYPE);
        if (filter == null || filter.getClass() != FilteringBehaviour.class) return;
        var guarded = new FilteringBehaviour(machine, filter.getSlotPositioning()) {
            @Override public boolean test(ItemStack stack) {
                if (!super.test(stack)) return false;
                if (!(machine.getLevel() instanceof ServerLevel)) return true;
                var node = outputs.get(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
                return node == null || allowed(machine, node.getAsString());
            }
        }.forRecipes();
        if (machine instanceof BasinBlockEntity basin)
            guarded.withCallback(stack -> basin.notifyChangeOfContents());
        // Create 6.0.10 caches the behaviour in a field as well as in the event registry.
        try {
            var field = type.getDeclaredField("filtering");
            field.setAccessible(true);
            field.set(machine, guarded);
            event.attach(guarded);
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException("Incompatible Create filter on " + kind, ex);
        }
    }
}
