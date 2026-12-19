package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.CombinationTemplate.*;
import static cn.kycraft.kuayue.interlocking.design.InterlockingProject.*;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;

import java.util.*;

/** A public signature deliberately has no template UUID, nested roles or graphs. */
public final class CombinationInterface {
    public String purpose = "";

    public enum Type {
        INPUT,
        ATTRIBUTE,
        STATE
    }

    public final Map<String, Type> required = new LinkedHashMap<>();

    // A sampled signature supplies choices. Authored requirements remain mandatory even unused.
    public final Set<String> sampled = new LinkedHashSet<>();

    /** Explicit temporal constraint. A plain Boolean read does not prescribe storage. */
    public final Set<String> memory = new LinkedHashSet<>();

    public static CombinationInterface sample(CombinationTemplate t) {
        var spec = new CombinationInterface();
        spec.purpose = t.id;
        for (var m : t.definitions.values())
            if (!m.hidden() && !m.device() && m.type() != Op.BIND)
                spec.required.put(m.id(), m.state() ? Type.STATE : Type.ATTRIBUTE);
        for (var in : t.inputs.values()) if (!in.hidden()) spec.required.put(in.id(), Type.INPUT);
        spec.sampled.addAll(spec.required.keySet());
        return spec;
    }

    public void require(String id, Type type) {
        if (id.isBlank()
                || id.contains("/")
                || id.equals("output")
                || required.putIfAbsent(id, type) != null)
            throw new IllegalArgumentException("接口 ID 无效或重复");
    }

    static String local(String id, Type type) {
        return (type == Type.INPUT ? "#" : "@") + id;
    }

    void bench(InterlockingProject p, String target) {
        required.forEach(
                (id, type) -> {
                    var k = new Page(target, local(id, type));
                    if (type == Type.INPUT)
                        p.combinations.inputs.put(k.id(), new Input(id, id, false, false, false));
                    else
                        p.install(
                                k,
                                new Member(
                                        k.member(),
                                        id,
                                        id,
                                        type == Type.STATE ? Op.STATE : Op.RESULT,
                                        false));
                });
    }

    /** Resolve against authored public declarations, before this tick's graphs are materialised. */
    Map<String, String> resolve(InterlockingProject p, String target) {
        var i = p.combinations.instances.get(target);
        var t = i == null ? null : p.combinations.template(i.template());
        if (!purpose.isBlank() && (t == null || !purpose.equals(t.id))) return Map.of();
        var result = new HashMap<String, String>();
        if (t != null) collect(t.definitions, t.inputs, SELF, result);
        collect(p.edits.definitions, p.edits.inputs, target, result);
        result.values().removeIf(k -> p.edits.removed.contains(new Page(target, k).id()));
        return result;
    }

    boolean matches(InterlockingProject p, String target, RoleUsage use) {
        var i = p.combinations.instances.get(target);
        if (!purpose.isBlank()
                && (i == null || !p.combinations.template(i.template()).id.equals(purpose)))
            return false;
        var found = resolve(p, target);
        for (var entry : required.entrySet()) {
            String key = local(entry.getKey(), entry.getValue());
            if (!found.containsKey(key)
                    && (!sampled.contains(entry.getKey()) || memory.contains(entry.getKey())))
                return false;
        }
        return use.reads.stream().allMatch(found::containsKey)
                && use.drives.stream().allMatch(found::containsKey);
    }

    private void collect(
            Map<String, Member> members,
            Map<String, Input> inputs,
            String owner,
            Map<String, String> result) {
        members.forEach(
                (path, m) -> {
                    if (path.startsWith(owner + "/")
                            && !m.hidden()
                            && !m.device()
                            && m.type() != Op.BIND) {
                        var request = required.get(m.id());
                        if (request == null
                                || request == Type.INPUT
                                || memory.contains(m.id()) && !m.state()) return;
                        var field = ObjectSchema.Field.of(m);
                        if (field.type() == GraphType.Scalar.BOOL && field.readable(false))
                            result.put(local(m.id(), request), m.key());
                    }
                });
        inputs.forEach(
                (path, input) -> {
                    if (path.startsWith(owner + "/")
                            && !input.hidden()
                            && required.get(input.id()) == Type.INPUT)
                        result.put(local(input.id(), Type.INPUT), Page.parse(path).member());
                });
    }

    public CombinationInterface copy() {
        var copy = new CombinationInterface();
        copy.purpose = purpose;
        copy.required.putAll(required);
        copy.sampled.addAll(sampled);
        copy.memory.addAll(memory);
        return copy;
    }
}
