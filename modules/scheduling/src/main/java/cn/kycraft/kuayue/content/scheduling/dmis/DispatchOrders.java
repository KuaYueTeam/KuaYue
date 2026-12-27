package cn.kycraft.kuayue.content.scheduling.dmis;

import cn.kycraft.kuayue.storage.RailwayNbt;


import cn.kycraft.kuayue.content.scheduling.dmis.DispatchPlan.Order;
import cn.kycraft.kuayue.radio.RadioDispatch;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.*;

/** The editable day file does not own the record of what was actually sent. */
public final class DispatchOrders extends SavedData {
    private static final int LIMIT = 12;
    private final Map<UUID, LinkedHashMap<UUID, Issue>> books = new HashMap<>();
    private long changes;

    long changes() { return changes; }

    public record Edit(UUID expected, Order order, String relay, boolean retain, Map<String, String> fields) {
        public void apply(DispatchPlan current) {
            if (order.id() == null || order.number() < 1 || order.number() > 999999
                    || order.text().isBlank() || order.text().length() > DeskConnection.ORDER_TEXT_LIMIT || order.type().length() > 64
                    || order.dispatcher().length() > 32 || order.engine().length() > 24 || order.train().length() > 10)
                throw new IllegalArgumentException("请核对命令号、受令对象及正文（限 2048 字）");
            var old = current.orders.stream().filter(o -> o.id().equals(order.id())).findFirst().orElse(null);
            if (!Objects.equals(expected, old == null ? null : old.revision()))
                throw new IllegalArgumentException(old == null ? "原命令已删除，草稿保留，请重新核对"
                        : "原命令已改为第 " + old.number() + " 号 " + old.train() + "，草稿保留，请重新核对");
            if (current.orders.stream().anyMatch(o -> o != old && o.number() == order.number()))
                throw new IllegalArgumentException("命令号码重复，请重新核对");
            if (order.receivers().size() > 512 || new HashSet<>(order.receivers()).size() != order.receivers().size())
                throw new IllegalArgumentException("请核对受令单位");
            if (current.online()) {
                for (var receiver : order.receivers()) current.siteId(receiver);
                if (!relay.isEmpty()) current.siteId(relay);
            }
            if (old != null) current.orders.remove(old);
            current.orders.add(order);
            String prefix = "命令/" + order.number() + "/";
            for (String key : List.of("reader", "when", "proof", "transfer", "wire", "send"))
                current.notes.put(prefix + key, fields.getOrDefault(key, ""));
            current.notes.put(prefix + "relay", relay);
            current.notes.put(prefix + "retain", Boolean.toString(retain));
        }
    }

    private record Issue(Order order, long sent, Map<String, String> receivers, boolean wireless,
                         boolean retain, UUID relay, String operator) {}

    public record Entry(Order order, long sent, Map<String, String> names,
                        Map<String, DeskConnection.Status> sites, DmisMenu.Receipt driver,
                        boolean retain, String operator, boolean wireless) {
        public boolean complete() {
            return (!sites.isEmpty() || wireless) && (!wireless || driver != null && driver.signed() != 0)
                    && sites.values().stream().allMatch(s -> s.signed() != 0);
        }
    }

    public record Page(int box, int page, int pages, List<Entry> rows, Set<UUID> sent, Set<UUID> changed) {
        static final Page EMPTY = new Page(2, 0, 1, List.of(), Set.of(), Set.of());
    }

    static DispatchOrders get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(
                new Factory<>(DispatchOrders::new, DispatchOrders::load), "kuayue_dispatch_orders");
    }

    void issued(UUID desk, DispatchPlan plan, Order order, boolean wireless, boolean retain,
                UUID relay, String user, long now) {
        var book = books.computeIfAbsent(desk, ignored -> new LinkedHashMap<>());
        var revision = order.revision();
        var old = book.get(revision);
        var names = new LinkedHashMap<String, String>();
        if (old != null) names.putAll(old.receivers);
        if (!wireless) {
            var labels = plan.names();
            for (int i = 0; i < labels.size(); i++) {
                String key = plan.sites.get(i).id().toString();
                if (order.receivers().contains(key)) names.putIfAbsent(key, labels.get(i));
            }
        }
        book.put(revision, new Issue(order, old == null ? now : old.sent, names,
                wireless || old != null && old.wireless, retain || old != null && old.retain,
                old != null && old.wireless ? old.relay : relay, old == null ? user : old.operator));
        changes++;
        setDirty();
    }

    Page page(UUID desk, DispatchPlan plan, DispatchCentre centre, RadioDispatch radio,
              int box, int number, String keyword, String from, String to) {
        var book = books.get(desk);
        if (book == null) return new Page(box, 0, 1, List.of(), Set.of(), Set.of());
        var sent = new HashSet<UUID>();
        var changed = new HashSet<UUID>();
        var drafts = new HashMap<UUID, UUID>();
        for (var draft : plan.orders) {
            var revision = draft.revision();
            drafts.put(draft.id(), revision);
            if (book.containsKey(revision)) sent.add(revision);
        }
        var rows = new ArrayList<Entry>();
        int count = 0, size = LIMIT;
        for (var pair : book.reversed().entrySet()) {
            var revision = pair.getKey();
            var issued = pair.getValue();
            var order = issued.order;
            if (drafts.containsKey(order.id()) && !book.containsKey(drafts.get(order.id())))
                changed.add(order.id());
            if (box < 1 || box > 3 || box == 3 && !issued.retain) continue;

            if (!from.isEmpty() || !to.isEmpty()) {
                String date = DispatchCentre.date(issued.sent).replace('-', '/');
                if (!from.isEmpty() && date.compareTo(from) < 0 || !to.isEmpty() && date.compareTo(to) > 0) continue;
            }
            var delivery = issued.wireless ? radio.receipt(desk, revision) : null;
            if (!keyword.isEmpty() && !(order.type() + order.number() + order.text() + order.train()
                    + String.join(" ", issued.receivers.values()) + (delivery == null ? "" : " G" + delivery.origin()))
                    .contains(keyword)) continue;
            boolean signed = !issued.wireless || delivery != null && delivery.confirmed();
            var stations = new LinkedHashMap<String, DeskConnection.Status>();
            for (String key : issued.receivers.keySet()) {
                var batch = centre == null ? null : centre.station(UUID.fromString(key)).order(revision);
                if (batch == null || batch.signed == 0) signed = false;
                stations.put(key, batch == null ? new DeskConnection.Status(issued.sent, 0, 0, 0, 0, "", false)
                        : new DeskConnection.Status(batch.sent, 0, 0, batch.received, batch.signed, batch.signer, true));
            }
            if (signed == (box == 1)) continue;
            if (count++ / size == number)
                rows.add(new Entry(order, issued.sent, issued.receivers, stations,
                        delivery == null ? null : new DmisMenu.Receipt(delivery.origin(), delivery.radio(),
                                delivery.received(), delivery.signer(), delivery.signed(), delivery.train(), ""),
                        issued.retain, issued.operator, issued.wireless));
        }
        int pages = Math.max(1, (count + size - 1) / size);
        if (number >= pages) return page(desk, plan, centre, radio, box, pages - 1, keyword, from, to);
        return new Page(box, number, pages, rows, sent, changed);
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider provider) {
        RailwayNbt.stamp(tag);
        var all = new CompoundTag();
        books.forEach((id, book) -> {
            var list = new net.minecraft.nbt.ListTag();
            book.values().forEach(issue -> list.add(RailwayNbt.fields(issue)));
            all.put(id.toString(), list);
        });
        tag.put("Books", all);
        return tag;
    }

    static DispatchOrders load(CompoundTag tag, HolderLookup.Provider provider) {
        RailwayNbt.check(tag);
        var data = new DispatchOrders();
        var all = tag.getCompound("Books");
        for (String key : all.getAllKeys()) {
            var book = new LinkedHashMap<UUID, Issue>();
            for (var entry : all.getList(key, net.minecraft.nbt.Tag.TAG_COMPOUND)) {
                var row = RailwayNbt.model(entry, Issue.class);
                book.put(row.order.revision(), row);
            }
            data.books.put(UUID.fromString(key), book);
        }
        return data;
    }
}
