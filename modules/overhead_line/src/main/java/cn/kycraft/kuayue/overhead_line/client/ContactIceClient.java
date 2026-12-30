package cn.kycraft.kuayue.overhead_line.client;

import cn.kycraft.kuayue.overhead_line.wire.IceUpdate;
import net.minecraft.client.Minecraft;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Client game-thread cache of watched words and the broken roots for this frame. */
final class ContactIceClient {
    private static final Map<UUID, Map<Long, Integer>> WORDS = new HashMap<>();
    private static final Map<UUID, Map<Long, Integer>> HITS = new HashMap<>();

    static void receive(IceUpdate update) {
        var level = Minecraft.getInstance().level;
        if (level == null || !level.dimension().location().equals(update.dimension())) return;
        for (var entry : update.entries()) {
            var chunks = WORDS.computeIfAbsent(entry.span(), id -> new HashMap<>());
            if (entry.word() != 0) chunks.put(update.chunk(), entry.word());
            else {
                chunks.remove(update.chunk());
                if (chunks.isEmpty()) WORDS.remove(entry.span());
            }
            if (entry.broken() != 0)
                HITS.computeIfAbsent(entry.span(), id -> new HashMap<>())
                        .merge(update.chunk(), entry.broken(), (a, b) -> a | b);
        }
    }

    static Map<Long, Integer> words(UUID span) {
        return WORDS.getOrDefault(span, Map.of());
    }

    static Map<Long, Integer> broken(UUID span) {
        return HITS.getOrDefault(span, Map.of());
    }

    static void endTick() {
        HITS.clear();
    }

    static void unload(long chunk) {
        WORDS.values().removeIf(chunks -> chunks.remove(chunk) != null && chunks.isEmpty());
        HITS.values().removeIf(chunks -> chunks.remove(chunk) != null && chunks.isEmpty());
    }

    static void clear() {
        WORDS.clear();
        HITS.clear();
    }
}
