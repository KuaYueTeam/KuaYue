package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.GraphType.*;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;
import static cn.kycraft.kuayue.interlocking.design.ObjectSchema.*;

import java.util.*;

/** Adapts project objects and contributed outputs to the read-only port description, and centralizes common port keys. */
final class RailwayPorts {
    static final String PRESS = "按下";
    static final String PRESS_KNOWN = "按下已知";
    static final String OCCUPIED = "占用";
    static final String VACANT = "空闲";
    static final String RX_VALID = "接收有效";
    static final String VALID = "有效";
    static final String NORMAL_PROOF = "定位表示";
    static final String REVERSE_PROOF = "反位表示";
    static final String LOST_PROOF = "失表示";
    static final String MOVING = "转换中";
    static final String STILL = "静止";
    static final String FEEDBACK_VALID = "反馈有效";
    static final String NORMAL_REQUEST = "定位请求";
    static final String REVERSE_REQUEST = "反位请求";
    static final String LOCKED_PROOF = "锁闭表示";
    static final String UNLOCKED_PROOF = "解锁表示";
    static final String LOCK_UNKNOWN = "锁闭未知";
    static final String SINGLE_LOCK = "单锁";
    static final String CLOSED = "关闭";
    static final String OPEN = "开放";
    static final String MAIN_FILAMENT_BROKEN = "主灯丝断丝";
    static final String RED_BAND = "红光";
    static final String WHITE_BAND = "白光";
    static final String LIT_LAMP = "点亮";
    static final String FLASH_LAMP = "闪光";
    static final String BELL = "鸣铃";
    static final String HELD = "持有";
    static final String UNLOCK = "解锁";

    static ObjectSchema describe(InterlockingProject p, String id) {
        var device = p.objects.get(id);
        var fields = new LinkedHashMap<String, ObjectSchema.Field>();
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
            // A wired input still has INPUT access, even though its condition is editable.
            if (m.type() == Op.BIND || m.key().startsWith("#")) continue;
            if (!m.device()) fields.put(m.key(), ObjectSchema.Field.of(m));
            else {
                var type =
                        switch (m.type()) {
                            case LAMP -> RailwayOutputs.LAMPS.ports().apply(null, lamps);
                            case POINTS -> RailwayOutputs.POINTS.ports().apply(null, lamps);
                            default -> {
                                var node =
                                        p.graph(new InterlockingProject.Page(id, m.key())).output();
                                yield OutputTypes.of(node).ports().apply(node, lamps);
                            }
                        };
                fields.put(m.key(), new Field(m.id(), type, Access.OUTPUT, false));
            }
        }
        return new ObjectSchema(
                device == null ? null : device.kind(), Collections.unmodifiableMap(fields), lamps);
    }
}
