package cn.kycraft.kuayue.interlocking.survey;

import java.util.*;

/** Numbering belongs to the saved survey snapshot; UUID remains the signal identity. */
public final class SurveySignalNumbers {
    private SurveySignalNumbers() {}

    public static SurveyRails initialise(SurveyRails previous, SurveyRails captured) {
        var old = new HashMap<UUID, String>();
        if (previous != null)
            for (var gate : previous.gates)
                if (gate.id() != null && !gate.number().isBlank())
                    old.put(gate.id(), gate.number());
        var numbers = new HashMap<UUID, String>();
        var used = new HashSet<String>();
        for (var gate : captured.gates) {
            var number = old.getOrDefault(gate.id(), gate.number());
            if (!number.isBlank()) {
                numbers.put(gate.id(), number);
                used.add(number);
            }
        }
        int next = 1;
        var ordered =
                captured.gates.stream()
                        .sorted(
                                Comparator.comparing((SurveyRails.Gate g) -> g.point().key())
                                        .thenComparing(SurveyRails.Gate::kind)
                                        .thenComparing(SurveyRails.Gate::forward)
                                        .thenComparing(g -> String.valueOf(g.id())))
                        .toList();
        for (var gate : ordered) {
            if (numbers.containsKey(gate.id())) continue;
            while (used.contains(Integer.toString(next))) next++;
            String number = Integer.toString(next++);
            numbers.put(gate.id(), number);
            used.add(number);
        }
        return new SurveyRails(
                captured.rails,
                captured.gates.stream().map(g -> numbered(g, numbers.get(g.id()))).toList(),
                captured.insulators,
                captured.turns,
                captured.forks,
                captured.divisions,
                captured.axleCounters);
    }

    public static SurveyRails rename(SurveyRails snapshot, UUID signalId, String value) {
        String number = value.strip();
        if (number.isEmpty()
                || number.length() > 32
                || number.codePoints().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("信号机编号须为1—32个可显示字符");
        if (signalId == null
                || snapshot.gates.stream().filter(g -> signalId.equals(g.id())).count() != 1)
            throw new IllegalArgumentException("信号机对象不属于当前测绘资料或身份不唯一");
        return new SurveyRails(
                snapshot.rails,
                snapshot.gates.stream()
                        .map(g -> signalId.equals(g.id()) ? numbered(g, number) : g)
                        .toList(),
                snapshot.insulators,
                snapshot.turns,
                snapshot.forks,
                snapshot.divisions,
                snapshot.axleCounters);
    }

    public static String label(SurveyRails.Gate gate) {
        return gate.kind().label + "-" + gate.number();
    }

    private static SurveyRails.Gate numbered(SurveyRails.Gate gate, String number) {
        return new SurveyRails.Gate(
                gate.point(),
                gate.forward(),
                gate.kind(),
                gate.id(),
                number,
                gate.configuration(),
                gate.terminal());
    }
}
