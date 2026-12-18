package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.GraphType.*;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;
import static cn.kycraft.kuayue.interlocking.design.ObjectSchema.*;

import java.util.*;

/** Adapts project objects and contributed outputs to the read-only port description. */
final class RailwayPorts {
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
            if (m.type() == Op.BIND) continue;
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
