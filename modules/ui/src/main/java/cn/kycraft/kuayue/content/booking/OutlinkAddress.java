package cn.kycraft.kuayue.content.booking;

import java.util.regex.Pattern;

final class OutlinkAddress {
    private static final String DOMAIN = "@outlink.ky";
    static final int MAX_LENGTH = 16 + DOMAIN.length();
    private static final Pattern ADDRESS = Pattern.compile("([A-Za-z0-9_]{1,16})" + Pattern.quote(DOMAIN),
            Pattern.CASE_INSENSITIVE);

    private OutlinkAddress() {}

    static String format(String playerName) {
        return playerName + DOMAIN;
    }

    static String playerName(String address) {
        var match = ADDRESS.matcher(address.strip());
        return match.matches() ? match.group(1) : null;
    }
}
