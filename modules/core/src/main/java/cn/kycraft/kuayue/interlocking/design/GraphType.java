package cn.kycraft.kuayue.interlocking.design;

import java.util.*;

/** Value shapes are independent of storage (State) and of how a Circuit conducts. */
public sealed interface GraphType {
    enum Scalar implements GraphType {
        BOOL
    }

    record Enumeration(String id, List<String> choices) implements GraphType {
        public Enumeration {
            choices = List.copyOf(choices);
        }

        public boolean accepts(String value) {
            return choices.contains(value);
        }
    }

    Enumeration LAMP_MODE = new Enumeration("lamp", List.of("灭", "亮", "闪"));
    Enumeration CAB_CODE =
            new Enumeration(
                    "cab_code",
                    List.of(
                            "L", "LS", "LU", "U", "US", "U2", "U2S", "UU", "UUS", "HU", "H", "B",
                            "无码"));

    record Bundle(Map<String, GraphType> fields) implements GraphType {
        public Bundle {
            fields = Collections.unmodifiableMap(new LinkedHashMap<>(fields));
        }

        public static Bundle of(Collection<String> keys, GraphType type) {
            var fields = new LinkedHashMap<String, GraphType>();
            for (String key : keys) fields.put(key, type);
            return new Bundle(fields);
        }

        public static Bundle bits(Collection<String> keys) {
            return of(keys, Scalar.BOOL);
        }

        /** A read projects fields. A plug uses record equality instead. */
        public boolean provides(Bundle requested) {
            return fields.entrySet().containsAll(requested.fields.entrySet());
        }

        public boolean accepts(String key, String value) {
            return fields.get(key) instanceof Enumeration e && e.accepts(value);
        }
    }
}
