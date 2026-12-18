package cn.kycraft.kuayue.driving.data;

import static cn.kycraft.kuayue.driving.data.LkjData.Grade;
import java.util.*;

/** Sparse stored grades: uncovered positions inside a valid route are level track. */
final class LkjGrades {
    private LkjGrades() {}

    static List<Grade> normalize(List<Grade> values, double length) {
        var sorted = values.stream().sorted(Comparator.comparingDouble(Grade::from)).toList();
        double end = 0;
        for (var grade : sorted) {
            // Use the existing interval-validation tolerance, never for equality or merging.
            // Keep malformed draft records intact so validation can report them, including zero
            // records whose removal would otherwise conceal a bad range or overlap.
            if (!Double.isFinite(grade.from()) || !Double.isFinite(grade.to())
                    || !Double.isFinite(grade.perMille()) || grade.from() < 0 || grade.from() < end - 1e-6
                    || grade.from() >= grade.to() || grade.to() > length)
                return sorted;
            end = grade.to();
        }
        var result = new ArrayList<Grade>();
        for (var grade : sorted) {
            if (grade.perMille() == 0) continue;
            var previous = result.isEmpty() ? null : result.getLast();
            if (previous != null && previous.to() == grade.from()
                    && previous.perMille() == grade.perMille())
                result.set(result.size() - 1, new Grade(previous.from(), grade.to(), grade.perMille()));
            else result.add(grade);
        }
        return List.copyOf(result);
    }
}
