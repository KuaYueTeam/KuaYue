package cn.kycraft.kuayue.signage.handler;

import cn.kycraft.kuayue.signage.data.CarriageTypeSignData;
import cn.kycraft.kuayue.signage.data.LaqueredBoardData;
import cn.kycraft.kuayue.signage.data.PanelColorPalette;
import cn.kycraft.kuayue.signage.data.SimpleSignData;
import cn.kycraft.kuayue.signage.init.SignageRegistries;
import cn.kycraft.kuayue.signage.menu.CarriageTypeSignMenu;
import cn.kycraft.kuayue.signage.menu.LaqueredBoardMenu;
import cn.kycraft.kuayue.signage.menu.SimpleSignMenu;
import cn.kycraft.kuayue.spi.signage.HostDescription;
import cn.kycraft.kuayue.spi.signage.HostSnapshot;
import cn.kycraft.kuayue.spi.signage.SignageDocument;
import cn.kycraft.kuayue.spi.signage.SignageInteractionHandler;
import cn.kycraft.kuayue.spi.signage.SignageTypes;
import cn.kycraft.kuayue.spi.signage.SignageUseContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * {@link SignageInteractionHandler} registered in {@code :modules:core} to handle signage tools
 * (laquered board, colored brush, sticker) and open the corresponding editor screen for any
 * {@link cn.kycraft.kuayue.spi.signage.SignageHost}.
 */
public final class SignagePanelHandler implements SignageInteractionHandler {

    @Override
    public ItemInteractionResult handleUse(SignageUseContext context) {
        ItemStack stack = context.stack();
        HostDescription description = context.host().describe();
        HostSnapshot snapshot = context.host().read();
        @Nullable SignageDocument currentDoc = snapshot.document();
        @Nullable ResourceLocation currentType = currentDoc != null ? currentDoc.typeId() : null;

        Item laqueredBoard = BuiltInRegistries.ITEM.get(SignageRegistries.LAQUERED_BOARD_ITEM_ID);
        Item coloredBrush = BuiltInRegistries.ITEM.get(SignageRegistries.COLORED_BRUSH_ITEM_ID);
        Item sticker = BuiltInRegistries.ITEM.get(SignageRegistries.STICKER_ITEM_ID);

        boolean holdingLaqueredBoard = laqueredBoard != Items.AIR && stack.is(laqueredBoard);
        boolean holdingBrush = coloredBrush != Items.AIR && stack.is(coloredBrush);
        boolean holdingSticker = sticker != Items.AIR && stack.is(sticker);

        // 1. Laquered board: laquered_board_item on host supporting LAQUERED_BOARD, or brush on existing LAQUERED_BOARD
        if ((holdingLaqueredBoard || (holdingBrush && SignageTypes.LAQUERED_BOARD.equals(currentType)))
                && description.supports(SignageTypes.LAQUERED_BOARD)) {
            return openEditor(context, snapshot, SignageTypes.LAQUERED_BOARD);
        }

        // 2. Carriage type sign: colored brush on host supporting CARRIAGE_TYPE
        if (holdingBrush && description.supports(SignageTypes.CARRIAGE_TYPE)) {
            return openEditor(context, snapshot, SignageTypes.CARRIAGE_TYPE);
        }

        // 3. Speed sign: colored brush or existing SPEED_SIGN on host supporting SPEED_SIGN
        if ((holdingBrush || SignageTypes.SPEED_SIGN.equals(currentType))
                && description.supports(SignageTypes.SPEED_SIGN)) {
            return openEditor(context, snapshot, SignageTypes.SPEED_SIGN);
        }

        // 4. Carriage number sticker: sticker on host supporting CARRIAGE_NUMBER
        if (holdingSticker && description.supports(SignageTypes.CARRIAGE_NUMBER)) {
            return openEditor(context, snapshot, SignageTypes.CARRIAGE_NUMBER);
        }

        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    public static CompoundTag createDefaultData(ResourceLocation typeId, @Nullable BlockState state) {
        if (SignageTypes.LAQUERED_BOARD.equals(typeId)) {
            LaqueredBoardData data = LaqueredBoardData.createDefault();
            if (state != null) {
                data.setColor(PanelColorPalette.resolve(state).color());
            }
            return data.toTag();
        }
        if (SignageTypes.CARRIAGE_TYPE.equals(typeId)) {
            CarriageTypeSignData data = CarriageTypeSignData.createDefault();
            if (state != null) {
                PanelColorPalette.SeriesDefaults defaults = PanelColorPalette.resolve(state);
                data.setColor(defaults.color());
                data.setField(3, defaults.modelCode());
            }
            return data.toTag();
        }
        if (SignageTypes.SPEED_SIGN.equals(typeId)) {
            return SimpleSignData.createDefaultSpeed().toTag();
        }
        if (SignageTypes.CARRIAGE_NUMBER.equals(typeId)) {
            return SimpleSignData.createDefaultNum().toTag();
        }
        return new CompoundTag();
    }

    public static boolean isValidData(ResourceLocation typeId, CompoundTag data) {
        if (SignageTypes.LAQUERED_BOARD.equals(typeId)) {
            return LaqueredBoardData.isValidTag(data);
        }
        if (SignageTypes.CARRIAGE_TYPE.equals(typeId)) {
            return CarriageTypeSignData.isValidTag(data);
        }
        if (SignageTypes.SPEED_SIGN.equals(typeId) || SignageTypes.CARRIAGE_NUMBER.equals(typeId)) {
            return SimpleSignData.isValidTag(data);
        }
        return false;
    }

    private ItemInteractionResult openEditor(
            SignageUseContext context,
            HostSnapshot snapshot,
            ResourceLocation targetType
    ) {
        if (context.level().isClientSide) {
            return ItemInteractionResult.SUCCESS;
        }
        if (!(context.player() instanceof ServerPlayer serverPlayer)) {
            return ItemInteractionResult.CONSUME;
        }

        SignageDocument currentDoc = snapshot.document();
        CompoundTag initialData = (currentDoc != null && targetType.equals(currentDoc.typeId()) && !currentDoc.data().isEmpty())
                ? currentDoc.data()
                : createDefaultData(targetType, context.state());
        BlockPos pos = context.pos();
        long revision = snapshot.revision();

        MenuProvider provider = createMenuProvider(pos, targetType, revision, initialData);
        if (provider == null) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }

        serverPlayer.openMenu(provider, buf -> {
            buf.writeBlockPos(pos);
            buf.writeVarLong(revision);
            if (SignageTypes.SPEED_SIGN.equals(targetType) || SignageTypes.CARRIAGE_NUMBER.equals(targetType)) {
                buf.writeResourceLocation(targetType);
            }
            buf.writeNbt(initialData);
        });
        return ItemInteractionResult.CONSUME;
    }

    @Nullable
    private static MenuProvider createMenuProvider(
            BlockPos pos,
            ResourceLocation typeId,
            long revision,
            CompoundTag initialData
    ) {
        if (SignageTypes.LAQUERED_BOARD.equals(typeId)) {
            return new SimpleMenuProvider(
                    (id, inv, p) -> new LaqueredBoardMenu(id, inv, pos, revision, initialData),
                    Component.translatable("screen.kuayue.laquered_board.title")
            );
        }
        if (SignageTypes.CARRIAGE_TYPE.equals(typeId)) {
            return new SimpleMenuProvider(
                    (id, inv, p) -> new CarriageTypeSignMenu(id, inv, pos, revision, initialData),
                    Component.translatable("screen.kuayue.carriage_type.title")
            );
        }
        if (SignageTypes.SPEED_SIGN.equals(typeId)) {
            return new SimpleMenuProvider(
                    (id, inv, p) -> new SimpleSignMenu(id, inv, pos, revision, typeId, initialData),
                    Component.translatable("screen.kuayue.speed_sign.title")
            );
        }
        if (SignageTypes.CARRIAGE_NUMBER.equals(typeId)) {
            return new SimpleMenuProvider(
                    (id, inv, p) -> new SimpleSignMenu(id, inv, pos, revision, typeId, initialData),
                    Component.translatable("screen.kuayue.carriage_no.title")
            );
        }
        return null;
    }
}
