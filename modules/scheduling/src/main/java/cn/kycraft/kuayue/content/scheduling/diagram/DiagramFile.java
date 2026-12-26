package cn.kycraft.kuayue.content.scheduling.diagram;

import cn.kycraft.kuayue.storage.RailwayNbt;

import static cn.kycraft.kuayue.content.scheduling.diagram.Timetable.*;


import cn.kycraft.kuayue.storage.Workstation;


import java.io.*;
import java.util.*;

/** The client submits a timetable job. Geometry, computed times and the disk are server-owned. */
public final class DiagramFile {
    public static final String PATH = "运行图/列车运行图.nbt";
    static final String STOCK_PATH = "运行图/车型库.nbt";
    public static final int MAX = 768 * 1024;
    private final Workstation pc;
    private byte[] previous, previousStocks;
    private Workspace current;
    private boolean modified;
    private long revision;

    boolean modified() { return modified; }
    long revision() { return revision; }
    byte[] view() { return encode(current); }

    byte[] join() throws IOException {
        return current == null ? load() : view();
    }

    public record Workspace(
            String source, List<Line> lines, Result saved, String problem, StockLibrary stocks) {
        Workspace(String source, List<Line> lines, Result saved, String problem) {
            this(source, lines, saved, problem, StockLibrary.initial(saved));
        }

        // Saved snapshots remain selectable even after the scanner switches to another atlas.
        public List<Route> catalog() {
            var unique = new LinkedHashMap<Line, Route>();
            if (saved != null) for (var r : saved.routes()) unique.put(r.line(), r);
            for (var line : lines) unique.putIfAbsent(line, new Route(source, line));
            return List.copyOf(unique.values());
        }
    }

    record Submission(List<Integer> indices, Job job, StockLibrary stocks, List<Primary> primaries) {
        Submission(List<Integer> indices, Job job) {
            this(indices, job, null, List.of());
        }

        static Submission from(List<Route> options, List<Route> selected, Job job) {
            return new Submission(selected.stream().map(r -> r.indexIn(options)).toList(), job, null,
                    selected.stream().map(Route::primary).toList());
        }

        Submission(StockLibrary stocks) {
            this(List.of(), null, stocks, List.of());
        }

        Submission(int index, Job job) {
            this(List.of(index), job);
        }
    }

    DiagramFile(Workstation pc) {
        this.pc = pc;
    }

    private byte[] fetch(String path) throws IOException {
        return pc.volume().readIfPresent(path);
    }

    private static final String FORMAT = "kuayue:timetable";
    private static final String STOCKS = "kuayue:stock_library";
    private record Drawing(List<Route> routes, Job job) {}

    /** Encode the editable timetable source, excluding all derived runs. Times are railway seconds. */
    public static byte[] drawing(List<Route> routes, Job job) {
        return bounded(RailwayNbt.encode(FORMAT, new Drawing(routes, job)));
    }

    /** Retain an editable source for correction. Derived runs are always rebuilt. */
    public static Result readSaved(byte[] data) {
        return read(data, false);
    }

    /** Publication verifies all standards and calendars, including inactive trains. */
    public static Result readPublished(byte[] data) {
        return read(data, true);
    }

    private static Result read(byte[] data, boolean publish) {
        if (data.length == 0 || data.length > MAX) throw new IllegalArgumentException("运行图文件大小异常");
        try {
            var file = RailwayNbt.decode(data, FORMAT, Drawing.class);
            var routes = List.copyOf(file.routes());
            var job = Objects.requireNonNull(file.job());
            return publish ? TrainPlanner.planForEdit(routes, job) : TrainPlanner.plan(routes, job);
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new IllegalArgumentException("运行图文件结构无效", ex);
        }
    }

    byte[] load() throws IOException {
        previous = fetch(PATH);
        Result saved = null;
        if (previous != null) {
            try {
                saved = readSaved(previous);
            } catch (RuntimeException e) {
                throw new IOException("本机运行图文件无效", e);
            }
        }
        var lines = new ArrayList<Line>();
        String message = "";
        try {
            lines.addAll(SurveyLines.read(pc.scan()));
        } catch (IOException | IllegalArgumentException e) {
            message = e.getMessage();
        }
        previousStocks = fetch(STOCK_PATH);
        StockLibrary stocks;
        try {
            stocks =
                    previousStocks == null
                            ? StockLibrary.initial(saved)
                            : RailwayNbt.decode(previousStocks, STOCKS, StockLibrary.class);
        } catch (RuntimeException e) {
            throw new IOException("本机车型库文件无效", e);
        }
        current = new Workspace(pc.selectedScan(), List.copyOf(lines), saved, message, stocks);
        return encode(current);
    }

    byte[] save(byte[] bytes) throws IOException {
        return apply(bytes, false);
    }

    byte[] submit(long expected, byte[] bytes, boolean edit) throws IOException {
        if (revision != expected) throw new IOException("编图已变更，请核对后再操作");
        byte[] reply;
        if (edit && bytes.length == 0) {
            reply = load();
            modified = false;
        } else reply = apply(bytes, edit);
        revision++;
        return reply;
    }

    private byte[] apply(byte[] bytes, boolean edit) throws IOException {
        var request = RailwayNbt.decode(bytes, "kuayue:diagram_input", Submission.class);
        if (request.primaries() == null || !request.primaries().isEmpty()
                && (request.primaries().size() != request.indices().size()
                        || request.primaries().stream().anyMatch(Objects::isNull)))
            throw new IOException("请核对各条测绘径路的主行别");
        if (request.stocks() != null) {
            if (edit || request.job() != null || !request.indices().isEmpty())
                throw new IOException("请分别保存运行图和车型库");
            var next =
                    new Workspace(
                            current.source(),
                            current.lines(),
                            current.saved(),
                            current.problem(),
                            request.stocks());
            byte[] view = encode(next);
            byte[] out = bounded(RailwayNbt.encode(STOCKS, request.stocks()));
            if (!Arrays.equals(previousStocks, fetch(STOCK_PATH)))
                throw new IOException("其他用户已修改车型库，请重新打开");
            pc.volume().write(STOCK_PATH, out);
            previousStocks = out;
            current = next;
            return view;
        }
        var options = current.catalog();
        var seen = new HashSet<Integer>();
        var routes = new ArrayList<Route>();
        for (int i : request.indices()) {
            if (i < 0 || i >= options.size() || !seen.add(i)) throw new IOException("测绘径路无效或重复");
            var original = options.get(i);
            // Geometry comes only from the host's catalog. The client selects a normal direction.
            var primary = request.primaries().isEmpty() ? original.primary()
                    : request.primaries().get(routes.size());
            if (original.line().path() == null && primary != original.primary())
                throw new IOException("原运行图未区分物理正线，请重新导入测绘图");
            routes.add(new Route(original.source(), original.line(), primary));
        }
        var result = TrainPlanner.planForEdit(routes, request.job());
        var next =
                new Workspace(
                        current.source(),
                        current.lines(),
                        result,
                        current.problem(),
                        current.stocks());
        byte[] view = encode(next);
        if (edit) {
            current = next;
            modified = true;
            return view;
        }
        byte[] out = drawing(result.routes(), result.job());
        if (!Arrays.equals(previous, fetch(PATH))) throw new IOException("其他用户已修改运行图，请重新打开");
        pc.volume().write(PATH, out);
        previous = out;
        modified = false;
        current = next;
        return view;
    }

    static byte[] encode(Object value) {
        return bounded(RailwayNbt.encode(value instanceof Submission ? "kuayue:diagram_input" : "kuayue:diagram_view", value));
    }

    private static byte[] bounded(byte[] data) {
        if (data.length > MAX) throw new IllegalArgumentException("图幅过大，请缩小编图范围");
        return data;
    }

    static Workspace decode(byte[] bytes) {
        return RailwayNbt.decode(bytes, "kuayue:diagram_view", Workspace.class);
    }
}
