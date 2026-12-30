package cn.kycraft.kuayue.train;

import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/** Shared textual identity for diagram paths, station reports and radio lookups. */
public final class TrainNumber {
    private static final Pattern STATION = Pattern.compile("[A-Z0-9一-龥/]{1,10}");

    private TrainNumber() {}

    /** Keeps leading zeros and composite names. Does not imply GSM-R encodability. */
    public static String normalize(String value) {
        return Objects.requireNonNull(value).strip().toUpperCase(Locale.ROOT);
    }

    /** The station window accepts the same characters that can be published to a station. */
    public static boolean accepts(int codePoint) {
        return Character.isBmpCodePoint(codePoint)
                && STATION.matcher(String.valueOf((char) Character.toUpperCase(codePoint))).matches();
    }

    /** Actual station numbers use the DMIS alphabet. An unfinished diagram may have other labels. */
    public static String station(String value) {
        String number = normalize(value);
        if (!STATION.matcher(number).matches())
            throw new IllegalArgumentException("车次限 1 至 10 位字母、数字、汉字或斜杠");
        return number;
    }
}
