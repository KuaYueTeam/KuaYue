package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.storage.VolumeFile;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.*;
import net.minecraft.network.chat.Component;

import java.util.*;
import java.util.function.*;

/** One directory choice followed by a file choice or a save dialog. */
final class DiskPicker {
    private DiskPicker() {}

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

    private static void choose(UIElement root, String title, List<VolumeFile> items,
                               Function<VolumeFile,String> label, Consumer<VolumeFile> action,
                               Runnable back) {
        var dialog = new SelectorDialog(title);
        dialog.overlay.layout(l -> l.width(282));
        var rows = new ScrollerView();
        rows.layout(l -> l.widthPercent(100).height(128));
        for (var item : items) {
            var text = label.apply(item);
            var button = new Button().setText(text, false).setOnClick(e -> {
                dialog.close();
                action.accept(item);
            });
            button.textStyle(s -> s.adaptiveWidth(false)
                    .textWrap(com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap.HOVER_ROLL));
            button.text.layout(l -> l.flex(1).minWidth(0));
            rows.addScrollViewChild(button.layout(l -> l.widthPercent(100).height(18).flexShrink(0)));
        }
        if (items.isEmpty()) rows.addScrollViewChild(new Label().setText(Component.literal("没有可选文件")));
        dialog.addContent(rows);
        if (back != null) dialog.addButton(new Button().setText("上一步",false).setOnClick(e -> {
            dialog.close();
            back.run();
        }));
        dialog.addButton(new Button().setText("取消",false).setOnClick(e -> dialog.close()));
        dialog.show(root);
    }

    static void open(UIElement root, String title, List<String> index, Consumer<VolumeFile> action) {
        choose(root, title + " · 选择文件夹", directories(index,false), VolumeFile::label,
                dir -> choose(root, title + " · " + dir.label(), files(index, dir), f -> VolumeFile.leaf(f.path()),
                        action, () -> open(root,title,index,action)), null);
    }

    static void save(DesignLayout ui, String title, List<String> index, String initial, String suffix,
                     Consumer<VolumeFile> action) {
        choose(ui.root, title + " · 选择文件夹", directories(index,true), VolumeFile::label,
                dir -> output(ui,title,index,dir,initial,suffix,action), null);
    }

    private static void output(DesignLayout ui, String title, List<String> index, VolumeFile folder,
                               String initial, String suffix, Consumer<VolumeFile> action) {
        var dialog = new SelectorDialog(title);
        dialog.overlay.layout(l -> l.width(282));
        dialog.addContent(new Label().setText(Component.literal(folder.label())));
        var field = new TextField().setText(initial,false);
        dialog.addContent(field.layout(l -> l.widthPercent(100).height(18)));
        dialog.addButton(new Button().setText("上一步",false).setOnClick(e -> {
            dialog.close();
            save(ui, title, index, field.getValue(), suffix, action);
        }));
        dialog.addButton(new Button().setText("新建文件夹",false).setOnClick(e -> {
            dialog.close();
            ui.prompt("文件夹名称","", n -> output(ui,title,index,folder.child(n,"/"),
                    field.getValue(),suffix,action));
        }));
        dialog.addButton(new Button().setText("保存",false).setOnClick(e -> ui.attempt(() -> {
            var selected = folder.child(field.getValue().strip(),suffix);
            dialog.close();
            if (index.contains(selected.token()))
                ui.confirm("覆盖已有文件 " + selected.label() + "？", "覆盖", () -> action.accept(selected));
            else action.accept(selected);
        })));
        dialog.addButton(new Button().setText("取消",false).setOnClick(e -> dialog.close()));
        dialog.show(ui.root);
    }
}
