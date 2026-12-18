package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.GraphType.*;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;

import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration;
import cn.kycraft.kuayue.interlocking.survey.InterlockingPlan.Kind;

import java.util.*;

/**
 * A snapshot of the available fields. Keys are local wiring identities, ids are published names.
 */
public record ObjectSchema(Kind kind, Map<String, Field> members, List<String> lamps) {
    public enum Access {
        FEEDBACK,
        INPUT,
        ATTRIBUTE,
        STATE,
        OUTPUT
    }

    public record Field(String id, GraphType type, Access access, boolean hidden) {
        public boolean readable(boolean local) {
            return access != Access.OUTPUT && (!hidden || local);
        }

        static Field of(InterlockingProject.Member m) {
            return new Field(
                    m.id(), Scalar.BOOL, m.state() ? Access.STATE : Access.ATTRIBUTE, m.hidden());
        }
    }

    // Aspect feedback is optional on the merged reader. Its labels never identify a physical lens.
    static final List<String> ASPECTS = List.of("显示 L", "显示 LU", "显示 U", "显示 H");

    static List<String> lamps(SignalConfiguration layout) {
        if (layout == null) return List.of();
        return layout.columns().stream()
                .flatMap(c -> c.lamps().stream())
                .filter(l -> l.color() != SignalConfiguration.Color.K)
                .map(SignalConfiguration.Lamp::id)
                .toList();
    }

    static ObjectSchema of(InterlockingProject p, String id) {
        var device = p.objects.get(id);
        var fields = new LinkedHashMap<String, Field>();
        var lamps = p.lamps(id);
        for (String port : p.inputs(id))
            fields.put(port, new Field(port, Scalar.BOOL, Access.FEEDBACK, false));
        for (String port : p.bus.taps(id).keySet())
            fields.put(port, new Field(port, Scalar.BOOL, Access.FEEDBACK, true));
        p.combinations
                .pins(id)
                .forEach(
                        (key, in) ->
                                fields.put(
                                        key,
                                        new Field(
                                                in.id(), Scalar.BOOL, Access.INPUT, in.hidden())));
        for (var m : p.fields(id)) {
            if (m.type() == Op.BIND) continue;
            if (!m.device()) fields.put(m.key(), Field.of(m));
            else {
                var type =
                        switch (m.type()) {
                            case POINTS -> Bundle.bits(POINT_COMMANDS);
                            case LAMP -> Bundle.of(lamps, LAMP_MODE);
                            case CODE ->
                                    Bundle.of(
                                            p.graph(new InterlockingProject.Page(id, m.key()))
                                                    .output()
                                                    .ruleGroups()
                                                    .keySet(),
                                            CAB_CODE);
                            default -> throw new IllegalArgumentException("设备输出无效");
                        };
                fields.put(m.key(), new Field(m.id(), type, Access.OUTPUT, false));
            }
        }
        return new ObjectSchema(
                device == null ? null : device.kind(), Collections.unmodifiableMap(fields), lamps);
    }

    List<String> keys(Access access, boolean local) {
        return members.entrySet().stream()
                .filter(e -> e.getValue().access() == access && e.getValue().readable(local))
                .map(Map.Entry::getKey)
                .toList();
    }

    String matching(String key, Field previous) {
        if (previous == null
                || previous.access() == Access.FEEDBACK
                || previous.access() == Access.OUTPUT) return key;
        for (var entry : members.entrySet()) {
            var candidate = entry.getValue();
            if (candidate.id().equals(previous.id())
                    && candidate.type().equals(previous.type())
                    && candidate.access() != Access.FEEDBACK
                    && candidate.access() != Access.OUTPUT
                    && (candidate.access() == Access.INPUT) == (previous.access() == Access.INPUT))
                return entry.getKey();
        }
        return key;
    }

    public Bundle readable(boolean local) {
        var ports = new LinkedHashMap<String, GraphType>();
        members.forEach(
                (key, member) -> {
                    if (member.readable(local)) ports.put(key, member.type());
                });
        return new Bundle(ports);
    }

    /** Offline trial only. Never infer an installed lamp or proof from the commanded output. */
    public Map<String, Boolean> initialFeedback() {
        Map<String, Boolean> values = new LinkedHashMap<>();
        switch (kind) {
            case TRACK -> {
                values.put("接收有效", true);
                values.put("有效", true);
                values.put("空闲", true);
                values.put("占用", false);
                values.put("解锁", true);
                values.put("锁闭", false);
                values.put("保护", false);
            }
            case POINTS -> {
                for (String pin : List.of("定位表示", "静止", "解锁表示", "反馈有效", "未指定"))
                    values.put(pin, true);
                for (String pin :
                        List.of(
                                "定位请求", "反位请求", "锁闭请求", "反位表示", "失表示", "转换中", "单锁", "锁闭表示", "锁闭未知",
                                "操纵受限")) values.put(pin, false);
            }
            case SIGNAL -> {
                values.putAll(signalFeedback(stopLamp().stream().toList()));
                values.put("主灯丝断丝", false);
            }
            default -> {}
        }
        return values;
    }

    public Optional<String> stopLamp() {
        for (String color : List.of("H", "A"))
            for (String id : lamps) if (id.startsWith(color)) return Optional.of(id);
        return Optional.empty();
    }

    /** One physical lens per key, including repeated colors with different numbers. */
    public Map<String, Boolean> signalFeedback(Collection<String> lit) {
        if (kind != Kind.SIGNAL || !lamps.containsAll(lit))
            throw new IllegalArgumentException("请选用已安装的灯位");
        var result = new LinkedHashMap<String, Boolean>();
        for (String id : lamps) result.put(id, lit.contains(id));
        var colors = new HashSet<String>();
        for (String id : lit) colors.add(id.substring(0, 1));
        boolean closed = colors.contains("H") || colors.contains("A");
        result.put("关闭", closed);
        result.put("开放", !lit.isEmpty() && !closed);
        result.put("有效", !lit.isEmpty());
        result.put("显示 H", colors.contains("H"));
        result.put("显示 LU", colors.equals(Set.of("L", "U")));
        result.put("显示 L", colors.equals(Set.of("L")));
        result.put("显示 U", colors.equals(Set.of("U")));
        return result;
    }

    public Bundle commands() {
        var out = members.get("output");
        return out != null && out.access() == Access.OUTPUT
                ? (Bundle) out.type()
                : Bundle.bits(List.of());
    }

    /** Commands replace the whole lamp display. A missing lens never becomes a different yellow. */
    public Optional<Map<String, String>> resolveLamps(String code) {
        if (kind != Kind.SIGNAL || !members.containsKey("output") || code == null)
            return Optional.empty();
        var result = new LinkedHashMap<String, String>();
        var type = commands();
        for (String lamp : lamps) result.put(lamp, "灭");
        if (!code.equals("灭"))
            for (String token : code.split("[+]", -1)) {
                String key = lens(token);
                String mode = token.endsWith("S") ? "闪" : "亮";
                if (!type.accepts(key, mode) || !"灭".equals(result.put(key, mode)))
                    return Optional.empty();
            }
        return Optional.of(Collections.unmodifiableMap(result));
    }

    static boolean isLens(String id) {
        if (id.isEmpty() || id.length() > 3) return false;
        try {
            var lamp = new SignalConfiguration.Lamp(id);
            return lamp.color() != SignalConfiguration.Color.K && lamp.id().equals(id);
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }

    static String lens(String token) {
        return token.endsWith("S") ? token.substring(0, token.length() - 1) : token;
    }
}
