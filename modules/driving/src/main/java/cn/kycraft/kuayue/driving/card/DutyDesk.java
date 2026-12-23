package cn.kycraft.kuayue.driving.card;

import static cn.kycraft.kuayue.driving.card.DutyCard.Duty;

import cn.kycraft.kuayue.driving.LkjNotices;
import cn.kycraft.kuayue.driving.data.*;
import cn.kycraft.kuayue.storage.*;

import net.minecraft.nbt.*;

import java.io.IOException;
import java.util.*;

/** The disk owns the editable material. On issue, resolve it against the published data set. */
public final class DutyDesk {
    static final String DIR = "lkj/ickgl";
    static final String BOOK = "duty.nbt";
    static final String ORDERS = DIR + "/notices";
    private final WorkVolume disk;
    private final Map<Integer, UUID> lines = new LinkedHashMap<>();
    private final List<Duty> book = new ArrayList<>();

    public DutyDesk(WorkVolume disk) {
        this.disk = disk;
    }

    // Only list the local disk. Reading/validating a compiled batch is an explicit selection.
    public List<String> dataFolders() throws IOException {
        var paths = new HashSet<>(disk.paths());
        String suffix = "/2KDATA.DAT";
        return paths.stream()
                .filter(p -> p.endsWith(suffix))
                .map(p -> p.substring(0, p.length() - suffix.length()))
                .filter(p -> LkjDataCodec.FILES.stream().allMatch(f -> paths.contains(p + "/" + f)))
                .sorted()
                .toList();
    }

    private String preferredDirectory = "";

    public String preferredDirectory(String fallback) throws IOException {
        loadBook();
        return preferredDirectory.isBlank() ? fallback : preferredDirectory;
    }

    public List<String> noticeFiles() throws IOException {
        return disk.listMeta(ORDERS).stream()
                .map(WorkFiles.Meta::name)
                .filter(n -> n.endsWith(".nbt"))
                .sorted()
                .toList();
    }

    private void loadBook() throws IOException {
        preferredDirectory = "";
        lines.clear();
        book.clear();
        if (disk.listMeta(DIR).stream().noneMatch(x -> x.name().equals(BOOK))) return;
        var tag = LkjDataCodec.decompress(disk.read(DIR + "/" + BOOK));
        preferredDirectory = tag.getString("Directory");
        for (var row : tag.getList("Duties", Tag.TAG_STRING))
            book.add(Duty.decode(row.getAsString()));
        var numbers = tag.getCompound("Lines");
        for (String key : numbers.getAllKeys())
            lines.put(Integer.parseInt(key), numbers.getUUID(key));
    }

    private void saveBook() throws IOException {
        var t = new CompoundTag();
        var numbers = new CompoundTag();
        lines.forEach((k, v) -> numbers.putUUID("" + k, v));
        t.putString("Directory", preferredDirectory);
        t.put("Lines", numbers);
        var duties = new ListTag();
        book.forEach(d -> duties.add(StringTag.valueOf(d.encode())));
        t.put("Duties", duties);
        disk.write(DIR + "/" + BOOK, LkjDataCodec.compress(t));
    }

    private LkjData.LoadedData compiled(String directory) throws IOException {
        var area = new WorkFiles();
        var present = disk.listMeta(directory).stream().map(WorkFiles.Meta::name).toList();
        if (!present.containsAll(LkjDataCodec.FILES))
            throw new IllegalArgumentException("请选择含有 2KDATA.DAT、XLB、ZMB 的编译输出目录");
        for (String name : LkjDataCodec.FILES)
            area.put(new WorkFiles.Entry(name, disk.read(directory + "/" + name), 0));
        var load = LkjDataCodec.load(area);
        if (!load.valid()) throw new IllegalArgumentException("请选择已编译的 2KDATA 目录");
        return load.data();
    }

    public record Stop(
            int section,
            LkjData.LineDirection direction,
            String journey,
            int station,
            String name) {
        public String label() {
            return section
                    + " "
                    + journey
                    + " "
                    + (direction == LkjData.LineDirection.DOWN ? "下行" : "上行")
                    + "   "
                    + station
                    + " "
                    + name;
        }
    }

    private int numberFor(UUID id) {
        for (var e : lines.entrySet()) if (e.getValue().equals(id)) return e.getKey();
        int number = 1;
        while (lines.containsKey(number)) number++;
        lines.put(number, id);
        return number;
    }

    public List<String> catalog(String directory, Duty save, boolean delete) throws IOException {
        return catalog(directory, save, delete, false);
    }

    public List<String> catalog(String directory, Duty save, boolean delete, boolean remember)
            throws IOException {
        loadBook();
        var data = compiled(directory);
        int orig = lines.size();
        var rows = new ArrayList<String>();
        for (var r : data.routes()) numberFor(r.lineId());
        var stations = new HashMap<UUID, LkjData.Station>();
        data.stations().forEach(s -> stations.put(s.id(), s));
        for (var j : data.journeys())
            for (var dir : LkjData.LineDirection.values()) {
                var route = data.route(j.number(), dir).orElse(null);
                if (route == null) continue;
                for (var p : route.stations()) {
                    var s = stations.get(p.stationId());
                    rows.add(
                            String.join(
                                    "\t",
                                    "S",
                                    "" + j.number(),
                                    dir.name(),
                                    clean(j.name()),
                                    "" + s.number(),
                                    clean(s.name())));
                }
            }
        if (save != null) {
            if (!delete) source(data, save);
            book.removeIf(save::sameTrip);
            if (!delete) book.add(save);
        }
        if (remember) preferredDirectory = directory;
        if (remember || save != null || orig != lines.size()) saveBook();
        book.forEach(d -> rows.add("D\t" + d.encode()));
        for (var file : noticeFiles()) rows.add("F\t" + file);
        return List.copyOf(rows);
    }

    private static String clean(String s) {
        return s.replaceAll("\\p{Cntrl}", " ");
    }

    static LkjData.Route source(LkjData.LoadedData data, Duty duty) {
        var route =
                data.route(duty.section(), duty.direction())
                        .orElseThrow(() -> new IllegalArgumentException("交路或行别无效"));
        boolean hasStation =
                data.stations().stream()
                        .anyMatch(
                                s ->
                                        s.number() == duty.station()
                                                && route.stations().stream()
                                                        .anyMatch(
                                                                p -> p.stationId().equals(s.id())));
        if (!hasStation) throw new IllegalArgumentException("本交路没有该车站");
        return route;
    }

    public DutyCard issue(String directory, Duty duty, List<IckglNotice> notices)
            throws IOException {
        loadBook();
        var data = compiled(directory);
        var initial = source(data, duty);
        // Include all future alternatives. The host will clip them to its chosen pieces.
        var reachable = new LinkedHashMap<UUID, LkjData.Route>();
        var todo = new ArrayDeque<UUID>();
        todo.add(initial.id());
        while (!todo.isEmpty()) {
            var id = todo.removeFirst();
            if (reachable.containsKey(id)) continue;
            var route = data.route(id).orElseThrow();
            reachable.put(id, route);
            for (var c : route.connections())
                for (var choice : c.choices()) todo.add(choice.routeId());
            for (var c : route.combinations()) todo.add(c.routeId());
        }
        var entries = new ArrayList<DutyCard.Entry>();
        for (var n : notices) {
            UUID line = lines.get(n.line());
            if (n.line() == 0) throw new IllegalArgumentException("请填写命令 " + n.command() + " 的线路号");
            if (n.kind() == IckglNotice.Kind.LIMIT
                    && (n.passengerSpeed() > 1000
                            || n.freightSpeed() > 1000
                            || n.start().equals(n.end())))
                throw new IllegalArgumentException("命令 " + n.command() + " 的限速或范围有误");
            if (!n.ends().isAfter(n.begins()))
                throw new IllegalArgumentException("命令 " + n.command() + " 起止时间有误");
            // An operator's number is authoritative. Never infer it from the drawing or km range.
            if (line == null || data.routes().stream().noneMatch(r -> r.lineId().equals(line))) {
                entries.add(new DutyCard.Entry(null, "", n));
                continue;
            }
            var candidates =
                    reachable.values().stream()
                            .filter(
                                    r ->
                                            r.lineId().equals(line)
                                                    && LkjNotices.applies(n, r.lineDirection()))
                            .toList();
            if (candidates.isEmpty()) continue;
            entries.add(new DutyCard.Entry(line, candidates.getFirst().lineName(), n));
        }
        return new DutyCard(UUID.randomUUID(), duty, entries);
    }

    private static String path(String name) {
        WorkFiles.validName(name);
        if (!name.endsWith(".nbt")) name += ".nbt";
        return ORDERS + "/" + name;
    }

    /** A notice file preserves the operator's line numbers, even on an empty disk. */
    public void save(String name, List<IckglNotice> notices) throws IOException {
        var tag = new CompoundTag();
        var list = new ListTag();
        for (var n : notices) list.add(StringTag.valueOf(n.encode()));
        tag.put("Orders", list);
        disk.write(path(name), LkjDataCodec.compress(tag));
    }

    public List<String> open(String name) throws IOException {
        var t = LkjDataCodec.decompress(disk.read(path(name)));
        if (!(t.get("Orders") instanceof ListTag list)
                || list.size() > DutyCard.MAX_NOTICES
                || !list.isEmpty() && list.getElementType() != Tag.TAG_STRING)
            throw new IllegalArgumentException("揭示文件无效");
        return list.stream()
                .map(Tag::getAsString)
                .map(IckglNotice::decode)
                .map(IckglNotice::encode)
                .toList();
    }
}
