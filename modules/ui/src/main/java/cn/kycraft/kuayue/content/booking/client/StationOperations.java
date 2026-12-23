package cn.kycraft.kuayue.content.booking.client;

import cn.kycraft.kuayue.time.RailwayClock;

import cn.kycraft.kuayue.content.booking.client.BookingLedger.Event;
import cn.kycraft.kuayue.content.booking.client.BookingLedger.EventKind;
import cn.kycraft.kuayue.content.booking.client.TicketOfficeModel.Train;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;

/** Route definitions, station messages and reports for one local ticketing session. */
final class StationOperations {
    record Route(String from, String via, String to, String train, String label) { }
    private record RouteKey(String from, String via, String to, String train) { }
    record Journey(List<Train> legs, long minutes) {
        Journey { legs = List.copyOf(legs); }
        String via() { return String.join("、", legs.subList(0, legs.size() - 1).stream().map(Train::to).toList()); }
        String numbers() { return String.join("+", legs.stream().map(Train::number).toList()); }
    }
    record Message(LocalDateTime time, String sender, String window, String text) { }
    record RouteDifference(Route route, String status) { }
    record Export(LocalDateTime time, String title, String station, LocalDate date, Path directory) { }
    enum Report {
        FLASH("客票速报", "flash-18"), SALES("售票日报", "sales"), REFUNDS("退票日报", "refunds");
        final String title;
        final String fileKey;
        Report(String title, String fileKey) { this.title = title; this.fileKey = fileKey; }
    }
    record Total(int count, long amount, long fee) {
        Total minus(Total other) { return new Total(count - other.count, amount - other.amount, fee - other.fee); }
    }
    record Totals(Total sales, Total refunds, Total voids) {
        Total net() {
            return new Total(sales.count - refunds.count - voids.count,
                    sales.amount - refunds.amount - voids.amount + refunds.fee, refunds.fee);
        }
    }

    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();
    private final BookingLedger ledger;
    private final Map<RouteKey, Route> routes = new LinkedHashMap<>();
    private final List<Message> messages = new ArrayList<>();
    private final List<Export> exports = new ArrayList<>();

    StationOperations(BookingLedger ledger) {
        this.ledger = ledger;
        var timetable = TicketOfficeModel.timetable();
        for (var first : timetable) {
            for (var next : timetable) {
                if (first.to().equals(next.from()) && !first.from().equals(next.to())) {
                    var route = new Route(first.from(), first.to(), next.to(), first.number(),
                            TicketOfficeModel.throughRouteLabel(first, next));
                    routes.putIfAbsent(key(route), route);
                }
            }
        }
    }

    List<Route> routes() { return List.copyOf(routes.values()); }
    List<Message> messages() { return List.copyOf(messages); }
    List<Export> exports() { return List.copyOf(exports); }

    void send(String operator, String window, String text) {
        if (window.isBlank() || text.isBlank()) throw new IllegalArgumentException("请填写接收窗口和消息。");
        messages.add(new Message(RailwayClock.now(), operator, window, text));
    }

    private static RouteKey key(Route route) {
        return new RouteKey(route.from(), route.via(), route.to(), route.train());
    }

    private static void validate(Route route) {
        if (route.from().isBlank() || route.via().isBlank() || route.to().isBlank()
                || route.from().equals(route.to()) || route.label().isBlank() || route.label().length() > 12
                || TicketOfficeModel.lookup(route.train(), route.from(), route.via()).stream()
                .noneMatch(train -> route.train().isBlank() || train.number().equals(route.train()))
                || TicketOfficeModel.lookup("", route.via(), route.to()).isEmpty()) {
            throw new IllegalArgumentException("请核对发站、经由站、到站及首程车次，经由简称最多12字。");
        }
    }

    void saveRoute(Route previous, Route route) {
        validate(route);
        var key = key(route);
        if (routes.containsKey(key) && (previous == null || !key.equals(key(previous)))) {
            throw new IllegalArgumentException("该经由已存在，请选中原记录修改。");
        }
        if (previous != null) routes.remove(key(previous));
        routes.put(key, route);
    }

    void deleteRoute(Route route) { routes.remove(key(route)); }

    String routeLabel(Train first, Train onward) {
        var route = routes.get(new RouteKey(first.from(), first.to(), onward.to(), first.number()));
        if (route == null) route = routes.get(new RouteKey(first.from(), first.to(), onward.to(), ""));
        return route == null ? first.to() : route.label();
    }

    List<Journey> findJourneys(String from, String to, LocalDate date) {
        if (from.isBlank() || to.isBlank() || from.equals(to)) throw new IllegalArgumentException("请填写不同的发站和到站。");
        var result = new ArrayList<Journey>();
        find(from, to, date.atStartOfDay(), null, List.of(), List.of(from), result);
        return result.stream().sorted(Comparator.comparingLong(Journey::minutes).thenComparing(Journey::numbers)).toList();
    }

    private void find(String station, String to, LocalDateTime earliest, LocalDateTime start, List<Train> path,
                      List<String> visited, List<Journey> result) {
        for (var train : TicketOfficeModel.lookup("", station, "")) {
            if (visited.contains(train.to())) continue;
            var departure = earliest.toLocalDate().atTime(LocalTime.parse(train.depart()));
            if (departure.isBefore(earliest)) departure = departure.plusDays(1);
            var arrival = departure.toLocalDate().atTime(LocalTime.parse(train.arrive()));
            if (arrival.isBefore(departure)) arrival = arrival.plusDays(1);
            var first = start == null ? departure : start;
            var next = new ArrayList<>(path);
            next.add(train);
            if (train.to().equals(to)) {
                result.add(new Journey(next, java.time.Duration.between(first, arrival).toMinutes()));
            } else if (next.size() < 3) {
                var stops = new ArrayList<>(visited);
                stops.add(train.to());
                find(train.to(), to, arrival.plusMinutes(1), first, next, stops, result);
            }
        }
    }

    void backup(Path root) throws IOException {
        Files.createDirectories(root);
        Path temporary = Files.createTempFile(root, "routes-", ".tmp");
        try {
            Files.writeString(temporary, JSON.toJson(routes()), StandardCharsets.UTF_8);
            Files.move(temporary, root.resolve("routes-backup.json"), StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private Map<RouteKey, Route> readBackup(Path root) throws IOException {
        var restored = JSON.fromJson(Files.readString(root.resolve("routes-backup.json")), Route[].class);
        if (restored == null) throw new IllegalArgumentException("备份文件为空。");
        var candidate = new LinkedHashMap<RouteKey, Route>();
        for (var route : restored) {
            if (route == null || route.from() == null || route.via() == null || route.to() == null
                    || route.train() == null || route.label() == null) throw new IllegalArgumentException("备份的经由字段不完整。");
            validate(route);
            if (candidate.putIfAbsent(key(route), route) != null) throw new IllegalArgumentException("备份包含重复经由。");
        }
        return candidate;
    }

    void restore(Path root) throws IOException {
        var candidate = readBackup(root);
        routes.clear();
        routes.putAll(candidate);
    }

    List<RouteDifference> compareBackup(Path root) throws IOException {
        var backup = readBackup(root);
        var differences = new ArrayList<RouteDifference>();
        routes.forEach((key, route) -> {
            var original = backup.get(key);
            if (original == null) differences.add(new RouteDifference(route, "新增"));
            else if (!route.equals(original)) differences.add(new RouteDifference(route, "已修改"));
        });
        backup.forEach((key, route) -> {
            if (!routes.containsKey(key)) differences.add(new RouteDifference(route, "已删除"));
        });
        return List.copyOf(differences);
    }

    List<Event> events(LocalDate date, String station, Report report) {
        return eventsFor(ledger.events(), date, station, report);
    }

    static List<Event> eventsFor(List<Event> source, LocalDate date, String station, Report report) {
        var end = report == Report.FLASH ? date.atTime(18, 0) : date.plusDays(1).atStartOfDay();
        var start = end.minusDays(1);
        return source.stream().filter(event -> !event.time().isBefore(start) && event.time().isBefore(end))
                .filter(event -> event.station().equals(station))
                .filter(event -> switch (report) {
                    case FLASH -> event.kind() == EventKind.ISSUE || event.kind() == EventKind.VOID
                            || event.kind() == EventKind.REFUND || event.kind() == EventKind.UNDO_REFUND;
                    case SALES -> event.kind() == EventKind.ISSUE || event.kind() == EventKind.VOID;
                    case REFUNDS -> event.kind() == EventKind.REFUND || event.kind() == EventKind.UNDO_REFUND;
                }).toList();
    }

    static Totals totals(List<Event> events, Predicate<Event> filter) {
        var selected = events.stream().filter(filter).toList();
        return new Totals(total(selected, EventKind.ISSUE),
                total(selected, EventKind.REFUND).minus(total(selected, EventKind.UNDO_REFUND)),
                total(selected, EventKind.VOID));
    }

    private static Total total(List<Event> events, EventKind type) {
        int count = 0;
        long amount = 0;
        long fee = 0;
        for (var event : events) {
            if (event.kind() != type) continue;
            count += event.count();
            amount += event.amount();
            fee += event.fee();
        }
        return new Total(count, amount, fee);
    }

    Path export(Path root, Report report, LocalDate date, String station) throws IOException {
        Files.createDirectories(root);
        Path batch = Files.createTempDirectory(root, report.fileKey + "-" + date + "-");
        var events = events(date, station, report);
        var totals = totals(events, ignored -> true);
        try {
            var detail = new ArrayList<String>();
            detail.add("时间,车站,业务,单号,工号,车次,票别,张数,票款,手续费");
            for (var event : events) {
                detail.add(csv(event.time().toString(), station, event.kind().label, event.reference(), event.operator(),
                        event.train(), event.category(), Integer.toString(event.count()), money(event.amount()), money(event.fee())));
            }
            Files.writeString(batch.resolve("detail.csv"), "\uFEFF" + String.join("\r\n", detail), StandardCharsets.UTF_8);
            var summary = new ArrayList<String>();
            summary.add("类型,张数,票款,手续费");
            if (report != Report.REFUNDS) {
                summary.add(summary("售票", totals.sales));
                summary.add(summary("废票", totals.voids));
            }
            if (report != Report.SALES) summary.add(summary("退票（扣除纠错）", totals.refunds));
            summary.add(report == Report.REFUNDS
                    ? summary("退款净额", new Total(totals.refunds.count, totals.refunds.amount - totals.refunds.fee, totals.refunds.fee))
                    : summary("票款净额", totals.net()));
            Files.writeString(batch.resolve("summary.csv"), "\uFEFF" + String.join("\r\n", summary), StandardCharsets.UTF_8);
        } catch (IOException e) {
            try {
                Files.deleteIfExists(batch.resolve("detail.csv"));
                Files.deleteIfExists(batch.resolve("summary.csv"));
                Files.deleteIfExists(batch);
            } catch (IOException cleanup) {
                e.addSuppressed(cleanup);
            }
            throw e;
        }
        exports.add(new Export(RailwayClock.now(), report.title, station, date, batch));
        return batch;
    }

    private static String summary(String label, Total total) {
        return csv(label, Integer.toString(total.count), money(total.amount), money(total.fee));
    }

    private static String csv(String... cells) {
        return String.join(",", java.util.Arrays.stream(cells).map(cell -> {
            String value = !cell.isEmpty() && "=+@-\t\r\n".indexOf(cell.charAt(0)) >= 0
                    && !cell.matches("-[0-9]+(?:\\.[0-9]+)?") ? "'" + cell : cell;
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }).toList());
    }

    static String money(long cents) {
        return String.format(Locale.ROOT, "%.2f", java.math.BigDecimal.valueOf(cents, 2));
    }
}
