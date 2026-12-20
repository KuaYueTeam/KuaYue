package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.util.*;

class LogicExecutionTest {
    @Test
    void completeThreeInputTruthTablesAndEmptyInputs() {
        for (var a : Value.values())
            for (var b : Value.values())
                for (var c : Value.values()) {
                    var values = List.of(a, b, c);
                    var conjunction =
                            values.contains(Value.OFF)
                                    ? Value.OFF
                                    : values.contains(Value.UNKNOWN) ? Value.UNKNOWN : Value.ON;
                    var disjunction =
                            values.contains(Value.ON)
                                    ? Value.ON
                                    : values.contains(Value.UNKNOWN) ? Value.UNKNOWN : Value.OFF;
                    var xor =
                            values.contains(Value.UNKNOWN)
                                    ? Value.UNKNOWN
                                    : Value.of(
                                            values.stream().filter(v -> v == Value.ON).count() % 2
                                                    == 1);
                    assertEquals(conjunction, LogicExecution.evaluate(Op.AND, 3, values::get));
                    assertEquals(disjunction, LogicExecution.evaluate(Op.OR, 3, values::get));
                    assertEquals(xor, LogicExecution.evaluate(Op.XOR, 3, values::get));
                    assertEquals(conjunction, LogicGraph.and(values));
                    assertEquals(disjunction, LogicGraph.or(values));
                    assertEquals(a.inverse(), LogicExecution.evaluate(Op.NOT, 1, values::get));
                }
        for (var op : List.of(Op.AND, Op.OR, Op.XOR, Op.NOT))
            assertEquals(
                    Value.UNKNOWN,
                    LogicExecution.evaluate(
                            op,
                            0,
                            i -> {
                                throw new AssertionError();
                            }));
    }

    @Test
    void outputMaskUsesOnlyProvenRequests() {
        var values = List.of(Value.ON, Value.UNKNOWN, Value.OFF, Value.ON);
        assertEquals(9, LogicExecution.mask(values.size(), values::get));
    }
}
