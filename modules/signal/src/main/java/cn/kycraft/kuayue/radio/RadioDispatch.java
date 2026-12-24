package cn.kycraft.kuayue.radio;

import static java.nio.charset.StandardCharsets.UTF_8;

import cn.kycraft.kuayue.time.RailwayClock;

import com.google.gson.Gson;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.*;
import java.util.function.Predicate;

/**
 * Dispatch application over the data bearer. Receipt state is server-owned, outside editable plans.
 */
public final class RadioDispatch extends SavedData {
    private static final ResourceLocation DOCUMENT = ResourceLocation.parse("kuayue:cir/document");
    private static final ResourceLocation RECEIPT = ResourceLocation.parse("kuayue:cir/receipt");
    private static final Gson JSON = new Gson();

    /** A document is identified independently of its human-readable command number. */
    public record Document(
            UUID id,
            String origin,
            int channel,
            String train,
            int number,
            String title,
            String dispatcher,
            String operator,
            String engine,
            long issued,
            String body) {
        public boolean advice() {
            return number == 0;
        }
    }

    /**
     * Acknowledgements belong to the originating disk, exact order revision and receiving radio.
     */
    public record Delivery(
            UUID desk,
            UUID revision,
            UUID id,
            String origin,
            String radio,
            long received,
            String signer,
            long signed,
            String train,
            String advice,
            int channel) {
        public boolean confirmed() {
            return signed != 0;
        }
    }

    private record Signature(UUID id, String signer) {}

    static final int MAX_PER_DESK = 512;

    private final Map<UUID, Delivery> journal = new LinkedHashMap<>();
    private final Map<UUID, Map<UUID, Delivery>> byDesk = new HashMap<>();

    public static RadioDispatch get(ServerLevel level) {
        return level.getServer()
                .overworld()
                .getDataStorage()
                .computeIfAbsent(
                        new Factory<>(RadioDispatch::new, RadioDispatch::load),
                        "kuayue_radio_dispatch");
    }

    private void store(Delivery delivery) {
        var deskMap = byDesk.computeIfAbsent(delivery.desk(), k -> new LinkedHashMap<>());
        var previous = deskMap.put(delivery.revision(), delivery);
        if (previous != null && !previous.id().equals(delivery.id())) {
            journal.remove(previous.id());
        }
        journal.put(delivery.id(), delivery);
        trimDesk(deskMap);
    }

    private void trimDesk(Map<UUID, Delivery> deskMap) {
        if (deskMap.size() <= MAX_PER_DESK) return;
        evictMatching(deskMap, d -> d.advice() != null && !d.advice().isEmpty());
        if (deskMap.size() <= MAX_PER_DESK) return;
        evictMatching(deskMap, Delivery::confirmed);
        if (deskMap.size() <= MAX_PER_DESK) return;
        evictMatching(deskMap, d -> true);
    }

    private void evictMatching(Map<UUID, Delivery> deskMap, Predicate<Delivery> filter) {
        var it = deskMap.entrySet().iterator();
        while (deskMap.size() > MAX_PER_DESK && it.hasNext()) {
            var entry = it.next().getValue();
            if (filter.test(entry)) {
                it.remove();
                journal.remove(entry.id());
            }
        }
    }

    public Collection<Delivery> history(UUID disk) {
        return Collections.unmodifiableCollection(byDesk.getOrDefault(disk, Map.of()).values());
    }

    /** Deliver synchronously. Never queue a failed send for a later user of the train number. */
    public Delivery issue(
            GsmNetwork.Port port,
            UUID desk,
            UUID revision,
            String train,
            int number,
            String title,
            String dispatcher,
            String operator,
            String engine,
            String body) {
        if (desk == null
                || revision == null
                || number < 1
                || number > 999999
                || body.isBlank()
                || body.length() > 2048
                || title.isBlank()
                || title.length() > 64
                || dispatcher.length() > 32
                || engine.length() > 24)
            throw new IllegalArgumentException("请核对命令、发令人和机车号，正文限 2048 字");
        if (FunctionalNumbers.train(train, 1).isEmpty())
            throw new IllegalArgumentException("无法编码车次功能号，请核对车次");
        if (!engine.isEmpty() && FunctionalNumbers.engine(engine).isEmpty())
            throw new IllegalArgumentException("请填写 8 位机车号或留空");
        if (port == null) throw new IllegalArgumentException("未连接 GSM-R 接入终端");
        if (!port.available()) throw new IllegalArgumentException("GSM-R 无覆盖");
        var existing = byDesk.getOrDefault(desk, Map.of()).get(revision);
        if (existing != null) {
            if (existing.channel() != port.channel() || !existing.origin().equals(port.number()))
                throw new IllegalArgumentException("原命令已由其他频道或终端发送，请另编命令号");
            return existing;
        }
        String target =
                port.resolve(train, engine)
                        .orElseThrow(() -> new IllegalArgumentException(train + " 本频道未注册或机车号不符"));
        var doc =
                new Document(
                        UUID.randomUUID(),
                        port.number(),
                        port.channel(),
                        train,
                        number,
                        title,
                        dispatcher,
                        operator,
                        engine,
                        RailwayClock.millis(),
                        body);
        if (!port.send(target, DOCUMENT, encode(doc)))
            throw new IllegalArgumentException("CIR 未收存，请核对机车号和记录容量");
        var delivery =
                new Delivery(
                        desk,
                        revision,
                        doc.id(),
                        port.number(),
                        target,
                        doc.issued(),
                        "",
                        0,
                        train,
                        "",
                        port.channel());
        store(delivery);
        setDirty();
        return delivery;
    }

    /** Log a route receipt independently of the editable command list. */
    public boolean advise(
            GsmNetwork.Port port, UUID disk, String train, String station, String body) {
        if (port == null
                || disk == null
                || train == null
                || train.isEmpty()
                || station == null
                || body == null
                || body.isBlank()) return false;
        var target = port.resolve(train);
        if (target.isEmpty()) return false;
        var doc =
                new Document(
                        UUID.randomUUID(),
                        port.number(),
                        port.channel(),
                        train,
                        0,
                        "进路预告",
                        station,
                        "DMIS",
                        "",
                        RailwayClock.millis(),
                        body);
        if (!port.send(target.get(), DOCUMENT, encode(doc))) return false;
        store(
                new Delivery(
                        disk,
                        doc.id(),
                        doc.id(),
                        port.number(),
                        target.get(),
                        doc.issued(),
                        "",
                        0,
                        train,
                        body.substring(0, Math.min(192, body.length())),
                        port.channel()));
        setDirty();
        return true;
    }

    /** The receiving CIR must confirm that it actually stored the document. */
    public static void receive(GsmNetwork.Port radio, Predicate<Document> accept) {
        radio.listen(
                DOCUMENT,
                (source, data) -> {
                    try {
                        var doc = JSON.fromJson(new String(data, UTF_8), Document.class);
                        return doc != null
                                && doc.id() != null
                                && source.equals(doc.origin())
                                && doc.channel() == radio.channel()
                                && !radio.train().isEmpty()
                                && radio.train().equals(doc.train())
                                && doc.number() >= 0
                                && doc.number() <= 999999
                                && doc.engine() != null
                                && (doc.engine().isEmpty() || doc.engine().equals(radio.engine()))
                                && doc.title() != null
                                && doc.dispatcher() != null
                                && doc.operator() != null
                                && doc.body() != null
                                && !doc.body().isBlank()
                                && doc.body().length() <= 2048
                                && accept.test(doc);
                    } catch (com.google.gson.JsonParseException malformed) {
                        return false;
                    }
                });
    }

    /** Called only by the driver viewing the actual order. */
    public static boolean sign(GsmNetwork.Port radio, Document doc, String signer) {
        return radio != null
                && doc.channel() == radio.channel()
                && doc.train().equals(radio.train())
                && radio.send(doc.origin(), RECEIPT, encode(new Signature(doc.id(), signer)));
    }

    void listen(GsmNetwork.Port terminal, Predicate<UUID> connected) {
        terminal.listen(
                RECEIPT,
                (source, data) -> {
                    Signature ack;
                    try {
                        ack = JSON.fromJson(new String(data, UTF_8), Signature.class);
                    } catch (com.google.gson.JsonParseException malformed) {
                        return false;
                    }
                    if (ack == null
                            || ack.signer() == null
                            || ack.signer().isBlank()
                            || ack.signer().length() > 64) return false;
                    var d = journal.get(ack.id());
                    if (d == null
                            || terminal.channel() != d.channel()
                            || !source.equals(d.radio())
                            || !terminal.number().equals(d.origin())
                            || !connected.test(d.desk())) return false;
                    if (!d.confirmed()) {
                        store(
                                new Delivery(
                                        d.desk(),
                                        d.revision(),
                                        d.id(),
                                        d.origin(),
                                        source,
                                        d.received(),
                                        ack.signer(),
                                        RailwayClock.millis(),
                                        d.train(),
                                        d.advice(),
                                        d.channel()));
                        setDirty();
                    }
                    return true;
                });
    }

    private static byte[] encode(Object o) {
        return JSON.toJson(o).getBytes(UTF_8);
    }

    static RadioDispatch load(CompoundTag t, HolderLookup.Provider provider) {
        var book = new RadioDispatch();
        for (var tag : t.getList("Journal", Tag.TAG_STRING)) {
            var delivery = JSON.fromJson(tag.getAsString(), Delivery.class);
            if (delivery != null
                    && delivery.desk() != null
                    && delivery.revision() != null
                    && delivery.id() != null) book.store(delivery);
        }
        return book;
    }

    @Override
    public CompoundTag save(CompoundTag t, HolderLookup.Provider provider) {
        var list = new ListTag();
        for (var entry : journal.values()) list.add(StringTag.valueOf(JSON.toJson(entry)));
        t.put("Journal", list);
        return t;
    }
}
