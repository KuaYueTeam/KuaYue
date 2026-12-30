package cn.kycraft.kuayue.radio;

import java.util.regex.Pattern;

/** Driver functional addressing per TB/T 3361-2016 §5.2.3.2. Empty means not encodable. */
public final class FunctionalNumbers {
    private static final Pattern TRAIN = Pattern.compile("(00|0[A-Z]|[A-Z]{0,2})([0-9]{1,5})");
    private static final Pattern ENGINE = Pattern.compile("[0-9]{8}");

    private FunctionalNumbers() {}

    /** CT 2, four ASCII decimal digits, one to five train digits and FC 01 through 05. */
    public static String train(String train, int role) {
        if (role < 1 || role > 5 || train == null) return "";
        var matcher = TRAIN.matcher(train);
        if (!matcher.matches()) return "";
        String prefix = matcher.group(1);
        String letters =
                switch (prefix.length()) {
                    case 0 -> "0000";
                    case 1 -> "00" + (int) prefix.charAt(0);
                    default -> "" + (int) prefix.charAt(0) + (int) prefix.charAt(1);
                };
        return "2" + letters + matcher.group(2) + "0" + role;
    }

    /** Normalize a three-digit type code and a one-to-five digit fleet number. */
    public static String engineId(String type, String serial) {
        if (type == null
                || serial == null
                || !type.matches("[0-9]{3}")
                || !serial.matches("[0-9]{1,5}")) return "";
        return type + "0".repeat(5 - serial.length()) + serial;
    }

    /** CT 3 followed by the eight digit engine identity and the locomotive driver's FC. */
    public static String engine(String locomotive) {
        if (locomotive == null || !ENGINE.matcher(locomotive).matches()) return "";
        return "3" + locomotive + "01";
    }
}
