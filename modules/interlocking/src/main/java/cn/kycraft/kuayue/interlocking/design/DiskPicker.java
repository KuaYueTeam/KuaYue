package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.storage.VolumeFile;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.*;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.network.chat.Component;

import static cn.kycraft.kuayue.interlocking.design.DesignApplication.Operation.*;

import java.util.*;
import java.util.function.*;

/** One browser per request. The directory selection remains visible while choosing a file. */
final class DiskPicker {
    private static final String TEMPLATE = ".combo.nbt";

    private final InterlockingWorkbench ui;
    private final DesignApplication.Operation op;
    private final SelectorDialog dialog;
    private final List<String> index;
    private final Consumer<VolumeFile> accept;
    private final ScrollerView folders = new ScrollerView(), entries = new ScrollerView();
    private final Button create = new Button(), save = new Button();
    private final TextField name;
    private final String suffix;
    private final Map<VolumeFile,Button> rows = new HashMap<>();
    private VolumeFile directory;
    private boolean all;

    DiskPicker(InterlockingWorkbench ui, DesignApplication.Operation op, String title, List<String> index,
               String initial, Consumer<VolumeFile> accept) {
        this.ui = ui;
        this.op = op;
        this.index = new ArrayList<>(index);
        this.accept = accept;
        suffix = initial == null ? "" : suffix(op);
        dialog = new SelectorDialog(title + (initial == null ? "" : " · " + suffix));
        name = initial == null ? null : new TextField().setText(stem(initial, suffix), false);
    }

    private static String suffix(DesignApplication.Operation op) {
        return op == EXPORT_TEMPLATE ? TEMPLATE : DesignApplication.suffix(op);
    }

    static String stem(String name, String suffix) {
        if (name.endsWith(suffix)) return name.substring(0, name.length() - suffix.length());
        if (suffix.equals(TEMPLATE) && name.endsWith(".nbt")) return name.substring(0, name.length() - 4);
        return name;
    }

    static List<VolumeFile> directories(List<String> index, boolean output) {
        var folders = new LinkedHashSet<VolumeFile>();
        for (String id : index) {
            var entry = VolumeFile.parse(id);
            if (!entry.folder()) folders.add(entry.parent());
            else if (output) folders.add(entry);
        }
        return folders.stream().sorted(Comparator.comparing(VolumeFile::label)).toList();
    }

    static List<VolumeFile> files(List<String> index, VolumeFile folder) {
        return index.stream().map(VolumeFile::parse).filter(f -> !f.folder() && f.parent().equals(folder))
                .sorted(Comparator.comparing(VolumeFile::path)).toList();
    }

    // The index contains paths only. Unmarked .nbt files remain accessible via the all-files filter.
    static boolean template(VolumeFile file) {
        return file.path().endsWith(TEMPLATE) || TemplateLibrary.inLibrary(file.path());
    }

    static void open(UIElement root, String title, List<String> index, Consumer<VolumeFile> accept) {
        new DiskPicker(null, null, title, index, null, accept).show(root);
    }

    void show(UIElement root) {
        dialog.overlay.layout(l -> l.widthPercent(96).maxWidth(416));
        dialog.addContent(new UIElement().layout(l -> l.widthPercent(100).height(136)
                .flexDirection(FlexDirection.ROW).gapAll(5)).addChildren(
                folders.layout(l -> l.width(154).heightPercent(100)),
                entries.layout(l -> l.flex(1).minWidth(0).heightPercent(100))));
        if (name != null) {
            dialog.addContent(name.layout(l -> l.widthPercent(100).height(18)));
            dialog.addButton(create.setText("新建文件夹", false).setOnClick(e -> newDirectory()).setActive(false));
            dialog.addButton(save.setText("保存", false).setOnClick(e -> ui.attempt(this::save)).setActive(false));
        } else if (op == OPEN || op == IMPORT_TEMPLATE) {
            var type = op == OPEN ? "工程" : "组合模板";
            var any = "所有 NBT";
            var filter = dialog.<String>selector();
            all = op == IMPORT_TEMPLATE && index.stream().map(VolumeFile::parse)
                    .noneMatch(f -> !f.folder() && template(f));
            filter.setCandidates(List.of(type, any)).setSelected(all ? any : type, false)
                    .setOnValueChanged(value -> {
                        all = any.equals(value);
                        displayFiles();
                        dialog.focus();
                    });
            dialog.addButton(filter.layout(l -> l.width(82).height(15)));
        }
        dialog.addButton(new Button().setText("取消", false).setOnClick(e -> dialog.close()));
        var dirs = directories(index, name != null);
        if (dirs.isEmpty()) {
            folders.addScrollViewChild(new Label().setText(Component.literal(name == null ? "没有可选文件" : "没有可用磁盘")));
        } else dirs.forEach(this::addDirectory);
        dialog.show(root);
    }

    private void addDirectory(VolumeFile folder) {
        var row = WorkbenchWidgets.control(folder.label(), false, () -> select(folder));
        rows.put(folder, row);
        folders.addScrollViewChild(row.layout(l -> l.widthPercent(100).height(18).flexShrink(0)));
    }

    private void select(VolumeFile folder) {
        if (directory != null) WorkbenchWidgets.style(rows.get(directory), false);
        directory = folder;
        WorkbenchWidgets.style(rows.get(folder), true);
        create.setActive(true);
        save.setActive(true);
        displayFiles();
    }

    private void displayFiles() {
        entries.clearAllScrollViewChildren();
        entries.verticalScroller.setValue(0f);
        if (directory == null) return;
        boolean empty = true;
        for (var file : files(index, directory)) {
            if (name != null && !file.path().endsWith(suffix)) continue;
            if (name == null && !all && (op == OPEN && template(file) || op == IMPORT_TEMPLATE && !template(file))) continue;
            String leaf = VolumeFile.leaf(file.path());
            var row = WorkbenchWidgets.control(leaf, false, () -> {
                if (name == null) choose(file);
                else name.setText(stem(leaf, suffix), false);
            });
            entries.addScrollViewChild(row.layout(l -> l.widthPercent(100).height(18).flexShrink(0)));
            empty = false;
        }
        if (empty && name == null) entries.addScrollViewChild(new Label().setText(Component.literal("没有可选文件")));
    }

    private void newDirectory() {
        var parent = directory;
        if (parent == null) return;
        ui.prompt("文件夹名称", "", input -> {
            var folder = parent.child(input, "/");
            if (!index.contains(folder.token())) {
                index.add(folder.token());
                addDirectory(folder);
            }
            select(folder);
            folders.verticalScroller.setValue(1f);
        });
    }

    private void save() {
        if (directory == null) return;
        var file = directory.child(stem(name.getValue().strip(), suffix), suffix);
        if (index.contains(file.token()))
            ui.confirm("覆盖已有文件 " + file.label() + "？", "覆盖", () -> choose(file));
        else choose(file);
    }

    private void choose(VolumeFile file) {
        dialog.close();
        accept.accept(file);
    }
}
