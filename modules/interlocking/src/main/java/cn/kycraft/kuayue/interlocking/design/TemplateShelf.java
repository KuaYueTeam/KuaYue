package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.TreeIcons.*;

import cn.kycraft.kuayue.interlocking.design.CombinationTemplate.Pack;

import com.lowdragmc.lowdraglib2.editor.resource.*;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.*;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.*;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.*;

import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;

import java.util.*;
import java.util.function.*;

/** Workspace owns selection, double-click, hit testing and dragging. The server owns storage. */
final class TemplateShelf extends ResourceProviderContainer<Pack> {
    private static final class Templates extends Resource<Pack> {
        Templates() {
            setDefaultUIWidth(86);
        }

        public String getName() {
            return "kuayue_combination";
        }

        public IGuiTexture getIcon() {
            return texture("library");
        }

        public Tag serializeResource(Pack pack, HolderLookup.Provider lookups) {
            return new ByteArrayTag(TemplateLibrary.encode(pack.checked()));
        }

        public Pack deserializeResource(Tag tag, HolderLookup.Provider lookups) {
            return TemplateLibrary.decode(((ByteArrayTag) tag).getAsByteArray(), Pack.class)
                    .checked();
        }

        @Override
        protected ResourceInstance<Pack> createResourceInstance() {
            return new ResourceInstance<>(this) {
                @Override
                protected void loadResource() {}

                @Override
                protected void saveResource() {}
            };
        }
    }

    private final Consumer<Pack> preview;
    private final BiConsumer<UIEvent, Pack> context;

    TemplateShelf(Consumer<Pack> preview, Consumer<Pack> open, BiConsumer<UIEvent, Pack> context) {
        super(new BuiltinResourceProvider<>("kuayue", new Templates().getResourceInstance()));
        this.preview = preview;
        this.context = context;
        this.nameSupplier = key -> resourceProvider.getResource(key).main().name;
        this.canEdit = key -> true;
        this.onEdit = (container, key) -> open.accept(resourceProvider.getResource(key));
        this.uiSupplier = key -> thumbnail(resourceProvider.getResource(key));
        scrollerView.style(s -> s.backgroundTexture(new ColorRectTexture(0xff252a33)));
    }

    void show(List<Pack> packs, String chosen) {
        var provider = (BuiltinResourceProvider<Pack>) resourceProvider;
        provider.getContents().clear();
        provider.getResourceInstance().clearCache();
        for (var pack : packs) provider.addResource(pack.root(), pack);
        reloadResourceContainer();
        selectResource(provider.createSubPath(chosen));
        if (packs.isEmpty())
            scrollerView.addScrollViewChild(
                    new Label()
                            .setText(Component.literal("暂无模板").withColor(0x9caaba))
                            .layout(l -> l.paddingAll(8)));
    }

    private UIElement thumbnail(Pack pack) {
        var t = pack.main();
        var header =
                new UIElement()
                        .layout(l -> l.widthPercent(100).gapAll(4).paddingAll(4).height(45))
                        .style(s -> s.backgroundTexture(new ColorRectTexture(0xff343e4f)));
        var row =
                new UIElement()
                        .layout(
                                l ->
                                        l.flexDirection(FlexDirection.ROW)
                                                .height(16)
                                                .gapAll(3)
                                                .alignItems(AlignItems.CENTER));
        row.addChildren(
                icon(texture("template"), 16),
                new Label()
                        .setText(Component.literal(t.id).withColor(0xb4dffd))
                        .textStyle(s -> s.textWrap(TextWrap.HOVER_ROLL))
                        .layout(l -> l.flex(1))
                        .setOverflowVisible(false));
        var roles =
                new UIElement()
                        .layout(l -> l.flexDirection(FlexDirection.ROW).gapAll(3).height(16));
        if (t.roles.isEmpty()) roles.addChild(icon(texture("combination"), 16));
        t.roles.values().stream()
                .limit(4)
                .forEach(r -> roles.addChild(icon(texture(r.kind().name()), 16)));
        header.addChildren(row, roles);
        return header;
    }

    @Override
    protected UIElement createResourceUI(IResourcePath key) {
        var tile = super.createResourceUI(key);
        var pack = resourceProvider.getResource(key);
        var t = pack.main();
        tile.layout(l -> l.height(63).gapAll(0).marginAll(3))
                .style(
                        s ->
                                s.backgroundTexture(new ColorRectTexture(0xff424b5a))
                                        .tooltips(
                                                Component.literal(
                                                        t.name
                                                                + " · "
                                                                + t.category
                                                                + " · "
                                                                + t.roles.size()
                                                                + " 个角色"
                                                                + (t.description.isBlank()
                                                                        ? ""
                                                                        : "\n" + t.description))));
        tile.getChildren()
                .getFirst()
                .layout(l -> l.height(45).widthPercent(100).setAspectRatioAuto());
        tile.getChildren().get(1).removeSelf();
        tile.addChild(
                new Label()
                        .setText(Component.literal(t.name))
                        .textStyle(
                                s ->
                                        s.textAlignHorizontal(Horizontal.CENTER)
                                                .textWrap(TextWrap.HOVER_ROLL))
                        .layout(l -> l.widthPercent(100).height(16).paddingTop(3))
                        .setOverflowVisible(false));
        tile.addEventListener(
                UIEvents.MOUSE_DOWN,
                e -> {
                    if (e.button == 1) context.accept(e, pack);
                });
        tile.addEventListener(
                UIEvents.CLICK,
                e -> {
                    if (e.button == 0) preview.accept(pack);
                });
        return tile;
    }
}
