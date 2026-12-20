package cn.kycraft.kuayue.driving.editor;

import cn.kycraft.kuayue.driving.data.*;
import cn.kycraft.kuayue.driving.data.LkjProjectEdits.Kind;

import java.util.*;
import java.util.function.Supplier;

/** Local unsaved form state. A snapshot crosses the application boundary as named fields. */
final class CompilerFormBinding {
    private final Kind kind;
    private final Map<String, Supplier<String>> inputs = new LinkedHashMap<>();

    CompilerFormBinding(Kind kind, Map<String, String> values) {
        this.kind = kind;
        values.forEach((id, value) -> inputs.put(id, () -> value));
    }

    void bind(String id, Supplier<String> input) {
        LkjRecordSchema.field(kind, id);
        inputs.put(id, input);
    }

    String value(String id) {
        return inputs.get(id).get();
    }

    Map<String, String> snapshot() {
        var result = new LinkedHashMap<String, String>();
        inputs.forEach((id, input) -> result.put(id, input.get()));
        return result;
    }

    List<String> displayValues() {
        var values = snapshot();
        return LkjRecordSchema.fields(kind).stream().map(f -> values.get(f.id())).toList();
    }
}
