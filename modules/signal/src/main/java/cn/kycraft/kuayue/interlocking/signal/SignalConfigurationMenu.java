package cn.kycraft.kuayue.interlocking.signal;

import cn.kycraft.kuayue.spi.ui.ClientUiHooks;

import com.lowdragmc.lowdraglib2.gui.factory.*;
import com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu;
import com.lowdragmc.lowdraglib2.gui.ui.*;
import com.lowdragmc.lowdraglib2.math.Size;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;
import java.util.Objects;

/** Shared server-owned editing session for placed signal installations. */
public final class SignalConfigurationMenu implements PlayerUIMenuType.PlayerUIHolder {
    public static final ResourceLocation ID = ResourceLocation.parse("kuayue:signal_configuration");
    private final Player owner;
    private ResourceKey<Level> dimension;
    private BlockPos pos;
    private SignalConfigurationBehaviour installation;
    public SignalConfiguration configuration;
    public SignalConfiguration.Preset preset;
    public String number = "";
    public String message = "";
    public int indicatorMask;
    private boolean changed = true;

    private SignalConfigurationMenu(Player player) {
        owner = player;
    }

    public static void register() {
        PlayerUIMenuType.register(ID, SignalConfigurationMenu::new);
    }

    public static void open(ServerPlayer player, BlockPos pos) {
        var holder = new SignalConfigurationMenu(player);
        holder.dimension = player.level().dimension();
        holder.pos = pos.immutable();
        if (!player.level().hasChunkAt(pos)) return;
        holder.installation = holder.equipment();
        if (!holder.isStillValid(player)) return;
        player.openMenu(
                new SimpleMenuProvider(
                        (id, inv, p) ->
                                new ModularUIContainerMenu(
                                        LDMenuTypes.PLAYER_UI.get(), id, inv, holder),
                        Component.literal("信号机灯柱与灯位配置")),
                b -> b.writeResourceLocation(ID));
    }

    private SignalConfigurationBehaviour equipment() {
        if (pos == null || dimension == null || !owner.level().dimension().equals(dimension))
            return null;
        return owner.level().getBlockEntity(pos) instanceof SmartBlockEntity be
                ? be.getBehaviour(SignalConfigurationBehaviour.TYPE)
                : null;
    }

    @Override
    public boolean isStillValid(Player player) {
        if (player.level().isClientSide) return true;
        return player == owner
                && player.isAlive()
                && !player.isSpectator()
                && player.mayBuild()
                && dimension != null
                && player.level().dimension().equals(dimension)
                && pos != null
                && player.level().hasChunkAt(pos)
                && player.level().mayInteract(player, pos)
                && player.distanceToSqr(pos.getCenter()) <= 64
                && installation != null && equipment() == installation;
    }

    public void save(SignalConfiguration value) {
        save(value, number);
    }

    public void save(SignalConfiguration value, String signalNumber) {
        if (!(owner instanceof ServerPlayer p) || !isStillValid(p)) return;
        if (value.division() && installation.preset != SignalConfiguration.Preset.PASSING) return;
        if (!installation.preset.exit() && value.indicator() != SignalConfiguration.AUTO) return;
        installation.apply(value.withDivision(false), signalNumber);
        message = "已保存";
        changed = true;
    }

    public static void tick(PlayerTickEvent.Post e) {
        if (!(e.getEntity() instanceof ServerPlayer p)
                || !(p.containerMenu instanceof ModularUIContainerMenu m)
                || !(m.uiHolder instanceof SignalConfigurationMenu h)) return;
        if (!h.isStillValid(p)) {
            p.closeContainer();
            return;
        }
        var be = h.equipment();
        int mask = RouteIndicator.fitted(be.levels());
        var config = be.configuration().withDivision(be.signal() instanceof
                cn.kycraft.kuayue.interlocking.signal.passing.PassingSignal passing && passing.managed());
        if (h.changed
                || !config.equals(h.configuration)
                || !Objects.equals(be.number(), h.number)
                || mask != h.indicatorMask) {
            h.indicatorMask = mask;
            h.configuration = config;
            h.preset = be.preset;
            h.number = be.number();
            h.changed = false;
            PacketDistributor.sendToPlayer(
                    p,
                    new SignalConfigurationPackets.View(
                            m.containerId, h.configuration, h.preset, mask, h.number, h.message));
        }
    }

    @Override
    public ModularUI createUI(Player player) {
        return ClientUiHooks.create(
                this,
                player,
                () ->
                        ModularUI.of(
                                UI.of(
                                        new UIElement().layout(l -> l.width(600).height(330)),
                                        List.of(),
                                        s -> Size.of(600, 330)),
                                player));
    }
}
