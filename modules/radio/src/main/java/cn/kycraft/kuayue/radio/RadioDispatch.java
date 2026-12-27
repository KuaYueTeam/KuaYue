package cn.kycraft.kuayue.radio;

import cn.kycraft.kuayue.storage.RailwayNbt;

import cn.kycraft.kuayue.train.TrainNumber;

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
    private static final ResourceLocation RETIRED = ResourceLocation.parse("kuayue:cir/retired");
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

    // History is a bounded view. Signed orders retain their revision and original receiver
    // even when no longer present on the recent page.
    private final Map<UUID, Map<UUID, Delivery>> archived = new HashMap<>();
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

    private final Map<UUID, Long> changes = new HashMap<>();

    public long changes(UUID desk) { return changes.getOrDefault(desk, 0L); }

    private void store(Delivery delivery) {
        changes.merge(delivery.desk(), 1L, Long::sum);
        var deskMap = byDesk.computeIfAbsent(delivery.desk(), k -> new LinkedHashMap<>());
        var previous = deskMap.put(delivery.revision(), delivery);
        if (previous != null && !previous.id().equals(delivery.id())) {
            journal.remove(previous.id());
        }
        journal.put(delivery.id(), delivery);
    }

    private boolean deliver(GsmNetwork.Port port, UUID disk, UUID revision, String target, Document doc) {
        // Retire off-page notices only when the original radio has actually released them.
        pendingAdvice.values().removeIf(old -> old.radio().equals(target) && old.channel() == doc.channel()
                && port.send(target, RETIRED, encode(old.id())));
        var previous = byDesk.getOrDefault(disk, Map.of());
        Delivery expired = null;
        if (previous.size() >= MAX_PER_DESK) {
            for (var old : previous.values()) {
                boolean advice = !old.advice().isEmpty();
                if (advice && (old.confirmed() || old.channel() == doc.channel()
                        && target.equals(old.radio()) && port.send(target, RETIRED, encode(old.id())))) {
                    expired = old;
                    break;
                }
                if (expired == null && old.confirmed()) expired = old;
            }
            if (expired == null) {
                // A retained notice may still be signed. Move it out of the recent window,
                // keeping the receipt addressable until its receiving device retires it.
                expired = previous.values().stream().filter(d -> !d.advice().isEmpty()
                        && (!doc.advice() || !d.origin().equals(port.number()) || !target.equals(d.radio())))
                        .findFirst().orElse(null);
            }
            if (expired == null) {
                if (doc.advice()) return false;
                throw new IllegalArgumentException("调度回执已满，请先完成签收");
            }
        }
        if (!port.send(target, DOCUMENT, encode(doc))) return false;
        if (expired != null) {
            previous.remove(expired.revision());
            journal.remove(expired.id());
            if (expired.advice().isEmpty()) {
                archived.computeIfAbsent(disk, k -> new LinkedHashMap<>()).put(expired.revision(), expired);
            } else if (!expired.confirmed() && !(target.equals(expired.radio())
                    && port.send(target, RETIRED, encode(expired.id())))) {
                pendingAdvice.put(expired.id(), expired);
            }
        }
        var text = doc.body();
        store(new Delivery(
                disk, revision, doc.id(), doc.origin(), target, doc.issued(), "", 0, doc.train(),
                doc.advice() ? text.substring(0, Math.min(192, text.length())) : "", doc.channel()));
        setDirty();
        return true;
    }

    private final Map<UUID, Delivery> pendingAdvice = new LinkedHashMap<>();

    /** Look up an original order across the recent page and the durable receipt archive. */
    public Delivery receipt(UUID disk, UUID revision) {
        var active = byDesk.getOrDefault(disk, Map.of()).get(revision);
        return active != null ? active : archived.getOrDefault(disk, Map.of()).get(revision);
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
        train = TrainNumber.normalize(train);
        if (FunctionalNumbers.train(train, 1).isEmpty())
            throw new IllegalArgumentException("无法编码车次功能号，请核对车次");
        if (!engine.isEmpty() && FunctionalNumbers.engine(engine).isEmpty())
            throw new IllegalArgumentException("请填写 8 位机车号或留空");
        if (port == null) throw new IllegalArgumentException("未连接 GSM-R 接入终端");
        if (!port.available()) throw new IllegalArgumentException("GSM-R 无覆盖");
        String target =
                port.resolve(train, engine)
                        .orElseThrow(() -> new IllegalArgumentException("本频道未注册或机车号不符"));
        var existing = receipt(desk, revision);
        if (existing != null) {
            if (existing.channel() != port.channel() || !existing.origin().equals(port.number()))
                throw new IllegalArgumentException("原命令已由其他频道或终端发送，请另编命令号");
            if (!target.equals(existing.radio()) || !train.equals(existing.train()))
                throw new IllegalArgumentException("原命令的接收机车已变更，请重新签发");
            return existing;
        }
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
        if (!deliver(port, desk, revision, target, doc))
            throw new IllegalArgumentException("CIR 未收存，请核对机车号和记录容量");
        return journal.get(doc.id());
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
        train = TrainNumber.normalize(train);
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
        return deliver(port, disk, doc.id(), target.get(), doc);
    }

    /** A receiver without a local document history. */
    public static void receive(GsmNetwork.Port radio, Predicate<Document> accept) {
        receive(radio, accept, id -> false);
    }

    /** Check the receiver's retained history before reclaiming a pending advice receipt. */
    public static void receive(GsmNetwork.Port radio, Predicate<Document> accept,
                               Predicate<UUID> retained) {
        radio.listen(RETIRED, (source, data) -> {
            try {
                var id = JSON.fromJson(new String(data, UTF_8), UUID.class);
                return id != null && !retained.test(id);
            } catch (com.google.gson.JsonParseException malformed) {
                return false;
            }
        });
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
                                && (doc.engine().isEmpty() ? radio.role() == 1 : doc.engine().equals(radio.engine()))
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
                && (doc.engine().isEmpty() ? radio.role() == 1 : doc.engine().equals(radio.engine()))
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
                    var d = journal.getOrDefault(ack.id(), pendingAdvice.get(ack.id()));
                    if (d == null
                            || terminal.channel() != d.channel()
                            || !source.equals(d.radio())
                            || !terminal.number().equals(d.origin())
                            || !connected.test(d.desk())) return false;
                    if (!d.confirmed()) {
                        var signed = new Delivery(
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
                                        d.channel());
                        if (pendingAdvice.remove(d.id()) == null) store(signed);
                        setDirty();
                    }
                    return true;
                });
    }

    private static byte[] encode(Object o) {
        return JSON.toJson(o).getBytes(UTF_8);
    }

    static RadioDispatch load(CompoundTag t, HolderLookup.Provider provider) {
        RailwayNbt.check(t);
        var book = new RadioDispatch();
        for (var tag : t.getList("Journal", Tag.TAG_COMPOUND)) {
            var delivery = RailwayNbt.model(tag, Delivery.class);
            if (delivery != null
                    && delivery.desk() != null
                    && delivery.revision() != null
                    && delivery.id() != null) book.store(delivery);
        }
        for (var tag : t.getList("Issued", Tag.TAG_COMPOUND)) {
            var d = RailwayNbt.model(tag, Delivery.class);
            book.archived.computeIfAbsent(d.desk(), k -> new LinkedHashMap<>()).put(d.revision(), d);
        }
        for (var tag : t.getList("PendingAdvice", Tag.TAG_COMPOUND)) {
            var d = RailwayNbt.model(tag, Delivery.class);
            book.pendingAdvice.put(d.id(), d);
        }
        return book;
    }

    @Override
    public CompoundTag save(CompoundTag t, HolderLookup.Provider provider) {
        RailwayNbt.stamp(t);
        var list = new ListTag();
        for (var entry : journal.values()) list.add(RailwayNbt.fields(entry));
        t.put("Journal", list);
        var issued = new ListTag();
        archived.values().forEach(m -> m.values().forEach(d -> issued.add(RailwayNbt.fields(d))));
        t.put("Issued", issued);
        var notices = new ListTag();
        pendingAdvice.values().forEach(d -> notices.add(RailwayNbt.fields(d)));
        t.put("PendingAdvice", notices);
        return t;
    }
}
