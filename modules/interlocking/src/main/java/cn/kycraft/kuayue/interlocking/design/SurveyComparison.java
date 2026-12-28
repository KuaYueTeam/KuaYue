package cn.kycraft.kuayue.interlocking.design;

import java.util.Arrays;

/** Skip equal tokens at the edges of a survey change. Keep context for a pure insertion. */
final class SurveyComparison {
    record Compared(String before, String after) {}

    static Compared compareFields(String oldValue, String newValue) {
        if (oldValue.equals(newValue)) return new Compared(oldValue, newValue);
        return compare(oldValue, newValue, " ");
    }

    private static Compared compare(String oldValue, String newValue, String separator) {
        var a = oldValue.split(separator, -1);
        var b = newValue.split(separator, -1);
        int common = Math.min(a.length, b.length), start = 0, tail = 0;
        while (start < common && a[start].equals(b[start])) start++;
        while (tail + start < common && a[a.length - tail - 1].equals(b[b.length - tail - 1])) tail++;
        if (start + tail == common) {
            if (start > 0) start--;
            else if (tail > 0) tail--;
        }
        var left = String.join(separator, Arrays.copyOfRange(a, start, a.length - tail));
        var right = String.join(separator, Arrays.copyOfRange(b, start, b.length - tail));
        if (separator.equals(" ") && (left.contains("、") || right.contains("、")))
            return compare(left, right, "、");
        return new Compared(left, right);
    }
}
