package cn.kycraft.kuayue.content.booking.client;

import cn.kycraft.kuayue.time.RailwayClock;

import java.time.DateTimeException;
import java.time.LocalTime;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Timetable, fare table and seat inventory behind the ticket office window.
 *
 * <p>The values follow the 2006 training recording the window is copied from: window 101 of Zhengzhou
 * station, train T58 leaving at 07:30 for Beijing West, hard seat at 108.0 yuan and children's tickets at
 * half price. The inventory is generated deterministically so the same query always offers the same coach
 * and seat numbers.</p>
 */
final class TicketOfficeModel {
    private TicketOfficeModel() {
    }

    record Station(String name, String pinyinCode, String telegraphCode, String pinyin, String initials) {}

    private static final List<Station> STATIONS = List.of(
            new Station("郑州", "ZZH", "ZZF", "ZHENGZHOU", "ZZ"),
            new Station("新乡", "XXI", "XXF", "XINXIANG", "XX"),
            new Station("安阳", "AYA", "AYF", "ANYANG", "AY"),
            new Station("邯郸", "HDA", "HDP", "HANDAN", "HD"),
            new Station("石家庄", "SJZ", "SJP", "SHIJIAZHUANG", "SJZ"),
            new Station("保定", "BDI", "BDP", "BAODING", "BD"),
            new Station("北京西", "BJX", "BXP", "BEIJINGXI", "BJX"),
            new Station("良乡", "LXI", "LAP", "LIANGXIANG", "LX"),
            new Station("天津", "TJI", "TJP", "TIANJIN", "TJ"),
            new Station("天津西", "TJX", "TXP", "TIANJINXI", "TJX"),
            new Station("开封", "KFE", "KFF", "KAIFENG", "KF"),
            new Station("洛阳", "LYA", "LYF", "LUOYANG", "LY"),
            new Station("商丘", "SQI", "SQF", "SHANGQIU", "SQ"),
            new Station("信阳", "XYA", "XUN", "XINYANG", "XY"),
            new Station("驻马店", "ZMD", "ZDN", "ZHUMADIAN", "ZMD"),
            new Station("武昌", "WCH", "WCN", "WUCHANG", "WC"),
            new Station("东方红", "DFH", "DFB", "DONGFANGHONG", "DFH"),
            new Station("卫星", "WXI", "WVB", "WEIXING", "WX"),
            new Station("太阳升", "TYS", "TQT", "TAIYANGSHENG", "TYS"));

    static List<Station> stationMatches(String input) {
        String code = input.strip().toUpperCase(Locale.ROOT);
        if (code.isEmpty() || code.equals("-")) return List.of();
        if (code.startsWith("-")) {
            return STATIONS.stream().filter(station -> station.telegraphCode().startsWith(code.substring(1)))
                    .toList();
        }
        return STATIONS.stream().filter(station -> station.name().startsWith(code)
                || station.pinyinCode().startsWith(code) || station.telegraphCode().startsWith(code)
                || station.pinyin().startsWith(code) || station.initials().startsWith(code)).toList();
    }

    static Station resolveStation(String input) {
        String code = input.strip().toUpperCase(Locale.ROOT);
        List<Station> matches = stationMatches(code);
        if (matches.size() == 1) return matches.getFirst();
        return matches.stream().filter(station -> station.name().equals(code) || station.pinyinCode().equals(code)
                || station.telegraphCode().equals(code) || ("-" + station.telegraphCode()).equals(code)
                || station.pinyin().equals(code) || station.initials().equals(code)).findFirst().orElse(null);
    }

    static Station stationByName(String name) {
        return STATIONS.stream().filter(station -> station.name().equals(name)).findFirst().orElseThrow();
    }

    /** Selling kinds offered by the 售票 menu; the title bar quotes the current one verbatim. */
    enum Mode {
        NORMAL("现在售“普通”客票", "全"),
        THROUGH("现在售“普客到底”通票", "通"),
        DIRECT("现在售“普快到底”通票", "通"),
        EXPRESS("现在售“特快到底”通票", "通"),
        THROUGH_VISA("普客到底签证", "签"),
        DIRECT_VISA("普快到底签证", "签"),
        EXPRESS_VISA("特快到底签证", "签"),
        STOPOVER_VISA("中途下车签证", "签"),
        ORIGIN_VISA("始发签证", "签"),
        CHILD("现在售“同席孩票”", "孩"),
        GROUP("现在售“团体票”", "团"),
        DISCOUNT("现在售“优惠票”", "惠"),
        VIA("现在售“联程”客票", "联");

        final String title;
        final String ticketKind;

        Mode(String title, String ticketKind) {
            this.title = title;
            this.ticketKind = ticketKind;
        }

        boolean isThroughSale() {
            return this == THROUGH || this == DIRECT || this == EXPRESS;
        }

        boolean isVisa() {
            return switch (this) {
                case THROUGH_VISA, DIRECT_VISA, EXPRESS_VISA, STOPOVER_VISA, ORIGIN_VISA -> true;
                default -> false;
            };
        }

        int throughTier() {
            return switch (this) {
                case THROUGH, THROUGH_VISA -> 0;
                case DIRECT, DIRECT_VISA -> 1;
                case EXPRESS, EXPRESS_VISA -> 2;
                default -> -1;
            };
        }
    }

    record Fare(String seatClass, double price, int remaining) {
    }

    record Train(String number, String from, String to, String depart, String arrive, String duration,
                 List<Fare> fares) {
        /**
         * The date is the passenger's boarding date at this segment's departure station,
         * not the origin date of a multi-day service. At the scheduled departure instant
         * sales close; malformed dates/times fail closed.
         */
        boolean canSell(String date, LocalDateTime now) {
            try {
                LocalDate day = LocalDate.parse(date, date.length() == 8
                        ? DateTimeFormatter.BASIC_ISO_DATE : DateTimeFormatter.ISO_LOCAL_DATE);
                return now.isBefore(day.atTime(LocalTime.parse(depart)));
            } catch (DateTimeException | NullPointerException invalidDate) {
                return false;
            }
        }

        String departureOn(String date) {
            return dated(date, depart, 0);
        }

        String arrivalOn(String date) {
            return dated(date, arrive, arrive.compareTo(depart) < 0 ? 1 : 0);
        }

        private static String dated(String date, String time, int days) {
            if (date == null || date.length() != 8) return "--/-- " + time;
            try {
                var day = WorkstationData.parseDate(date).plusDays(days);
                return day.atTime(LocalTime.parse(time)).format(RailwayClock.DISPLAY_MINUTE);
            } catch (DateTimeException invalidDate) {
                // The date field may still be under edit.
                return "--/-- " + time;
            }
        }
    }

    /** One sellable seat as listed by the grid after a query. */
    record Seat(String coach, String number, String seatClass, double price) {
    }

    /** A ticket already issued by this window. */
    record Issued(String number, String date, String train, String from, String to, String depart,
                  String coach, String seat, String seatClass, double price, String kind, String fareMark, String state,
                  String orderNumber, UUID passengerId, String passengerName) {
    }

    private static final List<Train> TIMETABLE = List.of(
            new Train("T58", "郑州", "北京西", "07:30", "13:12", "05:42", List.of(
                    new Fare("硬座", 108.0, 21), new Fare("软座", 171.0, 8),
                    new Fare("硬卧", 194.0, 12), new Fare("软卧", 303.0, 5), new Fare("无座", 108.0, 40))),
            new Train("T58", "郑州", "天津", "07:30", "14:03", "06:33", List.of(
                    new Fare("硬座", 119.0, 18), new Fare("硬卧", 214.0, 9), new Fare("无座", 119.0, 30))),
            new Train("T58", "郑州", "新乡", "07:30", "08:26", "00:56", List.of(
                    new Fare("硬座", 9.0, 60), new Fare("无座", 9.0, 80))),
            new Train("T58", "郑州", "安阳", "07:30", "09:44", "02:14", List.of(
                    new Fare("硬座", 19.0, 44), new Fare("无座", 19.0, 60))),
            new Train("T58", "郑州", "石家庄", "07:30", "11:02", "03:32", List.of(
                    new Fare("硬座", 43.0, 30), new Fare("硬卧", 96.0, 7), new Fare("无座", 43.0, 52))),
            new Train("K180", "郑州", "北京西", "21:47", "06:40", "08:53", List.of(
                    new Fare("硬座", 99.0, 36), new Fare("硬卧", 186.0, 22), new Fare("软卧", 291.0, 4))),
            // Training segment used in the reservation tutorial.
            new Train("K180", "新乡", "北京西", "23:14", "07:00", "07:46", List.of(
                    new Fare("硬座", 78.0, 36), new Fare("硬卧", 151.0, 65))),
            new Train("1487", "郑州", "北京西", "15:10", "23:38", "08:28", List.of(
                    new Fare("硬座", 87.0, 64), new Fare("硬卧", 171.0, 18), new Fare("无座", 87.0, 90))),
            new Train("T76", "郑州", "武昌", "17:45", "23:10", "05:25", List.of(
                    new Fare("硬座", 76.0, 40), new Fare("硬卧", 143.0, 16), new Fare("无座", 76.0, 50))),
            new Train("4715", "郑州", "安阳", "06:20", "09:05", "02:45", List.of(
                    new Fare("硬座", 17.0, 88), new Fare("无座", 17.0, 120))),
            new Train("2153", "郑州", "新乡", "09:05", "10:01", "00:56", List.of(
                    new Fare("硬座", 8.0, 72), new Fare("无座", 8.0, 96))),
            // Training routes for the three through-ticket tiers and the booked connection.
            new Train("4412", "石家庄", "北京西", "11:35", "15:11", "03:36", List.of(
                    new Fare("硬座", 22.0, 42), new Fare("无座", 22.0, 40))),
            new Train("K600", "石家庄", "北京西", "12:10", "15:04", "02:54", List.of(
                    new Fare("硬座", 40.0, 42), new Fare("硬卧", 86.0, 18), new Fare("无座", 40.0, 40))),
            new Train("T168", "石家庄", "北京西", "12:38", "15:01", "02:23", List.of(
                    new Fare("硬座", 44.0, 42), new Fare("硬卧", 91.0, 20), new Fare("无座", 44.0, 40))),
            new Train("T168", "保定", "北京西", "14:10", "15:01", "00:51", List.of(
                    new Fare("硬座", 20.0, 42), new Fare("硬卧", 48.0, 20), new Fare("无座", 20.0, 40))),
            // Recreated ticket faces. Arrivals, onward service and the fare split are training data.
            new Train("6224", "东方红", "卫星", "09:27", "11:35", "02:08",
                    List.of(new Fare("硬座", 34.0, 36))),
            new Train("K7078", "东方红", "卫星", "07:17", "09:20", "02:03",
                    List.of(new Fare("硬座", 46.0, 36))),
            new Train("6241", "卫星", "太阳升", "13:10", "06:00", "16:50",
                    List.of(new Fare("硬座", 23.0, 40))));

    private static final Map<List<String>, String> THROUGH_ROUTE_LABELS = Map.of(
            List.of("郑州", "石家庄", "北京西"), "石");

    record ThroughTicketExample(String routeLabel, String issuer, int validityDays, String coach,
                                int firstSeat, String seatFormat) { }

    private static final Map<String, ThroughTicketExample> THROUGH_TICKET_EXAMPLES = Map.of(
            "6224", new ThroughTicketExample("鸡哈让", "东方红", 3, "05", 11, "%02d"),
            "K7078", new ThroughTicketExample("林牡哈长大", "东方红", 3, "02", 19, "%03d"));

    static ThroughTicketExample throughTicketExample(String train, String from, String transfer, String to) {
        return from.equals("东方红") && transfer.equals("卫星") && to.equals("太阳升")
                ? THROUGH_TICKET_EXAMPLES.get(train) : null;
    }

    static String throughRouteLabel(Train first, Train onward) {
        ThroughTicketExample example = throughTicketExample(first.number(), first.from(), first.to(), onward.to());
        if (example != null) return example.routeLabel();
        return THROUGH_ROUTE_LABELS.getOrDefault(List.of(first.from(), first.to(), onward.to()), first.to());
    }

    static int trainTier(Train train) {
        String number = train.number();
        if (number.startsWith("T") || number.startsWith("Z")) return 2;
        if (number.startsWith("K") || number.matches("[12][0-9]{3}")) return 1;
        return 0;
    }

    static double seatFare(Train train, String seatClass) {
        return train.fares().stream().filter(fare -> fare.seatClass().equals(seatClass))
                .mapToDouble(Fare::price).findFirst().orElse(0);
    }

    static List<Train> timetable() {
        return TIMETABLE;
    }

    /** Trains that run from one station to another; the number filter is a prefix when given. */
    static List<Train> lookup(String number, String from, String to) {
        String wanted = number == null ? "" : number.strip().toUpperCase(Locale.ROOT);
        List<Train> hits = new ArrayList<>();
        for (Train train : TIMETABLE) {
            if (!wanted.isEmpty() && !train.number().toUpperCase(Locale.ROOT).startsWith(wanted)) {
                continue;
            }
            if (!from.isBlank() && !train.from().equals(from)) {
                continue;
            }
            if (!to.isBlank() && !train.to().equals(to)) {
                continue;
            }
            hits.add(train);
        }
        return hits;
    }

    /** Best match for the number typed into F2, ignoring the station filters. */
    static Train byNumber(String number) {
        String wanted = number == null ? "" : number.strip().toUpperCase(Locale.ROOT);
        for (Train train : TIMETABLE) {
            if (train.number().equalsIgnoreCase(wanted)) {
                return train;
            }
        }
        for (Train train : TIMETABLE) {
            if (!wanted.isEmpty() && train.number().toUpperCase(Locale.ROOT).startsWith(wanted)) {
                return train;
            }
        }
        return null;
    }

    /** Destination list of a train, used to fill F4 as soon as F2 is committed. */
    static List<String> destinations(String number) {
        String wanted = number == null ? "" : number.strip().toUpperCase(Locale.ROOT);
        List<String> hits = new ArrayList<>();
        for (Train train : TIMETABLE) {
            if (train.number().equalsIgnoreCase(wanted) && !hits.contains(train.to())) {
                hits.add(train.to());
            }
        }
        return hits;
    }

    /**
     * Seats offered for a fare class. Hard seat coaches are 04/05, sleepers 06/07, soft sleeper 08, and the
     * standing places are issued from coach 04 as well — the same numbering the video shows.
     */
    static List<Seat> seats(Train train, String seatClass, int limit) {
        List<Seat> seats = new ArrayList<>();
        Fare fare = null;
        for (Fare candidate : train.fares()) {
            if (candidate.seatClass().equals(seatClass)) {
                fare = candidate;
                break;
            }
        }
        if (fare == null) {
            return seats;
        }
        String coach = switch (seatClass) {
            case "硬卧", "软卧" -> "06";
            case "软座" -> "05";
            case "无座" -> "04";
            default -> "04";
        };
        int start = switch (seatClass) {
            case "硬卧" -> 1;
            case "软卧" -> 1;
            case "软座" -> 5;
            default -> 18;
        };
        ThroughTicketExample example = seatClass.equals("硬座")
                ? throughTicketExample(train.number(), train.from(), train.to(), "太阳升") : null;
        String seatFormat = "%03d";
        if (example != null) {
            coach = example.coach();
            start = example.firstSeat();
            seatFormat = example.seatFormat();
        }
        int count = Math.min(limit, fare.remaining());
        for (int i = 0; i < count; i++) {
            String number = String.format(Locale.ROOT, seatFormat, start + i);
            seats.add(new Seat(coach, number, seatClass, fare.price()));
        }
        return seats;
    }

    /** Prices of the whole train, cheapest first, for the seat-class chooser. */
    static List<Fare> faresFor(Train train) {
        List<Fare> fares = new ArrayList<>(train.fares());
        fares.sort((a, b) -> Double.compare(a.price(), b.price()));
        return fares;
    }

    static String formatMoney(double value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }

    /** 20060215 -> 02/15, the short form the grid uses. */
    static String shortDate(String basicDate) {
        if (basicDate != null && basicDate.length() == 8) {
            return basicDate.substring(4, 6) + "/" + basicDate.substring(6, 8);
        }
        return basicDate == null ? "" : basicDate;
    }

    static String today() {
        java.time.LocalDate now = RailwayClock.date();
        return String.format(Locale.ROOT, "%04d%02d%02d", now.getYear(), now.getMonthValue(), now.getDayOfMonth());
    }

    /** Today's date through the existing 15-day advance horizon (inclusive). */
    static List<String> sellingDays() {
        return sellingDays(RailwayClock.date());
    }

    static List<String> sellingDays(LocalDate now) {
        List<String> days = new ArrayList<>();
        for (int i = 0; i <= 15; i++) {
            java.time.LocalDate day = now.plusDays(i);
            days.add(String.format(Locale.ROOT, "%04d%02d%02d", day.getYear(), day.getMonthValue(),
                    day.getDayOfMonth()));
        }
        return days;
    }

    static String weekday(String basicDate) {
        try {
            java.time.LocalDate day = java.time.LocalDate.parse(basicDate.substring(0, 4) + "-"
                    + basicDate.substring(4, 6) + "-" + basicDate.substring(6, 8));
            return switch (day.getDayOfWeek()) {
                case MONDAY -> "星期一";
                case TUESDAY -> "星期二";
                case WEDNESDAY -> "星期三";
                case THURSDAY -> "星期四";
                case FRIDAY -> "星期五";
                case SATURDAY -> "星期六";
                case SUNDAY -> "星期日";
            };
        } catch (RuntimeException ignored) {
            return "";
        }
    }
}
