package cn.kycraft.kuayue.content.scheduling.diagram;

import static cn.kycraft.kuayue.content.scheduling.diagram.Timetable.*;

import static java.nio.charset.StandardCharsets.UTF_8;

import cn.kycraft.kuayue.storage.Workstation;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.*;
import java.util.*;

/** The client submits a timetable job. Geometry, computed times and the disk are server-owned. */
public final class DiagramFile {
    public static final String PATH = "运行图/列车运行图.json";
    static final String STOCK_PATH = "运行图/车型库.json";
    public static final int MAX = 768 * 1024;
    // A numeric interval in an existing diagram was expressed in real seconds.
    // Keep that conversion at the file boundary. New intervals name their unit explicitly.
    private static final JsonDeserializer<Interval> INTERVAL =
            (value, type, context) ->
                    value.isJsonPrimitive()
                            ? Interval.real(value.getAsInt())
                            : new Interval(
                                    value.getAsJsonObject().get("railwaySeconds").getAsInt());
    private static final Gson JSON =
            new GsonBuilder().registerTypeAdapter(Interval.class, INTERVAL).create();
    private final Workstation pc;
    private byte[] previous, previousStocks;
    private Workspace current;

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

    record Submission(List<Integer> indices, Job job, StockLibrary stocks) {
        Submission(List<Integer> indices, Job job) {
            this(indices, job, null);
        }

        Submission(StockLibrary stocks) {
            this(List.of(), null, stocks);
        }

        Submission(int index, Job job) {
            this(List.of(index), job);
        }
    }

    DiagramFile(Workstation pc) {
        this.pc = pc;
    }

    private byte[] fetch(String path) throws IOException {
        return pc.volume().paths().contains(path) ? pc.volume().read(path) : null;
    }

    /** Recompute both local and published schedules from the same saved survey and job. */
    public static Result readSaved(byte[] data) {
        if (data.length == 0 || data.length > MAX) throw new IllegalArgumentException("运行图文件大小异常");
                var file = JsonParser.parseString(new String(data, UTF_8)).getAsJsonObject();
                // Single-route worksheets have no route fields on services or windows (index 0).
                var routes =
                        file.has("routes")
                                ? Arrays.asList(JSON.fromJson(file.get("routes"), Route[].class))
                                : List.of(
                                        new Route(
                                                file.get("source").getAsString(),
                                                JSON.fromJson(file.get("line"), Line.class)));
                return TrainPlanner.plan(routes, readJob(routes, file.getAsJsonObject("job")));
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
                            : Objects.requireNonNull(
                                    JSON.fromJson(
                                            new String(previousStocks, UTF_8), StockLibrary.class));
        } catch (RuntimeException e) {
            throw new IOException("本机车型库文件无效", e);
        }
        current = new Workspace(pc.selectedScan(), List.copyOf(lines), saved, message, stocks);
        return encode(current);
    }

    // A previous worksheet could store a speed override alongside the actual timetable.
    // Recover missing times once on disk input. Explicit standards always win.
    private static Job readJob(List<Route> routes, JsonObject data) {
        var job = JSON.fromJson(data, Job.class);
        boolean converted = false;
        for (int i = 0; i < job.trains().size(); i++) {
            var train = job.trains().get(i);
            var stops =
                    data.getAsJsonArray("trains").get(i).getAsJsonObject().getAsJsonArray("stops");
            for (int j = 1; j < stops.size(); j++) {
                var row = stops.get(j).getAsJsonObject();
                var speed = row.get("averageKmh");
                if (train.stops().get(j).standard() != null || speed == null || speed.isJsonNull())
                    continue;
                var section = SectionSpeed.of(routes, job.rules(), train, j - 1);
                row.add(
                        "standard",
                        JSON.toJsonTree(Standard.pure(section.seconds(speed.getAsDouble()))));
                converted = true;
            }
        }
        return converted ? JSON.fromJson(data, Job.class) : job;
    }

    byte[] save(byte[] bytes) throws IOException {
        var request = JSON.fromJson(new String(bytes, UTF_8), Submission.class);
        if (request.stocks() != null) {
            if (request.job() != null || !request.indices().isEmpty())
                throw new IOException("请分别保存运行图和车型库");
            var next =
                    new Workspace(
                            current.source(),
                            current.lines(),
                            current.saved(),
                            current.problem(),
                            request.stocks());
            byte[] view = encode(next);
            byte[] out = encode(request.stocks());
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
            routes.add(options.get(i));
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
        byte[] out = encode(result);
        if (!Arrays.equals(previous, fetch(PATH))) throw new IOException("其他用户已修改运行图，请重新打开");
        pc.volume().write(PATH, out);
        previous = out;
        current = next;
        return view;
    }

    static byte[] encode(Object value) {
        byte[] data = JSON.toJson(value).getBytes(UTF_8);
        if (data.length > MAX) throw new IllegalArgumentException("图幅过大，请缩小编图范围");
        return data;
    }

    static Workspace decode(byte[] bytes) {
        return JSON.fromJson(new String(bytes, UTF_8), Workspace.class);
    }
}
