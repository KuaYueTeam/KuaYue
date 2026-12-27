package cn.kycraft.kuayue.time;

import cn.kycraft.kuayue.storage.RailwayNbt;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.minecraft.world.level.Level;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.*;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

@EventBusSubscriber(modid = "kuayue")
public final class RailwayTimeSync {
    private static final DateTimeFormatter STAMP =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.S", Locale.ROOT);
    private static final DateTimeFormatter ELAPSED =
            DateTimeFormatter.ofPattern("HH:mm:ss.S", Locale.ROOT);
    private static volatile Anchor anchor;
    private static long clientTick = Long.MIN_VALUE;
    private static long remoteTime = Long.MIN_VALUE;

    // Overworld gameTime is itself saved. Persist only the offset, including manual corrections.
    private static final class Anchor extends SavedData {
        private long offset;

        Anchor(long offset) {
            this.offset = offset;
        }

        static Anchor initial(ServerLevel level) {
            long now =
                    RailwayClock.initialTime(LocalDate.now(RailwayClock.ZONE), level.getDayTime());
            var anchor = new Anchor(RailwayClock.offset(level.getGameTime(), now));
            anchor.setDirty();
            return anchor;
        }

        void rebase(long tick, long time) {
            offset = RailwayClock.offset(tick, time);
            setDirty();
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            RailwayNbt.stamp(tag);
            tag.putLong("mcDayOffset", offset);
            return tag;
        }
    }

    @SubscribeEvent
    public static void commands(RegisterCommandsEvent event) {
        var calibrate = Commands.literal("calibrate").executes(ctx -> calibrate(ctx.getSource()));
        var clock =
                Commands.literal("clock")
                        .requires(source -> source.hasPermission(2))
                        .then(calibrate);
        event.getDispatcher().register(Commands.literal("kuayue").then(clock));
    }

    private static int calibrate(CommandSourceStack source) {
        var saved = anchor;
        if (saved == null) {
            source.sendFailure(Component.literal("铁路钟尚未启动"));
            return 0;
        }
        // The last client stamp can still refer to the preceding tick. Sample both clocks
        // from the overworld now, including when invoked from another dimension.
        var world = source.getServer().overworld();
        long tick = world.getGameTime();
        long before = RailwayClock.at(saved.offset, tick);
        long after = RailwayClock.calibratedTime(before, world.getDayTime());
        String from = STAMP.format(RailwayClock.dateTime(before));
        if (before == after) {
            source.sendSuccess(() -> Component.literal("铁路钟已对准主世界时间  " + from), false);
            return 1;
        }

        // Keep the planned times and actual reports intact. This is not a simulation step.
        saved.rebase(tick, after);
        broadcast(after);
        String to = STAMP.format(RailwayClock.dateTime(after));
        String direction = after < before ? "回拨" : "推进";
        String amount =
                ELAPSED.format(LocalTime.ofNanoOfDay(Math.abs(after - before) * 1_000_000L));
        source.sendSuccess(
                () ->
                        Component.literal(
                                "铁路钟已校准  " + from + " → " + to + "  " + direction + " " + amount),
                true);
        return 1;
    }

    // The overworld's saved-data storage is available here, before spawn chunks and
    // KuaYue's world services are loaded. Both dedicated and integrated servers use it.
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void load(LevelEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level) || level.dimension() != Level.OVERWORLD)
            return;
        anchor =
                level.getDataStorage()
                        .computeIfAbsent(
                                new SavedData.Factory<>(
                                        () -> Anchor.initial(level),
                                        (tag, registries) -> {
                                            RailwayNbt.check(tag);
                                            return tag.contains("mcDayOffset")
                                                        ? new Anchor(tag.getLong("mcDayOffset"))
                                                        : Anchor.initial(level);
                                        }),
                                "kuayue_railway_clock");
        resetClient();
        RailwayClock.publish(RailwayClock.at(anchor.offset, level.getGameTime()));
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void start(ServerStartingEvent event) {
        if (anchor == null || !RailwayClock.ready())
            throw new IllegalStateException("铁路钟尚未初始化，无法启动世界");
    }

    @SubscribeEvent
    public static void stop(ServerStoppedEvent event) {
        anchor = null;
        resetClient();
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        if (anchor == null) return;
        long tick = event.getServer().overworld().getGameTime();
        long now = RailwayClock.at(anchor.offset, tick);
        if (tick % 100 == 0) broadcast(now);
        else RailwayClock.publish(now);
    }

    private static void broadcast(long now) {
        RailwayClock.publish(now);
        PacketDistributor.sendToAllPlayers(new Stamp(now));
    }

    @SubscribeEvent
    public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        var saved = anchor;
        if (saved != null && event.getEntity() instanceof ServerPlayer player) {
            long now = RailwayClock.at(saved.offset, player.server.overworld().getGameTime());
            RailwayClock.publish(now);
            PacketDistributor.sendToPlayer(player, new Stamp(now));
        }
    }

    static void applyRemoteStamp(long millis, long localTick) {
        if (anchor != null) return;
        remoteTime = millis;
        clientTick = localTick;
        RailwayClock.publish(millis);
    }

    static void advanceClient(long gameTick) {
        if (anchor != null || remoteTime == Long.MIN_VALUE) return;
        // Never interpret the server's tick origin as a client tick. A level replacement
        // or vanilla time-correction packet can also change the local tick abruptly.
        if (clientTick != Long.MIN_VALUE && gameTick >= clientTick && gameTick - clientTick <= 100)
            remoteTime = RailwayClock.at(remoteTime, gameTick - clientTick);
        clientTick = gameTick;
        RailwayClock.publish(remoteTime);
    }

    static void resetClient() {
        remoteTime = clientTick = Long.MIN_VALUE;
        if (anchor == null) RailwayClock.publish(Long.MIN_VALUE);
    }

    private record Stamp(long millis) implements CustomPacketPayload {
        static final Type<Stamp> TYPE = new Type<>(ResourceLocation.parse("kuayue:railway_time"));

        public Type<Stamp> type() {
            return TYPE;
        }
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1")
                .playToClient(
                        Stamp.TYPE,
                        StreamCodec.of(
                                (b, s) -> b.writeLong(s.millis()),
                                b -> new Stamp(b.readLong())),
                        (s, ctx) -> applyRemoteStamp(s.millis(), ctx.player().level().getGameTime()));
    }
}
