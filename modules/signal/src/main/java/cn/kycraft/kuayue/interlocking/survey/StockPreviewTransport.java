package cn.kycraft.kuayue.interlocking.survey;

import cn.kycraft.lattice.core.saved.ExternalNbtView;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;

/** NBT transport adapter; survey editing and rendering only see StockPreview. */
final class StockPreviewTransport {
    static final ExternalNbtView<StockPreview> VIEW =
            new ExternalNbtView<>(
                    ResourceLocation.parse("kuayue:stock_survey"),
                    (tag, registry) -> SurveyDocumentCodec.preview(tag));

    static void send(ServerPlayer player, int menu, UUID id, StockPreview view) {
        VIEW.send(player, menu, id, view == null ? null : SurveyDocumentCodec.preview(view));
    }
}
