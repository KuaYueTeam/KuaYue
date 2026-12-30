package cn.kycraft.kuayue.content.scheduling.dmis;

import static cn.kycraft.kuayue.content.scheduling.dmis.DispatchCentre.JSON;
import static cn.kycraft.kuayue.content.scheduling.dmis.DispatchPlan.*;

import com.google.gson.JsonElement;
import java.util.*;

/** Server-created inverse of one accepted adjustment. Never store a replacement day. */
final class PlanUndo {
    private record Change(Train before, Train after) {}
    private final Map<String, Change> changes = new LinkedHashMap<>();
    private final String date;

    PlanUndo(DispatchPlan previous, DispatchPlan accepted) {
        date = accepted.date;
        var before = new LinkedHashMap<String, Train>();
        for (var train : previous.trains) before.put(train.runKey, train);
        for (var train : accepted.trains) {
            var old = before.remove(train.runKey);
            if (old == null || !PlanFile.same(old, train))
                changes.put(train.runKey, new Change(old == null ? null : PlanFile.copy(old), PlanFile.copy(train)));
        }
        before.forEach((key, t) -> changes.put(key, new Change(PlanFile.copy(t), null)));
    }

    boolean empty() { return changes.isEmpty(); }

    boolean singleDeletion() {
        return changes.size() == 1 && changes.values().iterator().next().after == null;
    }

    private static IllegalArgumentException stale() {
        return new IllegalArgumentException("该调整涉及的车次或经停已变化，请重新核对");
    }

    // Revert only edited fields. Calls are matched by identity, never by current row number.
    private static JsonElement revert(JsonElement before, JsonElement after, JsonElement now) {
        if (Objects.equals(before, after)) return now;
        if (Objects.equals(after, now)) return before;
        if (before != null && after != null && now != null
                && before.isJsonObject() && after.isJsonObject() && now.isJsonObject()) {
            var left = before.getAsJsonObject();
            var right = after.getAsJsonObject();
            var current = now.getAsJsonObject();
            var keys = new HashSet<>(left.keySet());
            keys.addAll(right.keySet());
            for (var k : keys) {
                var value = revert(left.get(k), right.get(k), current.get(k));
                if (value == null) current.remove(k);
                else current.add(k, value);
            }
            return current;
        }
        if (before != null && after != null && now != null
                && before.isJsonArray() && after.isJsonArray() && now.isJsonArray()) {
            var left = before.getAsJsonArray();
            var right = after.getAsJsonArray();
            var current = now.getAsJsonArray();
            if (left.size() != right.size() || right.size() != current.size()) throw stale();
            for (int i = 0; i < left.size(); i++) {
                var a = left.get(i);
                var b = right.get(i);
                var c = current.get(i);
                if (!b.isJsonObject() || !b.getAsJsonObject().has("key")
                        || !b.getAsJsonObject().get("key").equals(a.getAsJsonObject().get("key"))
                        || !b.getAsJsonObject().get("key").equals(c.getAsJsonObject().get("key"))) throw stale();
                current.set(i, revert(a, b, c));
            }
            return current;
        }
        throw stale();
    }

    DispatchPlan apply(DispatchPlan current) {
        if (!date.equals(current.date) || empty()) throw stale();
        var result = PlanFile.decode(PlanFile.encode(current));
        for (var entry : changes.entrySet()) {
            var now = result.trains.stream().filter(t -> t.runKey.equals(entry.getKey())).findFirst().orElse(null);
            var delta = entry.getValue();
            if ((now == null) != (delta.after == null)) throw stale();
            if (now == null) result.trains.add(PlanFile.copy(delta.before));
            else if (delta.before == null) {
                if (!PlanFile.same(delta.after, now)) throw stale();
                result.trains.remove(now);
            } else {
                var restored = revert(JSON.toJsonTree(delta.before), JSON.toJsonTree(delta.after), JSON.toJsonTree(now));
                result.trains.set(result.trains.indexOf(now), JSON.fromJson(restored, Train.class));
            }
        }
        return result;
    }
}
