package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.dispatch.DmisDiagram;
import cn.kycraft.kuayue.storage.RailwayNbt;

import cn.kycraft.kuayue.interlocking.design.CbiScreenLayout.BlockWidget;
import cn.kycraft.kuayue.interlocking.design.CbiScreenLayout.ButtonWidget;
import cn.kycraft.kuayue.interlocking.design.CbiScreenLayout.Point2D;
import cn.kycraft.kuayue.interlocking.design.CbiScreenLayout.PointWidget;
import cn.kycraft.kuayue.interlocking.design.CbiScreenLayout.ScreenPage;
import cn.kycraft.kuayue.interlocking.design.CbiScreenLayout.SectionWidget;
import cn.kycraft.kuayue.interlocking.design.CbiScreenLayout.TrackEnd;
import cn.kycraft.kuayue.interlocking.design.CbiScreenLayout.SignalWidget;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.Role;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.StandardPortId;
import cn.kycraft.kuayue.storage.WorkVolume;
import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration;


import net.minecraft.nbt.CompoundTag;

import java.io.IOException;
import java.util.*;

/** Versioned binary NBT codec and VFS storage helper for {@link CbiScreenLayout}. */
public final class CbiScreenCodec {

    public static final String FORMAT_ID = "kuayue:cbi-screen";

    private CbiScreenCodec() {}

    record SectionData(
            String widgetId,
            String area,
            String sectionId,
            String label,
            List<Point2D> polyline,
            boolean visible, TrackEnd start, TrackEnd end) {
        static SectionData from(SectionWidget w) {
            return new SectionData(
                    w.widgetId(), w.area(), w.sectionId(), w.label(), w.polyline(), w.visible(), w.start(), w.end());
        }

        SectionWidget toModel() {
            return new SectionWidget(widgetId, area, sectionId, label, polyline, visible, start, end);
        }
    }

    record PointData(
            String widgetId,
            String area,
            String forkId,
            String label,
            double x,
            double y,
            double dx,
            double dy,
            List<String> groupForks,
            boolean visible) {
        static PointData from(PointWidget w) {
            return new PointData(
                    w.widgetId(),
                    w.area(),
                    w.forkId(),
                    w.label(),
                    w.x(),
                    w.y(),
                    w.dx(),
                    w.dy(),
                    List.copyOf(w.groupForks()),
                    w.visible());
        }

        PointWidget toModel() {
            return new PointWidget(
                    widgetId,
                    area,
                    forkId,
                    label,
                    x,
                    y,
                    dx,
                    dy,
                    groupForks == null ? Set.of() : new LinkedHashSet<>(groupForks),
                    visible);
        }
    }

    record SignalData(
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
            List<String> roles,
            boolean visible, SignalConfiguration installation) {
        static SignalData from(SignalWidget w) {
            return new SignalData(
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
                    w.roles().stream().map(Role::name).toList(),
                    w.visible(), w.installation());
        }

        SignalWidget toModel() {
            var parsedRoles =
                    roles == null
                            ? List.<Role>of()
                            : roles.stream().map(Role::valueOf).toList();
            return new SignalWidget(
                    widgetId,
                    area,
                    signalId,
                    label,
                    x,
                    y,
                    dx,
                    dy,
                    entry,
                    exit,
                    shunting,
                    parsedRoles,
                    visible, installation);
        }
    }

    record ButtonData(
            String widgetId,
            String label,
            String port,
            double x,
            double y,
            boolean maintained,
            boolean requiresSealConfirm,
            boolean prefixCapable,
            boolean visible) {
        static ButtonData from(ButtonWidget w) {
            return new ButtonData(
                    w.widgetId(),
                    w.label(),
                    w.port().encode(),
                    w.x(),
                    w.y(),
                    w.maintained(),
                    w.requiresSealConfirm(),
                    w.prefixCapable(),
                    w.visible());
        }

        ButtonWidget toModel() {
            return new ButtonWidget(
                    widgetId,
                    label,
                    StandardPortId.decode(port),
                    x,
                    y,
                    maintained,
                    requiresSealConfirm,
                    prefixCapable,
                    visible);
        }
    }

    record BlockData(
            String widgetId,
            String area,
            String gateId,
            String label,
            double x,
            double y,
            List<String> roles,
            boolean visible) {
        static BlockData from(BlockWidget w) {
            return new BlockData(
                    w.widgetId(),
                    w.area(),
                    w.gateId(),
                    w.label(),
                    w.x(),
                    w.y(),
                    w.roles().stream().map(Role::name).toList(),
                    w.visible());
        }

        BlockWidget toModel() {
            var parsedRoles =
                    roles == null
                            ? List.<Role>of()
                            : roles.stream().map(Role::valueOf).toList();
            return new BlockWidget(
                    widgetId, area, gateId, label, x, y, parsedRoles, visible);
        }
    }

    record PageData(
            String pageId,
            String title,
            int canvasWidth,
            int canvasHeight,
            List<SectionData> sections,
            List<PointData> points,
            List<SignalData> signals,
            List<ButtonData> buttons,
            List<BlockData> blocks, DmisDiagram diagram) {
        static PageData from(ScreenPage p) {
            return new PageData(
                    p.pageId(),
                    p.title(),
                    p.canvasWidth(),
                    p.canvasHeight(),
                    p.sections().stream().map(SectionData::from).toList(),
                    p.points().stream().map(PointData::from).toList(),
                    p.signals().stream().map(SignalData::from).toList(),
                    p.buttons().stream().map(ButtonData::from).toList(),
                    p.blocks().stream().map(BlockData::from).toList(),p.diagram());
        }

        ScreenPage toModel() {
            return new ScreenPage(
                    pageId,
                    title,
                    canvasWidth,
                    canvasHeight,
                    sections == null ? List.of() : sections.stream().map(SectionData::toModel).toList(),
                    points == null ? List.of() : points.stream().map(PointData::toModel).toList(),
                    signals == null ? List.of() : signals.stream().map(SignalData::toModel).toList(),
                    buttons == null ? List.of() : buttons.stream().map(ButtonData::toModel).toList(),
                    blocks == null ? List.of() : blocks.stream().map(BlockData::toModel).toList(), diagram);
        }
    }

    record ScreenData(
            String format,
            @com.google.gson.annotations.SerializedName("SchemaVersion") int version,
            String title,
            List<String> managedAreas,
            Boolean readOnly,
            List<PageData> pages,
            Map<String, String> metadata) {
        static ScreenData from(CbiScreenLayout layout) {
            Objects.requireNonNull(layout, "layout");
            if (layout.version() != CbiScreenLayout.FORMAT_VERSION)
                throw new IllegalArgumentException("不支持的画面版本 " + layout.version());
            layout.controlPorts();
            return new ScreenData(
                    FORMAT_ID,
                    CbiScreenLayout.FORMAT_VERSION,
                    layout.title(),
                    List.copyOf(layout.managedAreas()),
                    layout.readOnly(),
                    layout.pages().stream().map(PageData::from).toList(),
                    new LinkedHashMap<>(layout.metadata()));
        }

        CbiScreenLayout toModel() {
            if (!FORMAT_ID.equals(format) || version != CbiScreenLayout.FORMAT_VERSION) {
                throw new IllegalArgumentException(
                        "Unsupported CBI screen format/version: " + format + " v" + version);
            }
            if (readOnly == null) throw new IllegalArgumentException("画面缺少只读标志");
            var result = new CbiScreenLayout(
                    version,
                    title,
                    managedAreas == null ? Set.of() : new LinkedHashSet<>(managedAreas),
                    readOnly,
                    pages == null ? List.of() : pages.stream().map(PageData::toModel).toList(),
                    metadata == null ? Map.of() : metadata);
            result.controlPorts();
            return result;
        }
    }

    public static byte[] encode(CbiScreenLayout layout) {
        return RailwayNbt.write(encodeNbt(layout));
    }

    public static CbiScreenLayout decode(byte[] bytes) {
        return decodeNbt(RailwayNbt.read(bytes));
    }

    public static CompoundTag encodeNbt(CbiScreenLayout layout) {
        var root = RailwayNbt.fields(ScreenData.from(layout));
        RailwayNbt.stamp(root, CbiScreenLayout.FORMAT_VERSION);
        return root;
    }

    public static CbiScreenLayout decodeNbt(CompoundTag tag) {
        if (!RailwayNbt.isVersion(tag, CbiScreenLayout.FORMAT_VERSION))
            throw new IllegalArgumentException("CBI 画面版本或字段类型不符，请在联锁设计台重新导出画面");
        return RailwayNbt.model(tag, ScreenData.class).toModel();
    }

    public static String path(String name) {
        if (name == null
                || name.isBlank()
                || name.length() > 55
                || !name.matches("[\\p{L}\\p{N}_（）() ·-]+")
                || !name.equals(name.strip())) {
            throw new IllegalArgumentException("画面名仅使用文字、数字、空格、括号和连接符");
        }
        return CbiScreenLayout.VFS_DIR + "/" + name + CbiScreenLayout.FILE_EXT;
    }

    public static void writeToVolume(WorkVolume volume, String fileName, CbiScreenLayout layout)
            throws IOException {
        Objects.requireNonNull(volume, "volume");
        volume.write(path(fileName), encode(layout));
    }

    public static CbiScreenLayout readFromVolume(WorkVolume volume, String fileName)
            throws IOException {
        Objects.requireNonNull(volume, "volume");
        return decode(volume.read(path(fileName)));
    }

    public static List<String> listVolume(WorkVolume volume) throws IOException {
        Objects.requireNonNull(volume, "volume");
        String ext = CbiScreenLayout.FILE_EXT;
        return volume.listMeta(CbiScreenLayout.VFS_DIR).stream()
                .map(e -> e.name())
                .filter(s -> s.endsWith(ext))
                .map(s -> s.substring(0, s.length() - ext.length()))
                .toList();
    }
}
