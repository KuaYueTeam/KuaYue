package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;

import java.util.*;
import java.util.function.*;

/** Output contributions describe ports, the safe default and decoding of priority rules. */
public final class OutputTypes {
    private OutputTypes() {}

    static String message(String key, Object... arguments) {
        return net.minecraft.network.chat.Component.translatable(
                        "gui.kuayue.design.output.error." + key, arguments)
                .getString();
    }

    public record Command(String type, Map<String, String> fields) {
        public Command {
            fields = Collections.unmodifiableMap(new LinkedHashMap<>(fields));
        }
    }

    public record Type(
            String id,
            BiFunction<Node, List<String>, GraphType.Bundle> ports,
            String fallback,
            BiFunction<ObjectSchema, Map<String, String>, Map<String, String>> decode) {
        public Type {
            if (id == null || id.isBlank()) throw new IllegalArgumentException(message("identity"));
            Objects.requireNonNull(ports);
            Objects.requireNonNull(fallback);
            Objects.requireNonNull(decode);
        }

        public Command command(ObjectSchema schema, Map<String, String> selected) {
            return new Command(id, decode.apply(schema, selected));
        }
    }

    private static final Map<String, Type> TYPES = new LinkedHashMap<>();

    public static synchronized void register(Type type) {
        if (TYPES.putIfAbsent(type.id(), type) != null)
            throw new IllegalArgumentException(message("duplicate", type.id()));
    }

    public static synchronized Type require(String id) {
        var type = TYPES.get(id);
        if (type == null) throw new IllegalArgumentException(message("unknown", id));
        return type;
    }

    public static Type of(Node node) {
        return switch (node.op) {
            case LAMP -> RailwayOutputs.LAMPS;
            case CODE -> RailwayOutputs.CODES;
            case POINTS -> RailwayOutputs.POINTS;
            case OUTPUT -> require(node.outputType);
            default -> throw new IllegalArgumentException(message("node"));
        };
    }

    public static Map<String, String> select(Node node, IntFunction<Value> input) {
        var type = of(node);
        var result = new LinkedHashMap<String, String>();
        if (node.op == Op.OUTPUT) {
            var fields = type.ports().apply(node, List.of()).fields();
            fields.forEach(
                    (key, shape) -> {
                        if (!(shape instanceof GraphType.Enumeration choices)
                                || !choices.accepts(type.fallback()))
                            throw new IllegalArgumentException(message("default", type.id(), key));
                        result.put(key, type.fallback());
                    });
            for (var rule : node.rows)
                if (!new GraphType.Bundle(fields).accepts(rule.band(), rule.code()))
                    throw new IllegalArgumentException(message("choice", rule.band(), rule.code()));
        }
        result.putAll(LogicExecution.select(node.rows, input, type.fallback()));
        return Collections.unmodifiableMap(result);
    }
}
