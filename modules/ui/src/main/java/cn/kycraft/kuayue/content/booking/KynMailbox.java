package cn.kycraft.kuayue.content.booking;

import cn.kycraft.kuayue.time.RailwayClock;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

import java.nio.file.Files;
import java.util.UUID;
import java.util.WeakHashMap;

final class KynMailbox extends SavedData {
    private static final int CAPACITY = 64;
    private static final Factory<KynMailbox> FACTORY = new Factory<>(KynMailbox::new, KynMailbox::load);
    private static final WeakHashMap<ServerPlayer, Long> LAST_SEND = new WeakHashMap<>();
    private final CompoundTag mailboxes = new CompoundTag();

    static void register() {
        NeoForge.EVENT_BUS.addListener(KynMailbox::login);
    }

    private static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) mailbox(player).remember(player);
    }

    private static KynMailbox mailbox(ServerPlayer player) {
        return player.server.overworld().getDataStorage().computeIfAbsent(FACTORY, "kuayue_kyn_mail");
    }

    private static KynMailbox load(CompoundTag tag, HolderLookup.Provider registries) {
        var result = new KynMailbox();
        result.mailboxes.merge(tag.getCompound("mailboxes"));
        return result;
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.put("mailboxes", mailboxes.copy());
        return tag;
    }

    private CompoundTag user(UUID id) {
        String key = id.toString();
        if (!mailboxes.contains(key)) mailboxes.put(key, new CompoundTag());
        return mailboxes.getCompound(key);
    }

    private ListTag folder(UUID id, String name) {
        var user = user(id);
        if (!user.contains(name, Tag.TAG_LIST)) user.put(name, new ListTag());
        return user.getList(name, Tag.TAG_COMPOUND);
    }

    private void remember(ServerPlayer player) {
        var user = user(player.getUUID());
        String name = player.getGameProfile().getName();
        if (!name.equals(user.getString("name"))) {
            user.putString("name", name);
            setDirty();
        }
    }

    static CompoundTag handle(ServerPlayer player, KynNetwork.MailRequest request) {
        var mailbox = mailbox(player);
        mailbox.remember(player);
        var reply = new CompoundTag();
        switch (request.action()) {
            case "send" -> reply.putString("send", mailbox.send(player, request));
            case "read" -> {
                for (Tag item : mailbox.folder(player.getUUID(), "inbox")) {
                    var message = (CompoundTag) item;
                    if (message.getString("id").equals(request.target()) && !message.getBoolean("read")) {
                        message.putBoolean("read", true);
                        mailbox.setDirty();
                        break;
                    }
                }
            }
            default -> {}
        }
        reply.put("inbox", mailbox.folder(player.getUUID(), "inbox").copy());
        reply.put("sent", mailbox.folder(player.getUUID(), "sent").copy());
        return reply;
    }

    private String send(ServerPlayer player, KynNetwork.MailRequest request) {
        String name = OutlinkAddress.playerName(request.target());
        String subject = request.subject().replaceAll("\\p{Cntrl}", "").strip();
        String body = request.body().replace("\r\n", "\n").replace('\r', '\n')
                .replaceAll("[\\p{Cntrl}&&[^\\n]]", "").strip();
        if (name == null) return "收件人格式应为 玩家名@outlink.ky。";
        if (subject.isEmpty() || body.isEmpty()) return "请填写主题和正文。";
        long now = System.nanoTime();
        Long last = LAST_SEND.get(player);
        if (last != null && now - last < 2_000_000_000L) return "发送太快，请稍后重试。";
        LAST_SEND.put(player, now);

        var online = player.server.getPlayerList().getPlayerByName(name);
        UUID recipient = online == null ? offlineRecipient(player, name) : online.getUUID();
        if (recipient == null) return "找不到来过该服务器的玩家。";
        ListTag inbox = folder(recipient, "inbox");
        if (inbox.size() >= CAPACITY) {
            int oldestRead = 0;
            while (oldestRead < inbox.size() && !inbox.getCompound(oldestRead).getBoolean("read")) oldestRead++;
            if (oldestRead == inbox.size()) return "收件人有太多未读邮件，暂时无法投递。";
            inbox.remove(oldestRead);
        }
        var mail = new CompoundTag();
        mail.putString("id", UUID.randomUUID().toString());
        mail.putString("from", player.getGameProfile().getName());
        mail.putString("to", name);
        mail.putString("subject", subject);
        mail.putString("body", body);
        mail.putLong("time", RailwayClock.millis());
        inbox.add(mail);

        ListTag sent = folder(player.getUUID(), "sent");
        if (sent.size() >= CAPACITY) sent.removeFirst();
        var copy = mail.copy();
        copy.putBoolean("read", true);
        sent.add(copy);
        setDirty();
        return "";
    }

    private UUID offlineRecipient(ServerPlayer sender, String name) {
        var cache = sender.server.getProfileCache();
        if (cache != null) {
            var profile = cache.get(name);
            if (profile.isPresent()) {
                UUID id = profile.get().getId();
                if (mailboxes.contains(id.toString()) || Files.isRegularFile(sender.server
                        .getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(id + ".dat"))) return id;
            }
        }
        UUID match = null;
        for (String key : mailboxes.getAllKeys()) {
            if (!name.equalsIgnoreCase(mailboxes.getCompound(key).getString("name"))) continue;
            if (match != null) return null;
            match = UUID.fromString(key);
        }
        return match;
    }
}
