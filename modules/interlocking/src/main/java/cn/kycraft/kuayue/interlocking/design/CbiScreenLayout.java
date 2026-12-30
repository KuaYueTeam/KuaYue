package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.dispatch.DmisDiagram;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.BlockPort;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.PointPort;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.PortBindingDescriptor;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.Role;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.SectionPort;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.SignalPort;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.StandardPortId;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.ZonePort;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.AreaKind;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind;
import cn.kycraft.kuayue.interlocking.plan.SwitchZones;
import cn.kycraft.kuayue.interlocking.survey.SurveyDocument;
import cn.kycraft.kuayue.interlocking.survey.SurveyRails;
import cn.kycraft.kuayue.storage.WorkVolume;
import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration;

import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.util.*;

/**
 * Independent CBI workstation screen layout model.
 *
 * <p>Generated purely from {@link SurveyDocument} + {@link InterlockingPlan} + {@link SwitchZones}
 * without touching {@code Td5Layout}, {@code Station6502}, or any 6502 project state. Every
 * operational anchor uses an atomic {@link StandardPortId}, while {@code widgetId} stays local to
 * the screen layout.
 */
public final class CbiScreenLayout {
    public static final int FORMAT_VERSION = 2;
    public static final String VFS_DIR = "cbi_screens";
    public static final String FILE_EXT = ".cbi_screen";
    public static final int DEFAULT_CANVAS_WIDTH = 1200;
    public static final int DEFAULT_CANVAS_HEIGHT = 640;

    public record Point2D(double x, double y) {}

    /** Surveyed exit requirements in physical blade order, independent of the interlocking's choice of normal. */
    public record TrackEnd(boolean joint, Map<String, Boolean> reverse) {
        public TrackEnd {
            reverse = reverse == null ? Map.of() : Map.copyOf(reverse);
        }
    }

    public record SectionWidget(
            String widgetId,
            String area,
            String sectionId,
            String label,
            List<Point2D> polyline,
            boolean visible,
            TrackEnd start,
            TrackEnd end) {
        public SectionWidget(String widgetId, String area, String sectionId, String label,
                List<Point2D> polyline, boolean visible) {
            this(widgetId, area, sectionId, label, polyline, visible, null, null);
        }

        public SectionWidget {
            Objects.requireNonNull(widgetId, "widgetId");
            Objects.requireNonNull(area, "area");
            Objects.requireNonNull(sectionId, "sectionId");
            label = label == null ? sectionId : label;
            polyline = polyline == null ? List.of() : List.copyOf(polyline);
        }

        public SectionPort sgaPort() {
            return new SectionPort(area, sectionId, Role.SGA);
        }
    }

    public record PointWidget(
            String widgetId,
            String area,
            String forkId,
            String label,
            double x,
            double y,
            double dx,
            double dy,
            Set<String> groupForks,
            boolean visible) {
        public PointWidget {
            Objects.requireNonNull(widgetId, "widgetId");
            Objects.requireNonNull(area, "area");
            Objects.requireNonNull(forkId, "forkId");
            label = label == null ? forkId : label;
            groupForks = StandardPorts.sortedSet(groupForks);
        }

        public PointPort caPort() {
            return new PointPort(area, forkId, Role.CA);
        }

        public PointPort lockPort() {
            return new PointPort(area, forkId, Role.SINGLE_LOCK);
        }
    }

    public record SignalWidget(
            String widgetId,
            String area,
            String signalId,
            String label,
            double x,
            double y,
            double dx,
            double dy,
            boolean entry,
            boolean exit,
            boolean shunting,
            List<Role> roles,
            boolean visible, SignalConfiguration installation) {
        public SignalWidget(String widgetId, String area, String signalId, String label,
                double x, double y, double dx, double dy, boolean entry, boolean exit,
                boolean shunting, List<Role> roles, boolean visible) {
            this(widgetId,area,signalId,label,x,y,dx,dy,entry,exit,shunting,roles,visible,null);
        }
        public SignalWidget {
            Objects.requireNonNull(widgetId, "widgetId");
            Objects.requireNonNull(area, "area");
            Objects.requireNonNull(signalId, "signalId");
            label = label == null ? signalId : label;
            roles = roles == null ? List.of() : List.copyOf(roles);
        }

        public SignalPort port(Role role) {
            return new SignalPort(area, signalId, role);
        }
    }

    public record ButtonWidget(
            String widgetId,
            String label,
            StandardPortId port,
            double x,
            double y,
            boolean maintained,
            boolean requiresSealConfirm,
            boolean prefixCapable,
            boolean visible) {
        public ButtonWidget {
            Objects.requireNonNull(widgetId, "widgetId");
            Objects.requireNonNull(port, "port");
            label = label == null ? port.role().name() : label;
        }
    }

    public record BlockWidget(
            String widgetId,
            String area,
            String gateId,
            String label,
            double x,
            double y,
            List<Role> roles,
            boolean visible) {
        public BlockWidget {
            Objects.requireNonNull(widgetId, "widgetId");
            Objects.requireNonNull(area, "area");
            Objects.requireNonNull(gateId, "gateId");
            label = label == null ? gateId : label;
            roles = roles == null ? List.of() : List.copyOf(roles);
        }

        public BlockPort port(Role role) {
            return new BlockPort(area, gateId, role);
        }
    }

    public record ScreenPage(
            String pageId,
            String title,
            int canvasWidth,
            int canvasHeight,
            List<SectionWidget> sections,
            List<PointWidget> points,
            List<SignalWidget> signals,
            List<ButtonWidget> buttons,
            List<BlockWidget> blocks, DmisDiagram diagram) {
        public ScreenPage(String pageId,String title,int canvasWidth,int canvasHeight,
                List<SectionWidget> sections,List<PointWidget> points,List<SignalWidget> signals,
                List<ButtonWidget> buttons,List<BlockWidget> blocks) {
            this(pageId,title,canvasWidth,canvasHeight,sections,points,signals,buttons,blocks,null);
        }

        public ScreenPage {
            Objects.requireNonNull(pageId, "pageId");
            title = title == null || title.isBlank() ? pageId : title;
            canvasWidth = canvasWidth > 0 ? canvasWidth : DEFAULT_CANVAS_WIDTH;
            canvasHeight = canvasHeight > 0 ? canvasHeight : DEFAULT_CANVAS_HEIGHT;
            sections = sections == null ? List.of() : List.copyOf(sections);
            points = points == null ? List.of() : List.copyOf(points);
            signals = signals == null ? List.of() : List.copyOf(signals);
            buttons = buttons == null ? List.of() : List.copyOf(buttons);
            blocks = blocks == null ? List.of() : List.copyOf(blocks);
        }

        public Set<StandardPortId> referencedPorts() {
            var result = new LinkedHashSet<StandardPortId>();
            for (var b : buttons) {
                if (b.visible()) result.add(b.port());
            }
            return Collections.unmodifiableSet(result);
        }

        public ScreenPage copy() {
            return new ScreenPage(
                    pageId, title, canvasWidth, canvasHeight, sections, points, signals, buttons,
                    blocks,diagram);
        }
    }

    private final int version;
    private final String title;
    private final Set<String> managedAreas;
    private final boolean readOnly;
    private final List<ScreenPage> pages;
    private final Map<String, String> metadata;

    public CbiScreenLayout(
            int version,
            String title,
            Set<String> managedAreas,
            boolean readOnly,
            List<ScreenPage> pages,
            Map<String, String> metadata) {
        this.version = version > 0 ? version : FORMAT_VERSION;
        this.title = title == null || title.isBlank() ? "CBI 操表画面" : title;
        this.managedAreas = StandardPorts.sortedSet(managedAreas);
        this.readOnly = readOnly;
        this.pages = pages == null ? List.of() : List.copyOf(pages);
        this.metadata =
                metadata == null || metadata.isEmpty()
                        ? Map.of()
                        : Collections.unmodifiableMap(new LinkedHashMap<>(metadata));
    }

    public int version() {
        return version;
    }

    public String title() {
        return title;
    }

    public Set<String> managedAreas() {
        return managedAreas;
    }

    public boolean readOnly() {
        return readOnly;
    }

    public List<ScreenPage> pages() {
        return pages;
    }

    public Map<String, String> metadata() {
        return metadata;
    }

    public CbiScreenLayout copy() {
        return new CbiScreenLayout(
                version,
                title,
                managedAreas,
                readOnly,
                pages.stream().map(ScreenPage::copy).toList(),
                metadata);
    }

    public CbiScreenLayout withTitle(String newTitle) {
        return new CbiScreenLayout(version, newTitle, managedAreas, readOnly, pages, metadata);
    }

    public CbiScreenLayout withReadOnly(boolean newReadOnly) {
        return new CbiScreenLayout(version, title, managedAreas, newReadOnly, pages, metadata);
    }

    public CbiScreenLayout withPages(List<ScreenPage> newPages) {
        return new CbiScreenLayout(version, title, managedAreas, readOnly, newPages, metadata);
    }

    public CbiScreenLayout moveWidget(String pageId, String widgetId, double x, double y) {
        var nextPages = new ArrayList<ScreenPage>(pages.size());
        for (var p : pages) {
            if (!p.pageId().equals(pageId)) {
                nextPages.add(p);
                continue;
            }
            var points =
                    p.points().stream()
                            .map(
                                    w ->
                                            w.widgetId().equals(widgetId)
                                                    ? new PointWidget(
                                                            w.widgetId(),
                                                            w.area(),
                                                            w.forkId(),
                                                            w.label(),
                                                            x,
                                                            y,
                                                            w.dx(),
                                                            w.dy(),
                                                            w.groupForks(),
                                                            w.visible())
                                                    : w)
                            .toList();
            var signals =
                    p.signals().stream()
                            .map(
                                    w ->
                                            w.widgetId().equals(widgetId)
                                                    ? new SignalWidget(
                                                            w.widgetId(),
                                                            w.area(),
                                                            w.signalId(),
                                                            w.label(),
                                                            x,
                                                            y,
                                                            w.dx(),
                                                            w.dy(),
                                                            w.entry(),
                                                            w.exit(),
                                                            w.shunting(),
                                                            w.roles(),
                                                            w.visible(), w.installation())
                                                    : w)
                            .toList();
            var buttons =
                    p.buttons().stream()
                            .map(
                                    w ->
                                            w.widgetId().equals(widgetId)
                                                    ? new ButtonWidget(
                                                            w.widgetId(),
                                                            w.label(),
                                                            w.port(),
                                                            x,
                                                            y,
                                                            w.maintained(),
                                                            w.requiresSealConfirm(),
                                                            w.prefixCapable(),
                                                            w.visible())
                                                    : w)
                            .toList();
            var blocks =
                    p.blocks().stream()
                            .map(
                                    w ->
                                            w.widgetId().equals(widgetId)
                                                    ? new BlockWidget(
                                                            w.widgetId(),
                                                            w.area(),
                                                            w.gateId(),
                                                            w.label(),
                                                            x,
                                                            y,
                                                            w.roles(),
                                                            w.visible())
                                                    : w)
                            .toList();
            nextPages.add(
                    new ScreenPage(
                            p.pageId(),
                            p.title(),
                            p.canvasWidth(),
                            p.canvasHeight(),
                            p.sections(),
                            points,
                            signals,
                            buttons,
                            blocks,p.diagram()));
        }
        return withPages(nextPages);
    }

    public CbiScreenLayout setWidgetVisible(String pageId, String widgetId, boolean visible) {
        var nextPages = new ArrayList<ScreenPage>(pages.size());
        for (var p : pages) {
            if (!p.pageId().equals(pageId)) {
                nextPages.add(p);
                continue;
            }
            nextPages.add(
                    new ScreenPage(
                            p.pageId(),
                            p.title(),
                            p.canvasWidth(),
                            p.canvasHeight(),
                            p.sections().stream()
                                    .map(
                                            w ->
                                                    w.widgetId().equals(widgetId)
                                                            ? new SectionWidget(
                                                                    w.widgetId(),
                                                                    w.area(),
                                                                    w.sectionId(),
                                                                    w.label(),
                                                                    w.polyline(),
                                                                    visible, w.start(), w.end())
                                                            : w)
                                    .toList(),
                            p.points().stream()
                                    .map(
                                            w ->
                                                    w.widgetId().equals(widgetId)
                                                            ? new PointWidget(
                                                                    w.widgetId(),
                                                                    w.area(),
                                                                    w.forkId(),
                                                                    w.label(),
                                                                    w.x(),
                                                                    w.y(),
                                                                    w.dx(),
                                                                    w.dy(),
                                                                    w.groupForks(),
                                                                    visible)
                                                            : w)
                                    .toList(),
                            p.signals().stream()
                                    .map(
                                            w ->
                                                    w.widgetId().equals(widgetId)
                                                            ? new SignalWidget(
                                                                    w.widgetId(),
                                                                    w.area(),
                                                                    w.signalId(),
                                                                    w.label(),
                                                                    w.x(),
                                                                    w.y(),
                                                                    w.dx(),
                                                                    w.dy(),
                                                                    w.entry(),
                                                                    w.exit(),
                                                                    w.shunting(),
                                                                    w.roles(),
                                                                    visible, w.installation())
                                                            : w)
                                    .toList(),
                            p.buttons().stream()
                                    .map(
                                            w ->
                                                    w.widgetId().equals(widgetId)
                                                            ? new ButtonWidget(
                                                                    w.widgetId(),
                                                                    w.label(),
                                                                    w.port(),
                                                                    w.x(),
                                                                    w.y(),
                                                                    w.maintained(),
                                                                    w.requiresSealConfirm(),
                                                                    w.prefixCapable(),
                                                                    visible)
                                                            : w)
                                    .toList(),
                            p.blocks().stream()
                                    .map(
                                            w ->
                                                    w.widgetId().equals(widgetId)
                                                            ? new BlockWidget(
                                                                    w.widgetId(),
                                                                    w.area(),
                                                                    w.gateId(),
                                                                    w.label(),
                                                                    w.x(),
                                                                    w.y(),
                                                                    w.roles(),
                                                                    visible)
                                                            : w)
                                    .toList(),p.diagram()));
        }
        return withPages(nextPages);
    }

    public CbiScreenLayout addButtonWidget(String pageId, ButtonWidget widget) {
        Objects.requireNonNull(widget, "widget");
        var nextPages = new ArrayList<ScreenPage>(pages.size());
        for (var p : pages) {
            if (!p.pageId().equals(pageId)) {
                nextPages.add(p);
                continue;
            }
            var buttons = new ArrayList<>(p.buttons());
            buttons.add(widget);
            nextPages.add(
                    new ScreenPage(
                            p.pageId(),
                            p.title(),
                            p.canvasWidth(),
                            p.canvasHeight(),
                            p.sections(),
                            p.points(),
                            p.signals(),
                            buttons,
                            p.blocks(),p.diagram()));
        }
        return withPages(nextPages);
    }

    public CbiScreenLayout removeWidget(String pageId, String widgetId) {
        var nextPages = new ArrayList<ScreenPage>(pages.size());
        for (var p : pages) {
            if (!p.pageId().equals(pageId)) {
                nextPages.add(p);
                continue;
            }
            nextPages.add(
                    new ScreenPage(
                            p.pageId(),
                            p.title(),
                            p.canvasWidth(),
                            p.canvasHeight(),
                            p.sections().stream()
                                    .filter(w -> !w.widgetId().equals(widgetId))
                                    .toList(),
                            p.points().stream()
                                    .filter(w -> !w.widgetId().equals(widgetId))
                                    .toList(),
                            p.signals().stream()
                                    .filter(w -> !w.widgetId().equals(widgetId))
                                    .toList(),
                            p.buttons().stream()
                                    .filter(w -> !w.widgetId().equals(widgetId))
                                    .toList(),
                            p.blocks().stream()
                                    .filter(w -> !w.widgetId().equals(widgetId))
                                    .toList(),p.diagram()));
        }
        return withPages(nextPages);
    }

    /**
     * Synchronize double-turnout pairings from the connected host's bound descriptors without
     * mutating the stored layout identity.
     */
    public CbiScreenLayout syncTurnoutGroups(Collection<PortBindingDescriptor> descriptors) {
        if (descriptors == null || descriptors.isEmpty()) return this;
        var groupsByFork = new HashMap<String, Set<String>>();
        for (var d : descriptors) {
            if (d.primaryPort() instanceof PointPort && d.memberForks().size() > 1) {
                for (String fork : d.memberForks()) {
                    groupsByFork.put(fork, d.memberForks());
                }
            }
        }
        if (groupsByFork.isEmpty()) return this;
        var nextPages = new ArrayList<ScreenPage>(pages.size());
        for (var p : pages) {
            var points =
                    p.points().stream()
                            .map(
                                    w -> {
                                        var grp = groupsByFork.get(w.forkId());
                                        return grp == null
                                                ? w
                                                : new PointWidget(
                                                        w.widgetId(),
                                                        w.area(),
                                                        w.forkId(),
                                                        w.label(),
                                                        w.x(),
                                                        w.y(),
                                                        w.dx(),
                                                        w.dy(),
                                                        grp,
                                                        w.visible());
                                    })
                            .toList();
            nextPages.add(
                    new ScreenPage(
                            p.pageId(),
                            p.title(),
                            p.canvasWidth(),
                            p.canvasHeight(),
                            p.sections(),
                            points,
                            p.signals(),
                            p.buttons(),
                            p.blocks(),p.diagram()));
        }
        return withPages(nextPages);
    }

    public Set<StandardPortId> referencedPorts() {
        var ports = new LinkedHashSet<StandardPortId>();
        for (var page : pages) ports.addAll(page.referencedPorts());
        return Collections.unmodifiableSet(ports);
    }

    // A survey marks station entrances, but cannot tell which block equipment is installed.
    // Only explicit buttons are mandatory during the screen audit. The block strip offers the
    // subset of optional local contacts advertised by this particular host.
    List<StandardPortId> controlPorts() {
        var result = new LinkedHashSet<>(referencedPorts());
        for (var page : pages) for (var sec : page.sections()) {
            if (sec.visible()) {
                result.add(new SectionPort(sec.area(), sec.sectionId(), Role.BA));
                result.add(sec.sgaPort());
            }
        }
        for (var page : pages) for (var block : page.blocks()) {
            if (block.visible()) for (var role : block.roles()) result.add(block.port(role));
        }
        return List.copyOf(result);
    }

    public static boolean isPrefixRole(Role role) {
        return role == Role.QJA || role == Role.ZRA || role == Role.ZQA || role == Role.ZDA || role == Role.ZFA;
    }

    /** Accept only same-area function and target combinations recognized by the workstation. */
    public static boolean validPair(StandardPortId prefix, StandardPortId target) {
        if (!(prefix instanceof ZonePort zone) || !zone.area().equals(target.area())) return false;
        return switch (prefix.role()) {
            case ZDA, ZFA -> target instanceof PointPort point && point.role() == Role.CA
                    && zone.forkIds().contains(point.forkId());
            case QJA -> target instanceof SectionPort && target.role() == Role.SGA;
            case ZRA -> target instanceof SignalPort;
            case ZQA -> target instanceof SignalPort;
            default -> false;
        };
    }

    /**
     * Generate a standalone CBI screen layout directly from surveyed documents. Never invokes
     * {@code Td5Layout} or {@code Station6502}.
     */
    public static CbiScreenLayout generate(List<SurveyDocument> sheets, String title) {
        return generate(sheets, Set.of(), title, false);
    }

    public static CbiScreenLayout generate(
            List<SurveyDocument> sheets, Set<String> managedAreas, String title) {
        return generate(sheets, managedAreas, title, false);
    }

    public static CbiScreenLayout generate(
            List<SurveyDocument> sheets,
            Set<String> managedAreas,
            String title,
            boolean readOnly) {
        Objects.requireNonNull(sheets, "sheets");
        var local = SurveyDocument.localDrawings(sheets);
        var selectedDocs = new ArrayList<SurveyDocument>();
        var selectedIds = new LinkedHashSet<UUID>();
        var areaFilter = StandardPorts.sortedSet(managedAreas);
        for (var doc : local) {
            if (doc.id() == null) continue;
            if (areaFilter.isEmpty() || areaFilter.contains(doc.id().toString())) {
                selectedDocs.add(doc);
                selectedIds.add(doc.id());
            }
        }
        if (selectedDocs.isEmpty()) {
            return new CbiScreenLayout(
                    FORMAT_VERSION, title, Set.of(), readOnly, List.of(), Map.of());
        }
        var plan = InterlockingPlan.build(selectedDocs, selectedIds);
        var managedStrings = new LinkedHashSet<String>();
        for (var id : selectedIds) managedStrings.add(id.toString());

        var pages = new ArrayList<ScreenPage>();
        int pageSeq = 1;
        for (var doc : selectedDocs) {
            String area = doc.id().toString();
            var page = buildAreaPage("p" + (pageSeq++), doc, plan, area);
            pages.add(page);
        }
        String layoutTitle =
                title == null || title.isBlank()
                        ? selectedDocs.getFirst().name() + " CBI 操表"
                        : title;
        return new CbiScreenLayout(
                FORMAT_VERSION,
                layoutTitle,
                managedStrings,
                readOnly,
                pages,
                Map.of("source", "survey"));
    }

    private static ScreenPage buildAreaPage(
            String pageId, SurveyDocument doc, InterlockingPlan plan, String area) {
        int canvasW = DEFAULT_CANVAS_WIDTH;
        int canvasH = DEFAULT_CANVAS_HEIGHT;
        double padX = 80.0;
        double topY = 90.0;
        double trackBottomY = 420.0;
        double zoneRowY = 485.0;
        double sectionRowY = 530.0;
        double blockRowY = 582.0;

        // Collect coordinate bounds across spans & devices in this area.
        double minX = Double.POSITIVE_INFINITY, maxX = Double.NEGATIVE_INFINITY;
        double minZ = Double.POSITIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
        for (var span : plan.spans.values()) {
            if (!area.equals(span.area())) continue;
            for (var pt : span.line()) {
                minX = Math.min(minX, pt.x);
                maxX = Math.max(maxX, pt.x);
                minZ = Math.min(minZ, pt.z);
                maxZ = Math.max(maxZ, pt.z);
            }
        }
        for (var dev : plan.devices.values()) {
            if (!area.equals(dev.area()) || dev.point() == null) continue;
            minX = Math.min(minX, dev.point().x);
            maxX = Math.max(maxX, dev.point().x);
            minZ = Math.min(minZ, dev.point().z);
            maxZ = Math.max(maxZ, dev.point().z);
        }
        if (!Double.isFinite(minX)) {
            minX = 0;
            maxX = 1;
            minZ = 0;
            maxZ = 1;
        }
        boolean xPrimary = (maxX - minX) >= (maxZ - minZ);
        double loU = xPrimary ? minX : minZ;
        double hiU = xPrimary ? maxX : maxZ;
        double loV = xPrimary ? minZ : minX;
        double hiV = xPrimary ? maxZ : maxX;
        double spanU = Math.max(1.0, hiU - loU);
        double spanV = Math.max(1.0, hiV - loV);

        java.util.function.Function<Vec3, Point2D> project =
                pt -> {
                    double u = xPrimary ? pt.x : pt.z;
                    double v = xPrimary ? pt.z : pt.x;
                    double sx = padX + (u - loU) / spanU * (canvasW - 2 * padX);
                    double sy = hiV == loV ? (topY + trackBottomY) / 2 : topY + (v - loV) / spanV * (trackBottomY - topY);
                    return new Point2D(round1(sx), round1(sy));
                };

        int widgetSeq = 1;
        var sections = new ArrayList<SectionWidget>();
        var points = new ArrayList<PointWidget>();
        var signals = new ArrayList<SignalWidget>();
        var buttons = new ArrayList<ButtonWidget>();
        var blocks = new ArrayList<BlockWidget>();

        var stockTracks = new HashSet<String>();
        for (var d : plan.devices.values()) {
            if (d.kind() == Kind.STOCK && area.equals(d.area())) {
                stockTracks.addAll(plan.members.getOrDefault(d.id(), List.of()));
            }
        }

        // Group span polylines per track section.
        var spansByTrack = new LinkedHashMap<String, List<InterlockingPlan.Span>>();
        for (var span : plan.spans.values()) {
            if (!area.equals(span.area())) continue;
            spansByTrack.computeIfAbsent(span.track(), k -> new ArrayList<>()).add(span);
        }

        // Keep the insulating joints and switch legs when projecting the survey.
        var tracks = new CbiTrackDiagram(plan, area);
        var nonStockTrackIds = new ArrayList<String>();
        for (var dev : plan.devices.values()) {
            if (dev.kind() != Kind.TRACK
                    || !area.equals(dev.area())
                    || plan.external.contains(dev.id())) continue;
            for (var line : tracks.lines(spansByTrack.getOrDefault(dev.id(), List.of()), project)) {
                sections.add(new SectionWidget(
                        pageId + ":sec:" + (widgetSeq++), area, dev.id(), dev.title(), line.path(),
                        true, line.start(), line.end()));
            }
            if (!stockTracks.contains(dev.id())) nonStockTrackIds.add(dev.id());
        }

        // Points (turnouts)
        for (var dev : plan.devices.values()) {
            if (dev.kind() != Kind.POINTS
                    || !area.equals(dev.area())
                    || plan.external.contains(dev.id())) continue;
            var pos = dev.point() == null ? new Point2D(canvasW / 2.0, 240.0) : project.apply(dev.point());
            var dirVec = plan.directions.getOrDefault(dev.id(), new Vec3(1, 0, 0));
            double dx = xPrimary ? dirVec.x : dirVec.z;
            double dy = xPrimary ? dirVec.z : dirVec.x;
            points.add(
                    new PointWidget(
                            pageId + ":pt:" + (widgetSeq++),
                            area,
                            dev.id(),
                            dev.title(),
                            pos.x(),
                            pos.y(),
                            round1(dx),
                            round1(dy),
                            Set.of(),
                            true));
            buttons.add(
                    new ButtonWidget(
                            pageId + ":btn:" + (widgetSeq++),
                            dev.title() + " CA",
                            new PointPort(area, dev.id(), Role.CA),
                            pos.x(),
                            round1(pos.y() - 16),
                            false,
                            false,
                            false,
                            true));
            buttons.add(
                    new ButtonWidget(
                            pageId + ":btn:" + (widgetSeq++),
                            dev.title() + " 单锁",
                            new PointPort(area, dev.id(), Role.SINGLE_LOCK),
                            pos.x(),
                            round1(pos.y() + 16),
                            true,
                            false,
                            false,
                            true));
        }

        // Signals & entry blocks
        int blockIdx = 0;
        for (var entry : plan.signals.entrySet()) {
            String sigId = entry.getKey();
            if (plan.external.contains(sigId)) continue;
            var dev = plan.devices.get(sigId);
            if (dev == null || !area.equals(dev.area())) continue;
            var gate = entry.getValue();
            String name = gate.number().isBlank() ? dev.title() : gate.number();
            boolean isEntry = gate.entry();
            boolean isExit = gate.kind() == SurveyRails.SignalKind.EXIT;
            boolean isShunt = gate.kind() == SurveyRails.SignalKind.SHUNT;
            var roles = new ArrayList<Role>();
            if (isEntry) {
                roles.add(Role.LA);
                roles.add(Role.YA);
            } else if (isExit) {
                roles.add(Role.LA);
                roles.add(Role.DA);
            } else if (isShunt) {
                roles.add(Role.DA);
            }
            var pos = dev.point() == null ? new Point2D(canvasW / 2.0, 200.0) : project.apply(dev.point());
            var dirVec = plan.directions.getOrDefault(sigId, new Vec3(1, 0, 0));
            double dx = xPrimary ? dirVec.x : dirVec.z;
            double dy = xPrimary ? dirVec.z : dirVec.x;
            signals.add(
                    new SignalWidget(
                            pageId + ":sig:" + (widgetSeq++),
                            area,
                            sigId,
                            name,
                            pos.x(),
                            pos.y(),
                            round1(dx),
                            round1(dy),
                            isEntry,
                            isExit,
                            isShunt,
                            roles,
                            true, gate.configuration()));
            for (int ri = 0; ri < roles.size(); ri++) {
                var role = roles.get(ri);
                buttons.add(
                        new ButtonWidget(
                                pageId + ":btn:" + (widgetSeq++),
                                name + " " + role.name(),
                                new SignalPort(area, sigId, role),
                                round1(pos.x() + (ri - (roles.size() - 1) / 2.0) * 26.0),
                                round1(pos.y() - 18),
                                false,
                                false,
                                false,
                                true));
            }
            if (isEntry) {
                double bx = round1(100.0 + blockIdx * 180.0);
                blockIdx++;
                blocks.add(
                        new BlockWidget(
                                pageId + ":blk:" + (widgetSeq++),
                                area,
                                sigId,
                                gate.withDirection(name) + " 闭塞",
                                bx,
                                blockRowY,
                                List.of(Role.BSA, Role.FUA, Role.SGA, Role.FLA, Role.YGA,
                                        Role.YGFA, Role.ZFZA, Role.JFA, Role.FFA),
                                true));
            }
        }

        // Zone / throat buttons directly from SwitchZones (no Td5Layout, no Station6502)
        if (plan.areaKinds.get(area) == AreaKind.STATION) {
            var zones = SwitchZones.decompose(plan, area, "", null);
            int zoneCount = Math.max(1, zones.size());
            double zoneSpanW = (canvasW - 160.0) / zoneCount;
            for (int zi = 0; zi < zones.size(); zi++) {
                var zone = zones.get(zi);
                double baseX = 80.0 + zi * zoneSpanW;
                var roles = new ArrayList<Role>();
                boolean hasSignals = !zone.signals().isEmpty();
                boolean hasPoints = !zone.points().isEmpty();
                boolean hasEntry =
                        zone.signals().stream()
                                .anyMatch(
                                        s -> {
                                            var g = plan.signals.get(s);
                                            return g != null && g.entry();
                                        });
                if (hasSignals) {
                    roles.add(Role.ZQA);
                    roles.add(Role.ZRA);
                    roles.add(Role.QJA);
                }
                if (hasPoints) {
                    roles.add(Role.ZDA);
                    roles.add(Role.ZFA);
                    roles.add(Role.JCA);
                    roles.add(Role.DSA);
                    roles.add(Role.TCA);
                }
                roles.add(Role.TGA);
                roles.add(Role.GDA);
                roles.add(Role.ZFDA);
                if (hasEntry) {
                    roles.add(Role.YZSA);
                }
                double step = Math.min(54.0, Math.max(36.0, (zoneSpanW - 20.0) / Math.max(1, roles.size())));
                for (int ri = 0; ri < roles.size(); ri++) {
                    var role = roles.get(ri);
                    var port = new ZonePort(area, zone.points(), role, zone.id());
                    buttons.add(
                            new ButtonWidget(
                                    pageId + ":btn:" + (widgetSeq++),
                                    zone.name() + " " + role.name(),
                                    port,
                                    round1(baseX + ri * step),
                                    zoneRowY,
                                    role.maintained(),
                                    false,
                                    isPrefixRole(role),
                                    true));
                }
            }
        }

        // Section emergency release (SGA) buttons for non-stock tracks
        if (!nonStockTrackIds.isEmpty()) {
            double step = Math.min(82.0, (canvasW - 160.0) / nonStockTrackIds.size());
            for (int si = 0; si < nonStockTrackIds.size(); si++) {
                String trackId = nonStockTrackIds.get(si);
                var dev = plan.devices.get(trackId);
                String label = (dev == null ? trackId : dev.title()) + " SGA";
                buttons.add(
                        new ButtonWidget(
                                pageId + ":btn:" + (widgetSeq++),
                                label,
                                new SectionPort(area, trackId, Role.SGA),
                                round1(80.0 + si * step),
                                sectionRowY,
                                false,
                                true,
                                false,
                                true));
            }
        }

        return new ScreenPage(
                pageId, doc.name(), canvasW, canvasH, sections, points, signals, buttons, blocks,
                StationDiagramSurvey.survey(plan,area,project,tracks).forStation(doc.stationId()));
    }

    public static void exportToVolume(WorkVolume volume, String fileName, CbiScreenLayout layout)
            throws IOException {
        CbiScreenCodec.writeToVolume(volume, fileName, layout);
    }

    private static double round1(double v) {
        return Math.round(v * 10.0) / 10.0;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof CbiScreenLayout other)) return false;
        return version == other.version
                && readOnly == other.readOnly
                && title.equals(other.title)
                && managedAreas.equals(other.managedAreas)
                && pages.equals(other.pages)
                && metadata.equals(other.metadata);
    }

    @Override
    public int hashCode() {
        return Objects.hash(version, title, managedAreas, readOnly, pages, metadata);
    }
}
