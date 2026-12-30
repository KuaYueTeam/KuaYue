package cn.kycraft.kuayue.dispatch.document.client;

import cn.kycraft.lattice.content.document.DocumentCanvas;
import cn.kycraft.lattice.content.document.HandheldDocuments;
import cn.kycraft.kuayue.dispatch.document.RailwayForm;
import cn.kycraft.kuayue.dispatch.document.RailwayForms;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.ChatFormatting;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;

import java.util.List;

/** Print a form's fixed artwork, then the current stack's fields. No system font is needed in game. */
public final class RailwayFormRenderer implements HandheldDocuments.Renderer {
    private static final int INK = 0xff152d63;
    private final FormArtwork artwork;
    private final List<FormLayout.Field> fields;
    private final boolean ticket;
    private CustomData lastData;
    private CompoundTag values;

    private RailwayFormRenderer(RailwayForm form) {
        artwork = new FormArtwork(form);
        fields = new FormLayout(form).fields();
        ticket = form == RailwayForm.ROUTE_TICKET || form == RailwayForm.ROUTE_TICKET_COPY;
    }

    /** Bind all templates after the item registry is ready on the client. */
    public static void register(IEventBus bus) {
        bus.addListener(FMLClientSetupEvent.class, event -> event.enqueueWork(() -> {
            for (var form : RailwayForm.values()) {
                HandheldDocuments.register(RailwayForms.item(form), form.width, form.height,
                        new RailwayFormRenderer(form));
            }
        }));
    }

    @Override
    public void render(ItemStack stack, DocumentCanvas page) {
        page.fill(0, 0, page.width(), page.height(), artwork.color);
        for (var rule : artwork.rules)
            page.line(rule.x1(), rule.y1(), rule.x2(), rule.y2(), rule.thickness(), rule.color());
        for (var label : artwork.labels) {
            String text = label.bold() ? ChatFormatting.BOLD + label.text() : label.text();
            page.text(text, label.x() - label.width() / 2, label.y() - label.size() / 2,
                    label.width(), label.size(), label.color());
        }

        var data = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
        // CustomData is immutable. Avoid copying all 30 rows on every frame.
        if (lastData != data) {
            lastData = data;
            values = data.copyTag().getCompound("kuayue_document");
        }
        var rows = values.getList("rows", Tag.TAG_COMPOUND);
        for (var field : fields) {
            if (field.row() >= rows.size()) continue;
            var source = field.row() < 0 ? values : rows.getCompound(field.row());
            String value = source.getString(field.key());
            boolean preprinted = ticket && !field.key().equals("record") && !field.key().equals("train");
            if (preprinted && value.isBlank()) value = ticketDefault(field.key(), values);
            if (value.isBlank()) continue;
            drawField(page, field, value, preprinted ? 0xff171714 : INK);
        }
    }

    private static String ticketDefault(String key, CompoundTag values) {
        String from = values.getString("from");
        return switch (key) {
            case "from", "station" -> from.isBlank() ? "延安" : from;
            case "to" -> "延安北";
            case "number" -> "123456";
            default -> "";
        };
    }

    private static void drawField(DocumentCanvas page, FormLayout.Field field, String value, int color) {
        // Bound work for externally supplied item data. Tall boxes use vertical writing or wrapped lines.
        String text = value.substring(0, Math.min(1024, value.length())).replace('§', ' ');
        int lines = field.h() < 48 ? 1 : field.h() / 20;
        if (lines == 1) {
            page.text(text, field.x(), field.y(), field.w(), field.h(), color);
            return;
        }
        int count = text.codePointCount(0, text.length());
        int length = Math.max(Math.max(1, field.w() / 21), Math.ceilDiv(count, lines));
        int lineCount = Math.ceilDiv(count, length);
        int y = field.y() + (field.h() - lineCount * 20) / 2;
        for (int i = 0; i < count; i += length) {
            int first = text.offsetByCodePoints(0, i);
            int last = text.offsetByCodePoints(first, Math.min(length, count - i));
            page.text(text.substring(first, last), field.x(), y, field.w(), 19, color);
            y += 20;
        }
    }
}
