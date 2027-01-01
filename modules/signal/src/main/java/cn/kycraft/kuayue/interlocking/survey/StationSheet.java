package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import com.simibubi.create.content.trains.graph.TrackGraphLocation;
import com.simibubi.create.content.trains.signal.TrackEdgePoint;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/** Owns editable domain state. Menus submit operations; archive and transport own serialization. */
public final class StationSheet {
    public enum Mode {
        SURVEY("测绘"),
        TRACK("标股道"),
        ROUTE("定正线"),
        MILEAGE("标里程");
        final String title;

        Mode(String title) {
            this.title = title;
        }

        @Override
        public String toString() {
            return title;
        }
    }

    enum Mark {
        TRACK,
        EXTEND,
        START,
        VIA,
        TURNBACK,
        END,
        CENTRE,
        MILEAGE,
        BASE,
        PAIR,
        REBIND
    }

    static final java.util.regex.Pattern STATION_CODE =
            java.util.regex.Pattern.compile("[A-Z0-9]{2,8}");
    final SurveyDocument document;
    UUID editedTrack;

    public StationSheet(SurveyDocument document) {
        this.document = document.copy();
    }

    public StationSheet() {
        this(new SurveyDocument());
    }

    public SurveyDocument snapshot() {
        return document.copy();
    }

    static StationSheet of(ItemStack item) {
        var doc = PaperArchive.get(item);
        return new StationSheet(doc == null ? new SurveyDocument() : doc.sheet);
    }

    void save(ItemStack item) {
        PaperArchive.store(item, document);
    }

    UUID id() {
        if (document.id == null) document.id = UUID.randomUUID();
        return document.id;
    }

    boolean isStation() {
        return document.station != null;
    }

    String generatedCode() {
        String id = document.station.toString();
        return id.substring(id.length() - 6).toUpperCase(Locale.ROOT);
    }

    String code() {
        return document.stationCode;
    }

    String name() {
        return !document.name.isBlank()
                ? document.name
                : isStation() ? "未命名车站 #" + generatedCode() : "未命名图幅";
    }

    void station(String name, String code) {
        if (!measured()) throw new IllegalArgumentException("请先测绘本图");
        if (!code.isEmpty() && !STATION_CODE.matcher(code).matches())
            throw new IllegalArgumentException("车站码须为 2–8 位大写字母或数字");
        if (!isStation()) document.station = UUID.randomUUID();
        document.name = name.strip();
        document.stationCode = code;
    }

    Mode mode() {
        return document.selection.mode;
    }

    void mode(Mode mode) {
        document.selection.mode = mode;
    }

    SurveyRails map() {
        return document.map == null ? SurveyRails.EMPTY : document.map;
    }

    boolean measured() {
        return document.map != null;
    }

    boolean register(ItemStack card) {
        if (!LineApproval.isIssued(card)) return false;
        var line = LineApproval.data(card);
        if (document.lines.stream().noneMatch(l -> l.id().equals(line.id())))
            document.lines.add(
                    new Line(line.id(), line.name(), line.approvalId(), line.approvalName()));
        activate(line.id());
        return true;
    }

    void activate(UUID line) {
        var s = document.selection;
        if (!Objects.equals(line, s.line)) {
            s.singleTrack = false;
            s.pass = 0;
            s.route = null;
        }
        s.line = line;
    }

    void passage(int delta) {
        document.selection.pass = Math.max(0, document.selection.pass + delta);
        document.selection.route = null;
    }

    void filter(UUID line) {
        document.selection.filter = line;
    }

    void page(int page) {
        document.selection.page = page;
    }

    void selection(Selection selection) {
        document.selection = selection.copy();
    }

    RouteService selectedService() {
        var s = document.selection;
        return s.line == null ? null : new RouteService(s.line, s.singleTrack, s.pass);
    }

    void restoreChoice(RouteService service) {
        if (service == null) return;
        activate(service.line());
        document.selection.singleTrack = service.singleTrack();
        document.selection.pass = service.pass();
    }

    void pageCount(int count) {
        document.selection.pageCount = count;
    }

    void cycleFilter(List<UUID> choices) {
        if (choices.isEmpty()) {
            document.selection.filter = null;
            return;
        }
        var values = new ArrayList<UUID>();
        values.add(null);
        values.addAll(choices);
        document.selection.filter =
                values.get(
                        Math.floorMod(
                                values.indexOf(document.selection.filter) + 1, values.size()));
    }

    String restoreAutomatic() {
        var r = visit(false);
        if (!canRestoreAutomatic()) return "";
        RouteEdits.automatic(r);
        return "已恢复区间自动推导";
    }

    String cancelPreview() {
        var r = visit(false);
        if (r == null) return "";
        RouteEdits.cancelPreview(r);
        return "已放弃预览";
    }

    String continueStock(Point point, String name) {
        for (var stock : document.stocks)
            if (stock.name.equals(name) && !offsets(pathOf(stock), point).isEmpty()) {
                editedTrack = stock.id;
                return name;
            }
        return "请选经过此处的股道";
    }

    String declare(StationSheet remote, Point point) {
        var r = visit(true);
        if (r == null) return "请先登记线路";
        var candidate = remote.visit(false);
        if (candidate == null
                || !r.service.line().equals(candidate.service.line())
                || r.sign() != candidate.sign()) return "对站图缺少该线路已选径路";
        var opposite = PaperNetwork.matches(r.end(), point) ? candidate.start() : candidate.end();
        if (opposite == null || opposite.point == null) return "对站图缺少进入断面";
        r.declarations.removeIf(d -> PaperNetwork.matches(d.local, point));
        var d = new Declaration();
        d.local = new Located(point);
        d.station = remote.document.station;
        d.remote = new Located();
        opposite.copyTo(d.remote);
        d.remotePass = candidate.service.pass();
        r.declarations.add(d);
        return "此端去 " + remote.name();
    }

    Route visit(boolean create) {
        var s = document.selection;
        if (s.line == null) return null;
        var candidates = document.routes.stream().filter(this::selectedService).toList();
        if (s.route != null) for (var r : candidates) if (r.id.equals(s.route)) return r;
        if (candidates.size() == 1) return candidates.getFirst();
        if (candidates.size() > 1 || !create) return null;
        var r = new Route(new RouteService(s.line, s.singleTrack, s.pass));
        document.routes.add(r);
        return r;
    }

    private boolean selectedService(Route r) {
        var s = document.selection;
        return Objects.equals(s.line, r.service.line())
                && s.singleTrack == r.service.singleTrack()
                && s.pass == r.service.pass();
    }

    void selectVisitAt(Point point) {
        if (isStation()) return;
        var snap = map();
        var hits =
                document.routes.stream()
                        .filter(this::selectedService)
                        .filter(
                                r -> {
                                    if (r.adopted != null)
                                        return !offsets(r.adopted.path, point).isEmpty();
                                    return RouteSection.of(r)
                                            .map(section -> !offsets(section.inferredPath(snap), point).isEmpty())
                                            .orElse(false);
                                })
                        .toList();
        document.selection.route = hits.size() == 1 ? hits.getFirst().id : null;
    }

    boolean canRestoreAutomatic() {
        var r = visit(false);
        return !isStation() && r != null && r.adopted != null && r.draft == null;
    }

    String survey(TrackGraphLocation loc) {
        if (measured()) return "已保存底图，请先手动清空后再测";
        var next = SurveySignalNumbers.initialise(document.map, CreateSurveyRails.capture(loc));
        if (next.rails.isEmpty()) return "此处没有可测钢轨";
        id();
        document.dimension = loc.edge.getFirst().dimension.location().toString();
        document.seed = CreateSurveyRails.point(loc);
        document.map = next;
        revalidate(next);
        return name()
                + " · "
                + next.rails.size()
                + " 段，"
                + next.gates.stream().filter(Gate::entry).count()
                + " 架进站机";
    }

    private static boolean validBoundary(SurveyRails map, Point point, TrackEdgePoint device) {
        if (!map.boundaryAt(point)) return false;
        return CreateSurveyRails.cutsSurvey(device)
                || map.divisions.stream().anyMatch(p -> p.key().equals(point.key()));
    }

    String field(
            Mark action, TrackGraphLocation loc, TrackEdgePoint device, String text, Vec3 look) {
        var snap = map();
        var edge = loc.graph.getConnection(loc.edge.map(loc.graph::locateNode));
        var point = snap.rebind(CreateSurveyRails.point(loc), edge.getDirectionAt(loc.position));
        if (point == null) return "所点钢轨在已保存的底图范围外";
        selectVisitAt(point);
        return annotate(action, point, text, look, validBoundary(snap, point, device));
    }

    // Point and membership have already been resolved on the server for this sheet.
    String annotate(Mark action, Point point, String text, Vec3 look, boolean boundary) {
        var snap = map();
        if (!isStation() && (action == Mark.START || action == Mark.END))
            return "区间由进站信号机自动推导";
        if (action == Mark.START || action == Mark.END)
            if (!endpoint(point))
                return "请点进站信号机或站中心设置正线" + (action == Mark.START ? "起点" : "终点");
        if (action == Mark.REBIND) {
            var matches =
                    allMarks().stream()
                            .filter(
                                    m ->
                                            m.pending
                                                    && (text.isBlank()
                                                            || text.equals(m.name)
                                                            || m.id != null
                                                                    && (text.equalsIgnoreCase(m.id.toString())
                                                                            || text.equalsIgnoreCase(PaperNetwork.shortId(m.id)))))
                            .toList();
            if (matches.size() != 1) return "请填写待重绑选点的名称或编号";
            var mark = matches.getFirst();
            boolean endpoint =
                    document.routes.stream().anyMatch(r -> mark == r.start() || mark == r.end());
            if (endpoint && !endpoint(point))
                return "请点替代的进站信号机或站中心";
            locate(mark, point, snap);
            if (mark instanceof Stock stock) {
                var path = snap.track(point);
                if (!path.isEmpty()) {
                    var through =
                            path.stream().filter(l -> l.contains(point)).findFirst().orElseThrow();
                    boolean forward = snap.tangent(point).dot(look) >= 0;
                    if (forward != (through.to() > through.from())) path = reverse(path);
                    stock.alongTangent = forward;
                }
                StockEdits.replacePath(this, stock, List.of(point), path);
                return path.isEmpty() ? "股道定位已更新，请重新标记范围" : "股道已重新绑定，请重新选择岔后股道及预览正线";
            }
            for (var r : document.routes)
                if (mark == r.start()
                        || mark == r.end()
                        || r.via().stream().anyMatch(p -> p == mark)) RouteEdits.invalidate(r);
            return "选点已重新绑定，请重新预览正线";
        }
        if (action == Mark.CENTRE) {
            if (!isStation()) return "请在车站图上标记站中心";
            var centre = document.centres.stream().filter(c -> samePoint(c, point))
                    .findFirst().orElseGet(() -> add(document.centres, new Located()));
            centre.name = text.isBlank() ? "站中心" : text.strip();
            locate(centre, point, snap);
            return centre.name;
        }
        if (action == Mark.TRACK || action == Mark.EXTEND)
            return track(snap, point, text, look, action == Mark.EXTEND);
        var route = visit(true);
        if (route == null)
            return document.selection.line != null ? "此处无法唯一确定区间，请选择明确的区间位置" : "请先放入已盖章的线路卡";
        if (action == Mark.BASE || action == Mark.PAIR) {
            if (offsets(pathOf(route), point).isEmpty()) return "断面不在已采用正线上";
            if (action == Mark.BASE) {
                var source = new MileageSource();
                source.point = point;
                source.visit = route.id;
                document.base = source;
                return "已取基准，请在对应行别点另一断面";
            }
            var source = document.base;
            if (source == null || source.visit == null || source.visit.equals(route.id))
                return "请先在另一经过取基准";
            var other = document.routes.stream().filter(r -> r.id.equals(source.visit)).findFirst();
            if (other.isEmpty() || !other.get().service.line().equals(route.service.line()))
                return "只可借用同线基准";
            var mark =
                    route.references.stream()
                            .filter(m -> samePoint(m, point))
                            .findFirst()
                            .orElseGet(() -> add(route.references, new MileageReference()));
            locate(mark, point, snap);
            mark.source = source.copy();
            document.base = null;
            return "已记对应断面";
        }
        if (action == Mark.MILEAGE) {
            boolean automatic = !isStation() && route.adopted == null;
            if (!automatic && offsets(pathOf(route), point).isEmpty()) return "请选择已采用的本线正线";
            var sides = text.split("[|｜]", -1);
            var value = PaperMileage.parseMileage(sides[0].strip());
            var after = sides.length == 2 ? PaperMileage.parseMileage(sides[1].strip()) : null;
            if (value == null || sides.length > 1 && after == null)
                return "请输入公里标 K3+123 或断链 K1+123 | K2+345";
            var mark = route.mileage.stream().filter(m -> samePoint(m, point)).findFirst()
                    .orElseGet(() -> add(route.mileage, new MileageMark()));
            mark.millimetres = value;
            mark.after = after;
            mark.name = text;
            locate(mark, point, snap);
            var measured = RouteMileage.resolve(route, snap);
            if (measured.conflict()) return mark.name + " · " + measured.problem();
            var conflict = SurveyMainlines.conflicts(document, Route::sign).get(route.id);
            if (conflict != null) return mark.name + " · " + conflict;
            String result = automatic ? "已记录，待按本线正线核对" : mileageText(route, point);
            return mark.name + (mark.name.equals(result) ? "" : " · " + result);
        }
        var work = working(route);
        if (action == Mark.VIA || action == Mark.TURNBACK) {
            if (!work.via.isEmpty() && samePoint(work.via.getLast(), point)) return "此必经点已登记";
            var pin = new Waypoint();
            locate(pin, point, snap);
            pin.reverse = action == Mark.TURNBACK;
            work.via.add(pin);
            var chosen =
                    document.stocks.stream()
                            .filter(
                                    t ->
                                            text.equals(t.name)
                                                    && !t.pending
                                                    && !offsets(t.path, point).isEmpty())
                            .findFirst();
            if (chosen.isPresent()) {
                pin.stock = chosen.get().id;
                pin.name = chosen.get().name;
            }
        } else {
            var pin = action == Mark.START ? work.start : work.end;
            if (pin == null) pin = new Waypoint();
            locate(pin, point, snap);
            if (action == Mark.START) work.start = pin;
            else work.end = pin;
        }
        return preview(route, snap);
    }

    private String preview(Route route, SurveyRails snap) {
        var work = working(route);
        work.preview = List.of();
        if (work.end == null || work.start == null) return "已保留选点，请指定正线另一端";
        var path = propose(snap, work);
        if (path.isEmpty()) return "选定各点之间无合法通过径路";
        work.preview = List.copyOf(path);
        return "待采用径路 " + String.format(Locale.ROOT, "%.2f m", length(path));
    }

    String removeVia(Point point) {
        var r = visit(false);
        if (r == null || !RouteEdits.removeVia(r, point)) return "此处没有必经或折返点";
        return "已撤此处最后一个必经点 · " + preview(r, map());
    }

    String removeRoute(UUID id) {
        if (document.sealed) throw new IllegalArgumentException("图纸已封装，请在制图台创建修订稿");
        var route = document.routes.stream().filter(r -> id.equals(r.id)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("径路已改变，请重新选择"));
        document.routes.remove(route);
        if (id.equals(document.selection.route)) document.selection.route = null;
        if (document.base != null && id.equals(document.base.visit)) document.base = null;
        for (var other : document.routes)
            other.references.removeIf(ref -> ref.source != null && id.equals(ref.source.visit));
        return "已删除径路";
    }

    String removeTrack(Point point, String name) {
        var matches =
                document.stocks.stream()
                        .filter(
                                t ->
                                        name.isBlank()
                                                ? !offsets(t.path, point).isEmpty()
                                                : name.equals(t.name))
                        .toList();
        if (matches.size() != 1) return "请填写要删除的股道号";
        var stock = matches.getFirst();
        StockEdits.remove(this, stock);
        return "已删除股道 " + stock.name + "，引用它的正线须重新预览";
    }

    String renameTrack(Point point, String name) {
        if (name.isBlank()) return "请输入股道号";
        var here = document.stocks.stream().filter(t -> !offsets(t.path, point).isEmpty()).toList();
        if (here.size() != 1
                || document.stocks.stream()
                        .anyMatch(t -> t != here.getFirst() && name.equals(t.name)))
            return "股道号或所点钢轨有歧义";
        StockEdits.rename(this, here.getFirst(), name);
        return name;
    }

    String adopt() {
        var r = visit(false);
        if (r == null || r.draft == null || r.draft.preview.isEmpty()) return "请先预览正线";
        if (!isStation()) return "区间由进站信号机自动推导";
        String failure = SurveyMainlines.drawingFailure(document, r.draft.preview, r.service.singleTrack(), r.id);
        if (!failure.isEmpty()) return failure;
        RouteEdits.adopt(r);
        var oriented = RouteMileage.resolve(r, map());
        if (oriented.conflict()) return "已采用正线 · " + oriented.problem();
        return "已采用正线";
    }

    static RouteDraft working(Route route) {
        return RouteEdits.working(route);
    }

    private List<Leg> propose(SurveyRails snap, RouteChoices r) {
        if (r.start == null || r.end == null) return List.of();
        var start = r.start;
        var end = r.end;
        if (!entryEndpoint(snap, start) || !entryEndpoint(snap, end)
                || !snap.entryAt(start.point) && !snap.entryAt(end.point)) return List.of();
        var waypoints = new ArrayList<Point>();
        waypoints.add(start.point);
        var headings = new ArrayList<Leg>();
        headings.add(null);
        var rawReversals = new HashSet<Integer>();
        for (var via : r.via) {
            if (via.stock == null) {
                var p = via.point;
                if (via.reverse) rawReversals.add(waypoints.size());
                waypoints.add(p);
                headings.add(null);
                continue;
            }
            var selected = document.stocks.stream().filter(t -> via.stock.equals(t.id)).findFirst();
            if (selected.isEmpty() || selected.get().pending) return List.of();
            var t = selected.get();
            var stock = t.path;
            if (stock.isEmpty()) return List.of();
            var along = new ArrayList<Point>();
            for (var leg : stock) {
                var midpoint = snap.pointAt(leg.edge(), (leg.from() + leg.to()) / 2);
                if (midpoint == null) return List.of();
                along.add(midpoint);
            }
            var first = waypoints.getLast();
            var front = snap.path(List.of(first, along.getFirst()));
            var back = snap.path(List.of(first, along.getLast()));
            if (!back.isEmpty() && (front.isEmpty() || length(back) < length(front)))
                Collections.reverse(along);
            waypoints.addAll(along);
            headings.addAll(Collections.nCopies(along.size(), null));
        }
        waypoints.add(end.point);
        headings.add(null);
        var ordered = new ArrayList<Point>();
        var directions = new ArrayList<Leg>();
        var reversalIndices = new HashSet<Integer>();
        for (int i = 0; i < waypoints.size(); i++) {
            var p = waypoints.get(i);
            if (ordered.isEmpty() || !p.equals(ordered.getLast())) {
                ordered.add(p);
                directions.add(headings.get(i));
            } else if (headings.get(i) != null)
                directions.set(directions.size() - 1, headings.get(i));
            if (rawReversals.contains(i)) reversalIndices.add(ordered.size() - 1);
        }
        var result = new ArrayList<Leg>();
        int begin = 0;
        for (int i = 1; i < ordered.size(); i++) {
            boolean reversal = reversalIndices.contains(i);
            if (!reversal && i < ordered.size() - 1) continue;
            Leg prior = result.isEmpty() ? null : result.getLast();
            boolean finalLeg = i == ordered.size() - 1;
            var section =
                    snap.path(
                            ordered.subList(begin, i + 1),
                            directions.subList(begin, i + 1),
                            l ->
                                    prior == null
                                            ? followsEndpointEdge(start, l)
                                            : l.edge().equals(prior.edge())
                                                    && (l.to() > l.from())
                                                            != (prior.to() > prior.from()),
                            l -> !finalLeg || followsEndpointEdge(end, l));
            if (section.isEmpty()) return List.of();
            result.addAll(section);
            begin = i;
        }
        return result;
    }

    int markCentres(Point first, double span, String name) {
        if (!isStation()) throw new IllegalArgumentException("请在车站图上标记站中心");
        int added = 0;
        for (var p : SurveyCentreLine.across(map(), first, span).points()) {
            if (centreAt(p).isPresent()) continue;
            annotate(Mark.CENTRE, p, name, Vec3.ZERO, false);
            added++;
        }
        return added;
    }

    Optional<Located> centreAt(Point point) {
        return document.centres.stream().filter(c -> !c.pending && samePoint(c, point)).findFirst();
    }

    boolean endpoint(Point p) {
        return p != null && (map().entryAt(p) || centreAt(p).isPresent());
    }

    String endpointName(Point p) {
        if (p == null) return "待选";
        for (var gate : map().gates)
            if (gate.boundary() && PaperNetwork.matches(gate.point(), p)) return gate.number();
        return centreAt(p).map(c -> c.name.isBlank() ? "站中心" : c.name)
                .orElse(map().boundaryAt(p) ? "管界" : "待核对");
    }

    private boolean entryEndpoint(SurveyRails snap, Waypoint pin) {
        return pin != null && endpoint(pin.point);
    }

    private static boolean followsEndpointEdge(Waypoint pin, Leg leg) {
        return pin.point.edge().equals(leg.edge());
    }

    String mileageText(Route route, Point point) {
        var scale = mileage(route);
        return offsets(pathOf(route), point).stream()
                .map(d -> scale.at(d).display())
                .distinct()
                .reduce((a, b) -> a + " / " + b)
                .orElse("待定");
    }

    PaperMileage mileage(Route route) {
        var miles = PaperMileage.local(route);
        attachReferences(miles, route, document.routes, PaperMileage::local);
        return miles;
    }

    void attachReferences(
            PaperMileage miles,
            Route route,
            List<Route> candidates,
            java.util.function.Function<Route, PaperMileage> sourceScale) {
        for (var m : route.references) {
            var src = m.source;
            if (m.pending || src == null || src.visit == null) continue;
            var other = candidates.stream().filter(v -> v.id.equals(src.visit)).findFirst();
            if (other.isEmpty()) continue;
            var from = offsets(pathOf(other.get()), src.point);
            var to = offsets(pathOf(route), m.point);
            if (from.size() == 1 && to.size() == 1)
                miles.reference(
                        to.getFirst(), src.visit, from.getFirst(), sourceScale.apply(other.get()));
        }
    }

    public static double length(List<Leg> path) {
        return path.stream().mapToDouble(Leg::length).sum();
    }

    static List<Leg> pathOf(Route route) {
        return route.path();
    }

    static List<Leg> pathOf(Stock stock) {
        return stock.pending ? List.of() : stock.path;
    }

    private String track(SurveyRails snap, Point point, String name, Vec3 look, boolean extend) {
        if (name.isBlank()) return "请输入股道号";
        var stock =
                document.stocks.stream().filter(t -> name.equals(t.name)).findFirst().orElse(null);
        if (extend && stock == null) return "请先登记这条股道";
        if (!extend && stock != null) return "已存在股道 " + name + "，请删除后重新登记或接着标";
        List<Leg> path;
        List<Point> pins;
        if (extend) {
            var nextPins = new ArrayList<>(stock.pins);
            nextPins.add(point);
            pins = nextPins;
            path = snap.extend(stock.path, point, false);
            if (path.isEmpty()) return "股道无法按此方向延续";
        } else {
            path = snap.track(point);
            if (path.isEmpty()) return "请点岔后股道";
            stock = named(document.stocks, name, Stock::new);
            var picked = path.stream().filter(l -> l.contains(point)).findFirst().orElseThrow();
            boolean forward = snap.tangent(point).dot(look) >= 0;
            if (forward != (picked.to() > picked.from())) path = reverse(path);
            stock.alongTangent = forward;
            pins = List.of(point);
            locate(stock, point, snap);
        }
        editedTrack = stock.id;
        StockEdits.replacePath(this, stock, pins, path);
        return name + " · " + String.format(Locale.ROOT, "%.2f m", length(path));
    }

    static <T> T add(List<T> items, T item) {
        items.add(item);
        return item;
    }

    static <T extends Located> T named(
            List<T> items, String name, java.util.function.Supplier<T> factory) {
        return items.stream()
                .filter(m -> name.equals(m.name))
                .findFirst()
                .orElseGet(
                        () -> {
                            var m = factory.get();
                            m.name = name;
                            return add(items, m);
                        });
    }

    private static void locate(Located mark, Point point, SurveyRails snap) {
        mark.point = point;
        mark.tangent = snap.tangent(point);
        mark.pending = false;
    }

    private static boolean samePoint(Located mark, Point point) {
        return PaperNetwork.matches(mark.point, point);
    }

    List<Located> allMarks() {
        var marks = new ArrayList<Located>(document.stocks);
        marks.addAll(document.centres);
        for (var r : document.routes) {
            if (r.start() != null) marks.add(r.start());
            if (r.end() != null) marks.add(r.end());
            marks.addAll(r.via());
            marks.addAll(r.mileage);
            marks.addAll(r.references);
        }
        return marks;
    }

    private static boolean between(List<Leg> path, Point a, Point gate, Point b) {
        for (var x : offsets(path, a))
            for (var y : offsets(path, b))
                for (var z : offsets(path, gate))
                    if (z > Math.min(x, y) + EPS && z < Math.max(x, y) - EPS) return true;
        return false;
    }

    void revalidate(SurveyRails snap) {
        revalidate(snap, map());
    }

    void revalidate(SurveyRails snap, SurveyRails original) {
        var positions = new ArrayList<>(allMarks());
        if (document.base != null) positions.add(document.base);
        var localVisits = new HashSet<UUID>();
        document.routes.forEach(r -> localVisits.add(r.id));
        for (var r : document.routes) {
            if (r.section != null) {
                var a = snap.rebind(r.section.start(), original.tangent(r.section.start()));
                var b = snap.rebind(r.section.end(), original.tangent(r.section.end()));
                r.section =
                        new RouteSection(
                                a == null ? r.section.start() : a,
                                b == null ? r.section.end() : b,
                                a == null || b == null);
            }
            for (var d : r.declarations) if (d.local != null) positions.add(d.local);
            for (var ref : r.references)
                if (ref.source != null && localVisits.contains(ref.source.visit))
                    positions.add(ref.source);
        }
        for (var mark : positions) {
            if (mark.point == null) {
                mark.pending = true;
                continue;
            }
            var tangent = mark.tangent == null ? original.tangent(mark.point) : mark.tangent;
            var match = snap.rebind(mark.point, tangent);
            if (match != null) mark.point = match;
            mark.pending = match == null;
        }
        for (var stock : document.stocks) {
            stock.pins =
                    stock.pins.stream()
                            .map(
                                    p -> {
                                        var next = snap.rebind(p, original.tangent(p));
                                        return next == null ? p : next;
                                    })
                            .toList();
            if (stock.pending) {
                StockEdits.invalidateRoutes(this, stock.id);
                continue;
            }
            var origin = stock.point;
            var path = snap.track(origin);
            if (!path.isEmpty()) {
                var through =
                        path.stream().filter(l -> l.contains(origin)).findFirst().orElseThrow();
                var tangent = stock.tangent == null ? Vec3.ZERO : stock.tangent;
                boolean along = (snap.tangent(origin).dot(tangent) >= 0) == stock.alongTangent;
                if (along != (through.to() > through.from())) path = reverse(path);
                var kept = new ArrayList<Point>();
                kept.add(origin);
                for (var pin : stock.pins.stream().skip(1).toList()) {
                    if (!offsets(path, pin).isEmpty()) {
                        kept.add(pin);
                        continue;
                    }
                    var extended = snap.extend(path, pin, false);
                    if (extended.isEmpty()) {
                        if (snap.gates.stream()
                                .anyMatch(
                                        g ->
                                                g.exit()
                                                        && between(
                                                                stock.path,
                                                                origin,
                                                                g.point(),
                                                                pin))) continue;
                        path = List.of();
                        break;
                    }
                    kept.add(pin);
                    path = extended;
                }
                if (!path.isEmpty()) stock.pins = List.copyOf(kept);
            }
            StockEdits.replacePath(this, stock, stock.pins, path);
        }
        for (var r : document.routes)
            if (r.adopted != null) {
                var next = propose(snap, r.adopted);
                boolean same =
                        !next.isEmpty()
                                && SurveyRails.samePath(original, r.adopted.path, snap, next)
                                && r.start() != null
                                && !r.start().pending
                                && r.end() != null
                                && !r.end().pending
                                && r.via().stream().noneMatch(v -> v.pending);
                r.adopted.pending = !same;
                if (same) {
                    r.adopted.path = List.copyOf(next);
                } else RouteEdits.cancelPreview(r);
            }
    }
}
