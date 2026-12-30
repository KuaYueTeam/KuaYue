package cn.kycraft.kuayue.overhead_line.client;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.overhead_line.block.support.EndWeight;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadModelBlockEntity;
import cn.kycraft.kuayue.overhead_line.block.support.WeightCell;
import cn.kycraft.kuayue.overhead_line.wire.Allwires;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineWireKind;
import com.mojang.blaze3d.vertex.PoseStack;
import com.simibubi.create.AllItems;
import com.simibubi.create.foundation.gui.RemovedGuiUtils;
import com.simibubi.create.infrastructure.config.AllConfigs;
import com.simibubi.create.infrastructure.config.CClient;
import net.createmod.catnip.gui.element.GuiGameElement;
import net.createmod.catnip.theme.Color;
import net.minecraft.ChatFormatting;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/** Read-only Create-style goggles HUD for the overhead line end weight. */
@EventBusSubscriber(modid = KuaYue.MODID, value = Dist.CLIENT)
public final class EndWeightOverlayHandler {
    public static final ResourceLocation OVERLAY_ID =
            ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "end_weight_overlay");

    public static final float AIM_SCALE = 1.35f;
    private static final String WIRE_INDENT = "    ";
    private static final String CONNECTED_INDENT = "        ";
    private static final int ICON_SIZE = 16;

    private static final float[] iconScales = {1f, 1f};
    private static int hoverTicks = 0;

    private EndWeightOverlayHandler() {}

    @SubscribeEvent
    public static void registerGuiLayers(RegisterGuiLayersEvent event) {
        event.registerAboveAll(OVERLAY_ID, EndWeightOverlayHandler::render);
    }

    /** One displayed row: contact side (0) or messenger side (1). */
    public record Row(int group, boolean connected, boolean steel, int count) {}

    private record Target(EndWeight weight, int aimedGroup) {}

    public static boolean triggers(ItemStack stack) {
        return AllItems.WRENCH.isIn(stack)
                || isHudItemId(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    /** Item ids that reveal the read-only HUD in the main hand. */
    public static boolean isHudItemId(@Nullable ResourceLocation id) {
        return isWeightUnitItem(id) || isWireItem(id);
    }

    public static boolean isWeightUnitItem(@Nullable ResourceLocation id) {
        if (id == null || !KuaYue.MODID.equals(id.getNamespace())) return false;
        return "weight_unit".equals(id.getPath()) || "weight_unit_steel".equals(id.getPath());
    }

    public static boolean isWireItem(@Nullable ResourceLocation id) {
        if (id == null || !KuaYue.MODID.equals(id.getNamespace())) return false;
        return "overhead_line_wire".equals(id.getPath()) || "electronic_wire".equals(id.getPath())
                || "steel_string".equals(id.getPath());
    }

    public static List<Row> rows(EndWeight weight) {
        return List.of(row(0, weight.groups[0]), row(1, weight.groups[1]));
    }

    public static Row row(int group, EndWeight.Group data) {
        return new Row(group, data.connected, data.steel, data.count);
    }

    public static String indent(Row row) {
        return row.connected() ? CONNECTED_INDENT : WIRE_INDENT;
    }

    public static Component rowText(Row row) {
        if (!row.connected()) {
            return Component.translatable("gui.kuayue.end_weight_overlay.disconnected")
                    .withStyle(ChatFormatting.GRAY);
        }
        return Component.translatable("gui.kuayue.end_weight_overlay.count", row.count());
    }

    public static Component line(Row row) {
        return Component.literal(indent(row)).append(rowText(row));
    }

    public static ResourceLocation wireIconId(int group) {
        return ResourceLocation.fromNamespaceAndPath(KuaYue.MODID,
                group == 0 ? "electronic_wire" : "overhead_line_wire");
    }

    public static ResourceLocation wireIconId(int group, @Nullable OverheadLineWireKind heldKind) {
        if (heldKind == OverheadLineWireKind.STEEL_STRING)
            return ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "steel_string");
        return wireIconId(group);
    }

    public static ResourceLocation weightIconId(boolean steel, int count) {
        return ResourceLocation.fromNamespaceAndPath(KuaYue.MODID,
                steel && count > 0 ? "weight_unit_steel" : "weight_unit");
    }

    /** Nearest outlet side; an ambiguous hit (for example the mount only) returns -1. */
    public static int resolveAimedGroup(Vec3 hit, Vec3 contactPoint, Vec3 messengerPoint) {
        double contact = hit.distanceToSqr(contactPoint);
        double messenger = hit.distanceToSqr(messengerPoint);
        if (!Double.isFinite(contact) || !Double.isFinite(messenger)) return -1;
        if (Math.abs(contact - messenger) <= 1.0e-3) return -1;
        return contact < messenger ? 0 : 1;
    }

    public static float aimScaleTarget(int row, int aimedGroup) {
        return aimedGroup == row ? AIM_SCALE : 1f;
    }

    public static float approachScale(float current, float target, float deltaTicks) {
        float dt = Math.max(0f, deltaTicks);
        return current + (target - current) * (1f - (float)Math.exp(-0.35 * dt));
    }

    /** Moves an origin so scaling keeps the icon center in place. */
    public static float centered(float origin, float scale, float size) {
        return origin - (scale - 1f) * size / 2f;
    }

    private static @Nullable Target findTarget(Minecraft mc, BlockHitResult hit, float partialTicks) {
        Player player = mc.player;
        Level level = mc.level;
        if (player == null || level == null) return null;
        if (hit.getType() != HitResult.Type.BLOCK) return null;
        Vec3 eye = player.getEyePosition(partialTicks);
        if (eye.distanceTo(hit.getLocation()) > player.blockInteractionRange() + 1.0) return null;
        BlockPos pos = hit.getBlockPos();
        if (!level.hasChunkAt(pos)) return null;

        WeightCell.Hit cell = WeightCell.hit(level, pos, hit.getLocation());
        OverheadModelBlockEntity be;
        int aimed;
        if (cell != null) {
            be = cell.be();
            aimed = cell.group();
        } else {
            if (!(level.getBlockEntity(pos) instanceof OverheadModelBlockEntity entity)) return null;
            be = entity;
            aimed = -1;
        }
        if (be.isRemoved() || be.weight() == null || !level.hasChunkAt(be.getBlockPos())) return null;
        EndWeight weight = be.weight();
        if (aimed < 0) {
            aimed = resolveAimedGroup(hit.getLocation(),
                    EndWeight.point(be, 0), EndWeight.point(be, 1));
        }
        return new Target(weight, aimed);
    }

    public static void render(GuiGraphics graphics, DeltaTracker deltaTracker) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || mc.player == null || mc.level == null || mc.gameMode == null
                || mc.gameMode.getPlayerMode() == GameType.SPECTATOR
                || !triggers(mc.player.getMainHandItem())) {
            reset();
            return;
        }
        float partialTicks = deltaTracker.getGameTimeDeltaPartialTick(true);
        Target target = mc.hitResult instanceof BlockHitResult hit
                ? findTarget(mc, hit, partialTicks) : null;
        if (target == null) {
            reset();
            return;
        }
        float dt = deltaTracker.getRealtimeDeltaTicks();
        hoverTicks++;
        List<Row> rows = rows(target.weight());
        float[] scale = new float[2];
        for (int i = 0; i < 2; i++) {
            scale[i] = approachScale(iconScales[i], aimScaleTarget(i, target.aimedGroup()), dt);
            iconScales[i] = scale[i];
        }

        List<Component> lines = List.of(line(rows.get(0)), line(rows.get(1)));
        OverheadLineWireKind heldWireKind = mc.player.getMainHandItem().getItem() instanceof Allwires wire
                ? wire.kind() : null;
        int width = graphics.guiWidth();
        int height = graphics.guiHeight();
        CClient cfg = AllConfigs.client();
        int maxTextWidth = 0;
        for (Component line : lines) maxTextWidth = Math.max(maxTextWidth, mc.font.width(line));
        int posX = Math.max(16,
                Math.min(width / 2 + cfg.overlayOffsetX.get(), width - maxTextWidth - 20));
        int posY = layoutOriginY(height / 2 + cfg.overlayOffsetY.get(), height, lines.size());

        float fade = Mth.clamp((hoverTicks + partialTicks) / 24f, 0f, 1f);
        boolean useCustom = cfg.overlayCustomColor.get();
        Color colorBackground = useCustom
                ? new Color(cfg.overlayBackgroundColor.get())
                : new Color(0xF0100010).scaleAlpha(0.75f);
        Color colorBorderTop = useCustom
                ? new Color(cfg.overlayBorderColorTop.get())
                : new Color(0x505000FF);
        Color colorBorderBot = useCustom
                ? new Color(cfg.overlayBorderColorBot.get())
                : new Color(0x5028007F);
        if (fade < 1f) {
            colorBackground.scaleAlpha(fade);
            colorBorderTop.scaleAlpha(fade);
            colorBorderBot.scaleAlpha(fade);
        }

        PoseStack poseStack = graphics.pose();
        poseStack.pushPose();
        RemovedGuiUtils.drawHoveringText(
                graphics,
                lines,
                posX,
                posY,
                width,
                height,
                -1,
                colorBackground.getRGB(),
                colorBorderTop.getRGB(),
                colorBorderBot.getRGB(),
                mc.font
        );
        int textStart = posX + 12 + mc.font.width(CONNECTED_INDENT);
        for (int i = 0; i < 2; i++) {
            Row row = rows.get(i);
            // Both wire icons cross the frame edge; the top one grows upward, the bottom one downward.
            float baseX = posX + 4;
            float baseY = posY - 18 + i * 16;
            float iconScale = scale[i];
            float drawY = i == 0 ? baseY - (iconScale - 1f) * ICON_SIZE : baseY;
            GuiGameElement.of(new ItemStack(BuiltInRegistries.ITEM.get(wireIconId(row.group(), heldWireKind))))
                    .scale(iconScale)
                    .at(centered(baseX, iconScale, ICON_SIZE), drawY, 450)
                    .render(graphics);
            if (row.connected()) {
                // The counterweight icon stays inline with its text row, inside the frame.
                float weightY = i == 0 ? posY - 16 : posY - 4.5f;
                GuiGameElement.of(new ItemStack(BuiltInRegistries.ITEM.get(
                                weightIconId(row.steel(), row.count()))))
                        .at(textStart - 18, weightY, 450)
                        .render(graphics);
            }
        }
        poseStack.popPose();
    }

    /** Shared on-screen anchor for the tooltip frame and its overhanging icons. */
    static int layoutOriginY(int desiredY, int screenHeight, int lineCount) {
        int tooltipHeight = 8 + (lineCount > 1 ? (lineCount - 1) * 10 + 2 : 0);
        int tooltipY = desiredY - 12;
        int minimum = 6; // top icon overhangs the tooltip frame by 6 px
        int maximum = Math.max(minimum, screenHeight - tooltipHeight - 6); // bottom icon overhang
        return Math.clamp(tooltipY, minimum, maximum) + 12;
    }

    private static void reset() {
        hoverTicks = 0;
        iconScales[0] = 1f;
        iconScales[1] = 1f;
    }
}
