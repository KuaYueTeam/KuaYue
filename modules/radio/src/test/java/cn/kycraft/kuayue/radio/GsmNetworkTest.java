package cn.kycraft.kuayue.radio;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;

import org.junit.jupiter.api.Test;

import java.util.*;
import java.util.concurrent.atomic.*;

class GsmNetworkTest {
    private final GsmNetwork net = new GsmNetwork();

    private GsmNetwork.Port attach() {
        return net.attach(UUID.randomUUID(), null, () -> BlockPos.ZERO, () -> true);
    }

    @Test
    void driverFunctionsKeepLeadingZerosAndVariableLengths() {
        assertEquals("200001234501", FunctionalNumbers.train("12345", 1));
        assertEquals("2007112301", FunctionalNumbers.train("G123", 1));
        assertEquals("2759000405", FunctionalNumbers.train("KZ004", 5));
        assertEquals("24871102", FunctionalNumbers.train("0G1", 2));
        assertEquals("2484812301", FunctionalNumbers.train("00123", 1));
        assertEquals("30200031", FunctionalNumbers.engineId("302", "31"));
        assertEquals("33020003101", FunctionalNumbers.engine("30200031"));
        for (var train : List.of("K", "X1C", "ABC123", "a1", "G123456", "123456", "-1", ""))
            assertEquals("", FunctionalNumbers.train(train, 1));
        assertEquals("", FunctionalNumbers.train("G1", 6));
        assertEquals("", FunctionalNumbers.engine("30231"));
    }

    @Test
    void discoveryRetuningAndDeletionDoNotLeakBetweenChannels() {
        var a = attach();
        var b = attach();
        var c = attach();
        assertTrue(a.discover().isEmpty());
        assertFalse(a.registerTrain("G123", 1));
        net.exchange("switch", true);
        var other = net.create("京广");
        assertThrows(IllegalArgumentException.class, () -> net.create(" 京广 "));
        assertThrows(IllegalArgumentException.class, () -> net.delete(1));
        assertEquals(2, c.discover().size());
        assertTrue(a.registerTrain("G123", 1));
        assertFalse(b.registerTrain("G123", 1));
        assertTrue(b.tune(other.id()));
        assertTrue(b.registerTrain("G123", 1));
        assertEquals(a.number(), c.resolve("G123").orElseThrow());
        assertTrue(c.tune(other.id()));
        assertEquals(b.number(), c.resolve("G123").orElseThrow());
        var key = ResourceLocation.parse("example:call");
        var data = new AtomicReference<byte[]>();
        b.listen(
                key,
                (id, payload) -> {
                    assertEquals(c.number(), id);
                    data.set(payload);
                    return true;
                });
        assertFalse(a.send(b.number(), key, new byte[] {1}));
        assertFalse(c.send(b.number(), key, new byte[GsmNetwork.MAX_PAYLOAD + 1]));
        assertTrue(c.send(b.number(), key, new byte[] {5}));
        assertArrayEquals(new byte[] {5}, data.get());
        net.delete(other.id());
        assertFalse(b.available());
        assertTrue(b.train().isEmpty());
        assertNotEquals(other.id(), net.create("京广").id());
        assertFalse(c.send(b.number(), key, new byte[] {2}));
        assertTrue(c.tune(1));
        net.exchange("switch", false);
        assertTrue(c.resolve("G123").isEmpty());
        net.exchange("replacement", true);
        assertEquals(a.number(), c.resolve("G123").orElseThrow());
    }

    @Test
    void registrationIsScopedToRoleButEngineSurvivesTripAndIsReachable() {
        net.exchange("test", true);
        var lead = attach();
        var helper = attach();
        var desk = attach();
        assertTrue(lead.registerEngine("30200031"));
        assertFalse(helper.registerEngine("30200031"));
        assertTrue(helper.registerEngine("30200032"));
        assertTrue(lead.registerTrain("G123", 1));
        assertTrue(helper.registerTrain("G123", 2));
        assertFalse(helper.registerTrain("G123", 1));
        assertEquals(lead.number(), desk.resolve("G123").orElseThrow());
        assertEquals(helper.number(), desk.resolve("G123", "30200032").orElseThrow());
        assertEquals(helper.number(), desk.resolveFunction("2007112302").orElseThrow());
        assertTrue(lead.registerTrain("", 1));
        assertTrue(desk.resolve("G123").isEmpty());
        assertEquals(lead.number(), desk.resolveFunction("33020003101").orElseThrow());
        assertTrue(desk.resolve("G123", "30200031").isEmpty());
        lead.close();
        assertTrue(desk.resolveFunction("33020003101").isEmpty());
    }

    @Test
    void endpointIdentitySurvivesRestartButSessionsDoNot() {
        var device = UUID.randomUUID();
        var valid = new AtomicBoolean(true);
        var a = net.attach(device, null, () -> BlockPos.ZERO, valid::get);
        net.exchange("main", true);
        int id = net.create("京张").id();
        assertNull(net.attach(device, null, () -> BlockPos.ZERO, valid::get));
        assertTrue(a.tune(id));
        assertTrue(a.registerTrain("C1", 1));
        valid.set(false);
        var b = net.attach(device, null, () -> BlockPos.ZERO, () -> true, id);
        assertEquals(a.number(), b.number());
        assertTrue(b.registerTrain("C1", 1));
        a.close();
        assertTrue(b.attached());
        var copy = GsmNetwork.load(net.save(new CompoundTag(), null), null);
        var restored = copy.attach(device, null, () -> BlockPos.ZERO, () -> true, id);
        assertEquals(a.number(), restored.number());
        assertTrue(restored.available());
        assertEquals("京张", restored.channelName());
        assertTrue(restored.resolve("C1").isEmpty());
    }

    @Test
    void noReceiptUntilStoredAndExplicitlySignedByTheActualRecipient() {
        var desk = attach();
        var radio = attach();
        var wrong = attach();
        var disk = UUID.randomUUID();
        var revision = UUID.randomUUID();
        net.exchange("test", true);
        assertTrue(radio.registerTrain("G123", 1));
        var app = new RadioDispatch();
        var wired = new AtomicBoolean(true);
        app.listen(desk, d -> wired.get() && d.equals(disk));
        assertThrows(
                IllegalArgumentException.class,
                () -> app.issue(desk, disk, revision, "G123", 123, "限速", "甲", "乙", "", "正文"));
        assertTrue(app.history(disk).isEmpty());
        var received = new ArrayList<RadioDispatch.Document>();
        RadioDispatch.receive(radio, received::add);
        for (int i = 0; i < 2; i++)
            app.issue(desk, disk, revision, "G123", 123, "限速", "甲", "乙", "", "正文");
        assertEquals(1, received.size());
        var doc = received.getFirst();
        assertThrows(
                IllegalArgumentException.class,
                () -> app.issue(wrong, disk, revision, "G123", 123, "限速", "甲", "乙", "", "正文"));
        assertTrue(desk.tune(net.create("京广").id()));
        assertThrows(
                IllegalArgumentException.class,
                () -> app.issue(desk, disk, revision, "G123", 123, "限速", "甲", "乙", "", "正文"));
        assertTrue(desk.tune(1));
        assertEquals(1, received.size());
        assertFalse(app.history(disk).iterator().next().confirmed());
        wired.set(false);
        assertFalse(RadioDispatch.sign(radio, doc, "司机"));
        wired.set(true);
        radio.registerTrain("", 1);
        wrong.registerTrain("G123", 1);
        assertFalse(RadioDispatch.sign(wrong, doc, "其他司机"));
        assertThrows(
                IllegalArgumentException.class,
                () -> app.issue(desk, disk, revision, "G123", 123, "限速", "甲", "乙", "", "正文"));
        assertEquals(radio.number(), app.history(disk).iterator().next().radio());
        wrong.close();
        radio.registerTrain("G123", 1);
        assertTrue(RadioDispatch.sign(radio, doc, "司机"));
        var copy = RadioDispatch.load(app.save(new CompoundTag(), null), null);
        assertEquals("司机", copy.history(disk).iterator().next().signer());
        assertTrue(copy.history(UUID.randomUUID()).isEmpty());
    }

    @Test
    void resolveRejectsEmptyOrNullTrainAndNullLocomotive() {
        net.exchange("test", true);
        var loco = attach();
        var desk = attach();
        assertTrue(loco.registerEngine("30200031"));
        assertTrue(desk.resolve("", "30200031").isEmpty());
        assertTrue(desk.resolve(null, "30200031").isEmpty());
        assertTrue(desk.resolve("G123", null).isEmpty());
        assertEquals("", FunctionalNumbers.engineId(null, "31"));
        assertEquals("", FunctionalNumbers.engineId("302", null));
    }

    @Test
    void receiptCapacityIsCheckedBeforeDeliveryAndEvictsOnlyAfterAcceptance() {
        net.exchange("test", true);
        var deskId = UUID.randomUUID();
        var desk = net.attach(deskId, null, () -> BlockPos.ZERO, () -> true);
        var radio = attach();
        var disk = UUID.randomUUID();
        var app = new RadioDispatch();
        app.listen(desk, disk::equals);
        var docs = new ArrayList<RadioDispatch.Document>();
        var accept = new AtomicBoolean(true);
        RadioDispatch.receive(radio, doc -> accept.get() && docs.add(doc));
        assertTrue(radio.registerTrain("G123", 1));
        for (int n = 1; n <= RadioDispatch.MAX_PER_DESK; n++)
            app.issue(desk, disk, UUID.randomUUID(), "G123", n, "调度命令", "甲", "乙", "", "正文");
        assertFalse(app.advise(desk, disk, "G123", "清河", "注意出站信号"));
        assertThrows(IllegalArgumentException.class,
                () -> app.issue(desk, disk, UUID.randomUUID(), "G123", 998, "限速", "甲", "乙", "", "正文"));
        assertEquals(RadioDispatch.MAX_PER_DESK, docs.size());

        for (var doc : docs) assertTrue(RadioDispatch.sign(radio, doc, "司机"));
        var previous = List.copyOf(app.history(disk));
        accept.set(false);
        assertFalse(app.advise(desk, disk, "G123", "清河", "注意出站信号"));
        assertEquals(previous, List.copyOf(app.history(disk)));
        accept.set(true);
        assertTrue(app.advise(desk, disk, "G123", "清河", "注意出站信号"));
        assertTrue(docs.getLast().advice());
        var reloaded = RadioDispatch.load(app.save(new CompoundTag(), null), null);
        desk.close();
        reloaded.listen(net.attach(deskId, null, () -> BlockPos.ZERO, () -> true), disk::equals);
        assertTrue(RadioDispatch.sign(radio, docs.getLast(), "司机"));
        assertEquals(RadioDispatch.MAX_PER_DESK, reloaded.history(disk).size());
        assertTrue(reloaded.history(disk).stream().allMatch(RadioDispatch.Delivery::confirmed));
    }

    @Test
    void pendingAdviceStillOnTheCabScreenSurvivesAFullDeskJournal() {
        net.exchange("test", true);
        var desk = attach();
        var radio = attach();
        var disk = UUID.randomUUID();
        var app = new RadioDispatch();
        app.listen(desk, disk::equals);
        assertTrue(radio.registerTrain("G123", 1));
        var inbox = new LinkedHashMap<UUID, RadioDispatch.Document>();
        RadioDispatch.receive(radio, doc -> inbox.put(doc.id(), doc) == null, inbox::containsKey);
        assertTrue(app.advise(desk, disk, "G123", "清河", "注意出站信号"));
        var first = inbox.firstEntry().getValue();
        for (int i = 1; i < RadioDispatch.MAX_PER_DESK; i++) {
            app.issue(desk, disk, UUID.randomUUID(), "G123", i, "限速", "甲", "乙", "", "正文");
        }
        assertFalse(app.advise(desk, disk, "G123", "清河", "通过"));
        assertTrue(RadioDispatch.sign(radio, first, "司机"));
        assertTrue(app.advise(desk, disk, "G123", "清河", "通过"));
        assertTrue(RadioDispatch.sign(radio, inbox.lastEntry().getValue(), "司机"));
    }

    @Test
    void radioDispatchCapsPerDeskJournalPreservingUnconfirmedManualOrders() {
        net.exchange("test", true);
        var desk = attach();
        var radio = attach();
        var disk = UUID.randomUUID();
        assertTrue(radio.registerTrain("G123", 1));
        var app = new RadioDispatch();
        app.listen(desk, d -> d.equals(disk));
        var docs = new ArrayList<RadioDispatch.Document>();
        RadioDispatch.receive(radio, docs::add);

        var unconfirmedIds = new HashSet<UUID>();
        for (int i = 1; i <= 5; i++) {
            var delivery =
                    app.issue(
                            desk,
                            disk,
                            UUID.randomUUID(),
                            "G123",
                            i,
                            "调度命令",
                            "甲",
                            "乙",
                            "",
                            "正文" + i);
            unconfirmedIds.add(delivery.id());
        }
        var signedIds = new ArrayList<UUID>();
        for (int i = 6; i <= 7; i++) {
            var delivery =
                    app.issue(
                            desk,
                            disk,
                            UUID.randomUUID(),
                            "G123",
                            i,
                            "调度命令",
                            "甲",
                            "乙",
                            "",
                            "正文" + i);
            signedIds.add(delivery.id());
            assertTrue(RadioDispatch.sign(radio, docs.getLast(), "司机"));
        }

        assertFalse(app.advise(desk, disk, "G123", null, "进路已开放"));
        assertFalse(app.advise(desk, disk, "G123", "清河站", null));
        assertFalse(app.advise(desk, disk, "G123", "清河站", "   "));
        for (int i = 0; i < RadioDispatch.MAX_PER_DESK + 8; i++) {
            assertTrue(app.advise(desk, disk, "G123", "清河站", "进路预告 " + i));
        }

        assertEquals(RadioDispatch.MAX_PER_DESK, app.history(disk).size());
        var retainedIds =
                app.history(disk).stream()
                        .map(RadioDispatch.Delivery::id)
                        .collect(java.util.stream.Collectors.toSet());
        assertTrue(retainedIds.containsAll(unconfirmedIds));
        assertTrue(retainedIds.containsAll(signedIds));
        var saved = app.save(new CompoundTag(), null);
        assertEquals(RadioDispatch.MAX_PER_DESK, saved.getList("Journal", Tag.TAG_COMPOUND).size());

        // Without route advices, oldest confirmed manual orders are evicted before unconfirmed
        // manual orders.
        var desk2 = attach();
        var disk2 = UUID.randomUUID();
        var app2 = new RadioDispatch();
        app2.listen(desk2, d -> d.equals(disk2));
        var unconfirmed2 = new HashSet<UUID>();
        for (int i = 1; i <= 2; i++) {
            unconfirmed2.add(
                    app2.issue(
                                    desk2,
                                    disk2,
                                    UUID.randomUUID(),
                                    "G123",
                                    i,
                                    "未签命令",
                                    "甲",
                                    "乙",
                                    "",
                                    "正文" + i)
                            .id());
        }
        var signed2 = new ArrayList<UUID>();
        for (int i = 0; i < RadioDispatch.MAX_PER_DESK; i++) {
            signed2.add(
                    app2.issue(
                                    desk2,
                                    disk2,
                                    UUID.randomUUID(),
                                    "G123",
                                    100 + i,
                                    "已签命令",
                                    "甲",
                                    "乙",
                                    "",
                                    "正文" + i)
                            .id());
            assertTrue(RadioDispatch.sign(radio, docs.getLast(), "司机"));
        }
        assertEquals(RadioDispatch.MAX_PER_DESK, app2.history(disk2).size());
        var retained2 =
                app2.history(disk2).stream()
                        .map(RadioDispatch.Delivery::id)
                        .collect(java.util.stream.Collectors.toSet());
        assertTrue(retained2.containsAll(unconfirmed2));
        assertFalse(retained2.contains(signed2.get(0)));
        assertFalse(retained2.contains(signed2.get(1)));
        assertTrue(retained2.contains(signed2.getLast()));
        assertEquals(
                RadioDispatch.MAX_PER_DESK,
                app2.save(new CompoundTag(), null).getList("Journal", Tag.TAG_COMPOUND).size());
    }

    @Test
    void expiredAliasesAreSweptAndCannotBeReclaimedByAnOldPort() {
        net.exchange("relay", true);
        var online = new AtomicBoolean(true);
        var id = UUID.randomUUID();
        var radio = net.attach(id, null, () -> null, online::get);
        var desk = attach();
        assertTrue(radio.registerTrain(" g0123 ", 1));
        assertEquals("G0123", radio.train());
        assertEquals(radio.number(), desk.resolve("g0123").orElseThrow());
        online.set(false);
        net.expire();
        online.set(true);
        assertTrue(desk.resolve("G0123").isEmpty());
        var restored = net.attach(id, null, () -> null, online::get);
        assertEquals(radio.number(), restored.number());
        assertTrue(restored.registerTrain("G0123", 1));
        radio.close();
        assertEquals(restored.number(), desk.resolve("G0123").orElseThrow());
    }

    @Test
    void extensionFailureDoesNotAcknowledgeOrDisableOtherChannels() throws Exception {
        net.exchange("relay", true);
        var a = attach();
        var b = attach();
        var broken = ResourceLocation.parse("example:failed");
        var good = ResourceLocation.parse("example:ok");
        b.listen(broken, (origin, payload) -> { throw new IllegalStateException("test"); });
        var unsubscribe = b.listen(good, (origin, payload) -> true);
        assertFalse(a.send(b.number(), broken, new byte[0]));
        assertTrue(a.sendAsync(b.number(), good, new byte[0]).join());
        try (var pool = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            pool.submit(() -> assertThrows(IllegalStateException.class, b::attached)).get();
        }
        unsubscribe.run();
        assertFalse(a.send(b.number(), good, new byte[0]));
        b.close();
        assertThrows(IllegalStateException.class, () -> b.listen(good, (from, bytes) -> true));
    }

    @Test
    void coverageKnowsWhetherTheHardwareIsFixedMovingOrNotLocated() {
        var location = new java.util.concurrent.atomic.AtomicReference<BlockPos>();
        var desk = attach();
        var radio = net.attachMobile(UUID.randomUUID(), null, location::get, () -> true, GsmNetwork.DEFAULT);
        net.exchange("relay", true);
        assertEquals(GsmNetwork.LocationKind.FIXED, desk.site().kind());
        assertEquals(GsmNetwork.LocationKind.UNKNOWN, radio.site().kind());
        assertTrue(radio.site().position().isEmpty());
        assertTrue(radio.available(), "Simple coverage requires no coordinates");
        location.set(new BlockPos(10, 12, 15));
        assertEquals(GsmNetwork.LocationKind.MOBILE, radio.site().kind());
        assertEquals(location.get(), radio.site().position().orElseThrow());
        location.set(null);
        assertEquals(GsmNetwork.LocationKind.UNKNOWN, radio.site().kind());
    }

    @Test
    void archivedSignedOrderCannotBeReissuedToReplacementCabAfterRestart() {
        net.exchange("test", true);
        var desk = attach();
        var radio = attach();
        var disk = UUID.randomUUID();
        var app = new RadioDispatch();
        app.listen(desk, disk::equals);
        assertTrue(radio.registerTrain("G123", 1));
        assertTrue(radio.registerEngine("30200031"));
        var docs = new ArrayList<RadioDispatch.Document>();
        RadioDispatch.receive(radio, docs::add);
        UUID revision = UUID.randomUUID();
        app.issue(desk, disk, revision, "G123", 1, "限速", "甲", "乙", "30200031", "第一份");
        assertTrue(radio.registerEngine("30200032"));
        assertFalse(RadioDispatch.sign(radio, docs.getFirst(), "司机"));
        assertTrue(radio.registerEngine("30200031"));
        assertTrue(RadioDispatch.sign(radio, docs.getFirst(), "司机"));
        for (int i = 1; i <= RadioDispatch.MAX_PER_DESK; i++)
            app.issue(desk, disk, UUID.randomUUID(), "G123", i, "限速", "甲", "乙", "", "正文");
        var copy = RadioDispatch.load(app.save(new CompoundTag(), null), null);
        assertTrue(copy.receipt(disk, revision).confirmed());
        radio.close();
        var other = attach();
        assertTrue(other.registerTrain("G123", 1));
        assertTrue(other.registerEngine("30200031"));
        RadioDispatch.receive(other, docs::add);
        assertThrows(IllegalArgumentException.class,
                () -> copy.issue(desk, disk, revision, "G123", 1, "限速", "甲", "乙", "30200031", "第一份"));
        assertEquals(513, docs.size());
    }

    @Test
    void adviceFromAnotherStationDoesNotBlockNewOrdersOrNotices() {
        net.exchange("test", true);
        var a = attach();
        var b = attach();
        var disk = UUID.randomUUID();
        var app = new RadioDispatch();
        app.listen(a, disk::equals);
        app.listen(b, disk::equals);
        var one = attach();
        var two = attach();
        assertTrue(one.registerTrain("G123", 1));
        assertTrue(two.registerTrain("G124", 1));
        RadioDispatch.receive(one, d -> true, id -> true);
        RadioDispatch.receive(two, d -> true);
        for (int i = 0; i < 512; i++) assertTrue(app.advise(a, disk, "G123", "甲", "进路已开放"));
        assertTrue(app.advise(b, disk, "G124", "乙", "发车"));
        assertNotNull(app.issue(b, disk, UUID.randomUUID(), "G124", 1, "限速", "甲", "乙", "", "正文"));
    }
}
