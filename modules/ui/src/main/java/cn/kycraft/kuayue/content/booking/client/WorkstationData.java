package cn.kycraft.kuayue.content.booking.client;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Maintenance records for the current ticketing session. */
final class WorkstationData {
    enum Directory {
        PERIODS("预售期定义", "方式", "预售天数", "可预约天数"),
        CENTERS("统计点定义", "统计点", "名称"),
        PICKUP("取票点定义", "代码", "名称", "统计点"),
        CONTRACTS("合同客户", "合同号", "客户名称", "取票点", "电话"),
        STATIONS("站名字典", "站名", "拼音简码", "电报码", "拼音"),
        CODES("小字典", "类别", "代码", "名称");

        final String title;
        final List<String> columns;

        Directory(String title, String... columns) {
            this.title = title;
            this.columns = List.of(columns);
        }
    }

    private final Map<Directory, LinkedHashMap<String, List<String>>> directories = new java.util.EnumMap<>(Directory.class);

    WorkstationData() {
        for (var directory : Directory.values()) directories.put(directory, new LinkedHashMap<>());
        put(Directory.PERIODS, List.of("普通订票", "15", "179"));
        put(Directory.PERIODS, List.of("通票订票", "15", "179"));
        put(Directory.CENTERS, List.of("10", "社会订票"));
        put(Directory.PICKUP, List.of("AA", "社会取票", "10"));
        put(Directory.CONTRACTS, List.of("9000", "社会订户", "AA", ""));
        TicketOfficeModel.timetable().stream().flatMap(train -> java.util.stream.Stream.of(train.from(), train.to()))
                .distinct().map(TicketOfficeModel::stationByName).forEach(station -> put(Directory.STATIONS,
                        List.of(station.name(), station.pinyinCode(), station.telegraphCode(), station.pinyin())));
        for (var kind : TicketOfficeScreen.FareKind.values()) {
            put(Directory.CODES, List.of("票种", kind.caption, kind.name()));
        }
    }

    List<List<String>> rows(Directory directory) {
        return List.copyOf(directories.get(directory).values());
    }

    void put(Directory directory, List<String> values) {
        String key = key(directory, values);
        if (values.getFirst().isBlank() || values.get(1).isBlank()) {
            throw new IllegalArgumentException("请填写代码和名称。");
        }
        if (directory == Directory.PERIODS) {
            int selling = Integer.parseInt(values.get(1));
            int appointment = Integer.parseInt(values.get(2));
            if (selling < 0 || appointment < selling || appointment > 366) {
                throw new IllegalArgumentException("预约天数应大于等于预售天数，且不超过 366 天。");
            }
        }
        if (directory == Directory.PICKUP && !values.get(2).isBlank()
                && !directories.get(Directory.CENTERS).containsKey(values.get(2))) {
            throw new IllegalArgumentException("请填写已定义的统计点。");
        }
        if (directory == Directory.CONTRACTS && !values.get(2).isBlank()
                && !directories.get(Directory.PICKUP).containsKey(values.get(2).toUpperCase(java.util.Locale.ROOT))) {
            throw new IllegalArgumentException("请填写已定义的取票点。");
        }
        directories.get(directory).put(key, List.copyOf(values));
    }

    void remove(Directory directory, List<String> values) {
        if (directory == Directory.CENTERS && rows(Directory.PICKUP).stream().anyMatch(row -> row.get(2).equals(values.getFirst()))
                || directory == Directory.PICKUP && rows(Directory.CONTRACTS).stream().anyMatch(row -> row.get(2).equalsIgnoreCase(values.getFirst()))) {
            throw new IllegalArgumentException("该记录仍被其他定义引用。");
        }
        directories.get(directory).remove(key(directory, values));
    }

    private String key(Directory directory, List<String> values) {
        String code = values.getFirst().toUpperCase(java.util.Locale.ROOT);
        return directory == Directory.CODES ? code + ":" + values.get(1) : code;
    }

    int horizon(boolean through, boolean appointment) {
        var row = directories.get(Directory.PERIODS).get(through ? "通票订票" : "普通订票");
        return row == null ? (appointment ? 179 : 15) : Integer.parseInt(row.get(appointment ? 2 : 1));
    }

    String defaultPickup(String contract) {
        var row = directories.get(Directory.CONTRACTS).get(contract.toUpperCase(java.util.Locale.ROOT));
        return row == null ? "" : row.get(2);
    }

    String defaultCustomer(String contract, String fallback) {
        var row = directories.get(Directory.CONTRACTS).get(contract.toUpperCase(java.util.Locale.ROOT));
        return row == null ? fallback : row.get(1);
    }

    TicketOfficeModel.Station station(String input) {
        if (input.isBlank()) return null;
        var matches = rows(Directory.STATIONS).stream().filter(row -> row.stream()
                .anyMatch(value -> value.equalsIgnoreCase(input) || ("-" + value).equalsIgnoreCase(input))).toList();
        if (matches.size() != 1) return TicketOfficeModel.resolveStation(input);
        var row = matches.getFirst();
        return new TicketOfficeModel.Station(row.get(0), row.get(1), row.get(2), row.get(3), row.get(1));
    }

    static LocalDate parseDate(String date) {
        return LocalDate.parse(date, DateTimeFormatter.BASIC_ISO_DATE);
    }
}
