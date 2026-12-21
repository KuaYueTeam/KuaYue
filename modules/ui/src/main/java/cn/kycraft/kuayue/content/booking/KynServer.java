package cn.kycraft.kuayue.content.booking;

import cn.kycraft.kuayue.time.RailwayClock;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.mojang.authlib.GameProfile;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.UserBanListEntry;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

public final class KynServer {
    private static final ResourceKey<net.minecraft.world.damagesource.DamageType> TRAIN_DAMAGE =
            ResourceKey.create(Registries.DAMAGE_TYPE, ResourceLocation.fromNamespaceAndPath("create", "run_over"));
    private static final SavedData.Factory<Archive> FACTORY = new SavedData.Factory<>(Archive::new, Archive::load);

    private KynServer() {}

    static void register() {
        NeoForge.EVENT_BUS.addListener(KynServer::tick);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, KynServer::death);
        NeoForge.EVENT_BUS.addListener(KynServer::respawn);
    }

    private static Archive archive(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, "kuayue_kyn");
    }

    private static void tick(ServerTickEvent.Post event) {
        var server = event.getServer();
        if (server.getTickCount() % 100 != 0 || server.getPlayerList().getPlayerCount() == 0) return;
        var archive = archive(server);
        archive.publishOddity(RailwayClock.millis());
        var stations = new HashSet<UUID>();
        for (var graph : Create.RAILWAYS.trackNetworks.values()) {
            for (var station : graph.getPoints(EdgePointType.STATION)) {
                if (stations.add(station.getId()) && archive.stations != null && !archive.stations.contains(station.getId())) {
                    archive.news(KynFeed.Kind.STATION, station.name);
                }
            }
        }
        archive.stations = stations;
        var waiting = new HashSet<UUID>();
        archive.lastStations.keySet().retainAll(Create.RAILWAYS.trains.keySet());
        for (var train : Create.RAILWAYS.trains.values()) {
            archive.observeArrival(train);
            if (train.navigation.waitingForSignal != null && train.navigation.ticksWaitingForSignal >= 1200) {
                waiting.add(train.id);
                if (!archive.waiting.contains(train.id)) archive.news(KynFeed.Kind.TRAFFIC, train.name.getString());
            }
        }
        archive.waiting = waiting;
    }

    private static void death(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var players = player.server.getPlayerList();
        if (players.isOp(player.getGameProfile())) {
            var archive = archive(player.server);
            archive.updateMemorial(archive.mourning.death(player.getUUID(), player.getGameProfile().getName(),
                    RailwayClock.millis(), obituaryIncident(event.getSource())));
        } else if (event.getSource().is(TRAIN_DAMAGE)) archive(player.server).news(KynFeed.Kind.RUN_OVER, "");
    }

    private static String obituaryIncident(net.minecraft.world.damagesource.DamageSource source) {
        if (source.is(TRAIN_DAMAGE)) return "遭遇列车撞击";
        if (source.getEntity() instanceof net.minecraft.world.entity.monster.Creeper
                && source.is(net.minecraft.tags.DamageTypeTags.IS_EXPLOSION)) return "遭遇苦力怕爆炸";
        if (source.is(net.minecraft.tags.DamageTypeTags.IS_EXPLOSION)) return "在爆炸中受伤";
        return source.typeHolder().unwrapKey().map(key -> switch (key.location().toString()) {
            case "minecraft:fall" -> "从高处坠落";
            case "minecraft:drown" -> "不幸溺水";
            case "minecraft:lava" -> "不慎落入岩浆";
            case "minecraft:in_fire", "minecraft:on_fire" -> "遭遇火情";
            case "minecraft:out_of_world" -> "坠入虚空";
            case "minecraft:mob_attack", "minecraft:mob_attack_no_aggro" -> "遭遇生物袭击";
            default -> "";
        }).orElse("");
    }

    private static void respawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.isEndConquered() || !(event.getEntity() instanceof ServerPlayer player)) return;
        var archive = archive(player.server);
        var followUp = archive.mourning.respawn(player.getUUID(), RailwayClock.millis());
        if (followUp != null) archive.updateMemorial(followUp);
    }

    public static void collision(ServerLevel level, Train train) {
        if (!train.derailed) archive(level.getServer()).news(KynFeed.Kind.COLLISION, train.name.getString());
    }

    public static void operatorChange(MinecraftServer server, GameProfile player, boolean added) {
        recordModeration(server, player, RailwayClock.millis(),
                new KynModeration(added ? KynModeration.Action.GRANT : KynModeration.Action.REVOKE, false, "", "", 0));
    }

    public static void playerBanned(MinecraftServer server, GameProfile player, boolean admin, UserBanListEntry record) {
        var expiry = record.getExpires();
        recordModeration(server, player, record.getCreated().getTime(), new KynModeration(KynModeration.Action.BAN,
                admin, record.getSource(), record.getReason(), expiry == null ? 0 : expiry.getTime()));
    }

    public static void playerKicked(CommandSourceStack source, GameProfile player, boolean admin, Component reason) {
        String text = reason.getContents() instanceof TranslatableContents translated
                && "multiplayer.disconnect.kicked".equals(translated.getKey()) ? "" : reason.getString();
        recordModeration(source.getServer(), player, RailwayClock.millis(),
                new KynModeration(KynModeration.Action.KICK, admin, source.getTextName(), text, 0));
    }

    private static void recordModeration(MinecraftServer server, GameProfile player, long time, KynModeration record) {
        if (server.overworld() == null) return;
        var archive = archive(server);
        String name = player.getName();
        archive.add(archive.news, new KynFeed.Entry(UUID.randomUUID().toString(), record.kind(),
                name == null || name.isBlank() ? "未知玩家" : KynFeed.clean(name, 32), time, player.getId(), 0, "", record));
    }

    static CompoundTag request(ServerPlayer player, String message) {
        return request(player, message, false);
    }

    static CompoundTag request(ServerPlayer player, String message, boolean board) {
        var archive = archive(player.server);
        var snapshot = new CompoundTag();
        long now = System.currentTimeMillis();
        var author = player.getUUID();
        archive.lastRequest.entrySet().removeIf(entry -> now - entry.getValue() >= 1_000);
        if (message.isEmpty() && archive.lastRequest.containsKey(author)) return null;
        archive.lastRequest.put(author, now);
        if (!message.isEmpty()) {
            String text = KynFeed.clean(message, board ? 120 : 105);
            snapshot.putBoolean("postReceipt", board);
            archive.lastPost.entrySet().removeIf(entry -> now - entry.getValue() >= 20_000);
            if (text.isBlank()) snapshot.putString("status", board ? "请输入帖子内容。" : "请输入广告内容。");
            else if (archive.lastPost.containsKey(author)) snapshot.putString("status", "请间隔 20 秒再发布。");
            else {
                archive.lastPost.put(author, now);
                archive.add(board ? archive.posts : archive.ads, new KynFeed.Entry(
                        board ? KynFeed.Kind.POST : KynFeed.Kind.AD, player.getGameProfile().getName() + "  " + text));
                snapshot.putBoolean("published", true);
                snapshot.putString("status", board ? "帖子已发布。" : "广告已发布。");
            }
        }
        KynFeed.write(snapshot, "news", archive.news);
        KynFeed.write(snapshot, "ads", archive.ads);
        KynFeed.write(snapshot, "posts", archive.posts);
        KynFeed.write(snapshot, "mourning", archive.mourning.active(RailwayClock.millis()));
        return snapshot;
    }

    private static final class Archive extends SavedData {
        private final List<KynFeed.Entry> news = new ArrayList<>();
        private final List<KynFeed.Entry> ads = new ArrayList<>();
        private final List<KynFeed.Entry> posts = new ArrayList<>();
        private final KynMourning mourning = new KynMourning();
        private final Map<UUID, Long> lastPost = new HashMap<>();
        private final Map<UUID, Long> lastRequest = new HashMap<>();
        private final Map<UUID, Station> lastStations = new HashMap<>();
        private final LinkedHashSet<String> routes = new LinkedHashSet<>();
        private Set<UUID> stations;
        private Set<UUID> waiting = Set.of();
        private long nextOddityAt;
        private String lastOddity = "";

        static Archive load(CompoundTag tag, HolderLookup.Provider registries) {
            var archive = new Archive();
            archive.news.addAll(KynFeed.read(tag, "news"));
            archive.ads.addAll(KynFeed.read(tag, "ads"));
            archive.posts.addAll(KynFeed.read(tag, "posts"));
            archive.mourning.load(tag);
            archive.nextOddityAt = tag.getLong("nextOddityAt");
            archive.lastOddity = tag.getString("lastOddity");
            for (Tag entry : tag.getList("routes", Tag.TAG_STRING)) {
                if (archive.routes.size() == 1024) break;
                String route = entry.getAsString();
                if (route.matches("[a-f0-9-]{36}/[a-f0-9-]{36}")) archive.routes.add(route);
            }
            return archive;
        }

        @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            KynFeed.write(tag, "news", news);
            KynFeed.write(tag, "ads", ads);
            KynFeed.write(tag, "posts", posts);
            mourning.save(tag);
            tag.putLong("nextOddityAt", nextOddityAt);
            tag.putString("lastOddity", lastOddity);
            var knownRoutes = new ListTag();
            routes.forEach(route -> knownRoutes.add(StringTag.valueOf(route)));
            tag.put("routes", knownRoutes);
            return tag;
        }

        private record Station(UUID id, String name) {}

        void publishOddity(long now) {
            var random = ThreadLocalRandom.current();
            if (nextOddityAt == 0) {
                nextOddityAt = now + random.nextLong(45_000, 90_001);
                setDirty();
            } else if (now >= nextOddityAt) {
                lastOddity = KynOddity.next(lastOddity).name();
                nextOddityAt = now + random.nextLong(240_000, 540_001);
                news(KynFeed.Kind.ODDITY, lastOddity);
            }
        }

        void observeArrival(Train train) {
            var station = train.getCurrentStation();
            if (station == null) return;
            var current = new Station(station.getId(), station.name);
            var previous = lastStations.put(train.id, current);
            if (previous == null || previous.id().equals(current.id())) return;
            String route = previous.id().compareTo(current.id()) < 0
                    ? previous.id() + "/" + current.id() : current.id() + "/" + previous.id();
            if (!routes.add(route)) return;
            if (routes.size() > 1024) routes.removeFirst();
            news(KynFeed.Kind.ROUTE, previous.name() + " → " + current.name());
        }

        void news(KynFeed.Kind category, String detail) {
            add(news, new KynFeed.Entry(category, detail));
        }

        void updateMemorial(KynFeed.Entry entry) {
            String followUp = KynMourning.followUpId(entry.id());
            if (entry.kind() == KynFeed.Kind.RECOVERY) {
                // Follow-ups have a separate address, while the original obituary remains readable.
                news.removeIf(item -> item.id().equals(followUp));
                add(news, new KynFeed.Entry(followUp, entry.kind(), entry.text(), entry.time(), entry.subject(), entry.deaths()));
            } else {
                news.removeIf(item -> item.id().equals(entry.id()) || item.id().equals(followUp));
                add(news, entry);
            }
        }

        void add(List<KynFeed.Entry> list, KynFeed.Entry entry) {
            list.addFirst(entry);
            if (list.size() > KynFeed.LIMIT) list.removeLast();
            setDirty();
        }
    }
}
