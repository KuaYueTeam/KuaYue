package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.GraphType.*;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;

import java.util.*;

/** Railway vocabulary and adapters for the original device outputs. */
public final class RailwayOutputs {
    private RailwayOutputs() {}

    public static final GraphType.Enumeration LAMP_MODE =
            new GraphType.Enumeration("lamp", List.of("灭", "亮", "闪"));
    public static final GraphType.Enumeration CAB_CODE =
            new GraphType.Enumeration(
                    "cab_code",
                    List.of(
                            "L", "LS", "LU", "U", "US", "U2", "U2S", "UU", "UUS", "HB", "HU", "H", "B",
                            "无码"));

    static final OutputTypes.Type LAMPS =
            new OutputTypes.Type(
                    "kuayue:lamps",
                    (node, lamps) -> Bundle.of(lamps, LAMP_MODE),
                    "灭",
                    (schema, selected) -> schema.resolveLamps(selected.get("")).orElse(Map.of()));
    static final OutputTypes.Type CODES =
            new OutputTypes.Type(
                    "kuayue:codes",
                    (node, lamps) -> Bundle.of(node.ruleGroups().keySet(), CAB_CODE),
                    "无码",
                    (schema, selected) -> selected);
    static final OutputTypes.Type POINTS =
            new OutputTypes.Type(
                    "kuayue:points",
                    (node, lamps) -> Bundle.bits(POINT_COMMANDS),
                    "",
                    (schema, selected) -> selected);
}
