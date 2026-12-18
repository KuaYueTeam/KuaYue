package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.survey.Td5Layout;

import java.util.*;

/**
 * An AJ selection can last less than one half-cycle. Start at the lit half without stretching the
 * request.
 */
final class ButtonFlash {
    private final Map<String, Long> starts = new HashMap<>();

    void update(Map<String, Td5Layout.Element> elements, Map<String, Integer> values, long now) {
        starts.keySet()
                .removeIf(id -> values.getOrDefault(id, 0) != 2 || !elements.containsKey(id));
        values.forEach(
                (id, v) -> {
                    var el = elements.get(id);
                    if (v == 2 && el != null && el.role() == Td5Layout.Role.BUTTON)
                        starts.putIfAbsent(id, now);
                });
    }

    long start(String id) {
        return starts.getOrDefault(id, 0L);
    }
}
