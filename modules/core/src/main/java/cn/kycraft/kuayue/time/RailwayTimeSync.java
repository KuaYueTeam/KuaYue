package cn.kycraft.kuayue.time;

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
import net.neoforged.bus.api.SubscribeEvent;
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
    private static volatile Long remoteOffset;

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
        broadcast(saved.offset, after);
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

    @SubscribeEvent
    public static void start(ServerStartedEvent event) {
        var level = event.getServer().overworld();
        anchor =
                level.getDataStorage()
                        .computeIfAbsent(
                                new SavedData.Factory<>(
                                        () -> Anchor.initial(level),
                                        (tag, registries) ->
                                                tag.contains("mcDayOffset")
                                                        ? new Anchor(tag.getLong("mcDayOffset"))
                                                        : Anchor.initial(level)),
                                "kuayue_railway_clock");
        remoteOffset = null;
        RailwayClock.publish(RailwayClock.at(anchor.offset, level.getGameTime()));
    }

    @SubscribeEvent
    public static void stop(ServerStoppedEvent event) {
        anchor = null;
        remoteOffset = null;
        RailwayClock.publish(Long.MIN_VALUE);
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        if (anchor == null) return;
        RailwayClock.publish(
                RailwayClock.at(anchor.offset, event.getServer().overworld().getGameTime()));
    }

    private static void broadcast(long offset, long now) {
        RailwayClock.publish(now);
        PacketDistributor.sendToAllPlayers(new Stamp(offset, now));
    }

    @SubscribeEvent
    public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        var saved = anchor;
        if (saved != null && event.getEntity() instanceof ServerPlayer player) {
            long now = RailwayClock.at(saved.offset, player.server.overworld().getGameTime());
            RailwayClock.publish(now);
            PacketDistributor.sendToPlayer(player, new Stamp(saved.offset, now));
        }
    }

    static void applyRemoteStamp(long offset, long millis) {
        // An integrated client already shares the server clock. A remote
        // client must also accept a deliberate small backward correction.
        if (anchor == null) {
            remoteOffset = offset;
            RailwayClock.publish(millis);
        }
    }

    static void advanceClient(long gameTick) {
        var offset = remoteOffset;
        if (anchor == null && offset != null)
            RailwayClock.publish(RailwayClock.at(offset, gameTick));
    }

    static void resetClient() {
        remoteOffset = null;
        if (anchor == null) RailwayClock.publish(Long.MIN_VALUE);
    }

    private record Stamp(long offset, long millis) implements CustomPacketPayload {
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
                                (b, s) -> {
                                    b.writeLong(s.offset());
                                    b.writeLong(s.millis());
                                },
                                b -> new Stamp(b.readLong(), b.readLong())),
                        (s, ctx) -> applyRemoteStamp(s.offset(), s.millis()));
    }
}
