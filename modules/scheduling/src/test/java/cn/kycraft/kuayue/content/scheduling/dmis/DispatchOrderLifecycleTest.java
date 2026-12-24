package cn.kycraft.kuayue.content.scheduling.dmis;

import static cn.kycraft.kuayue.content.scheduling.dmis.DispatchCentre.*;
import static cn.kycraft.kuayue.content.scheduling.dmis.DispatchCentreTest.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.content.scheduling.diagram.Timetable;
import cn.kycraft.kuayue.radio.GsmNetwork;
import cn.kycraft.kuayue.radio.RadioDispatch;

import com.google.gson.JsonParser;

import net.minecraft.core.BlockPos;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

class DispatchOrderLifecycleTest {
    private static DispatchCentre dailyCentre() {
        var db = new DispatchCentre();
        var data = JsonParser.parseString(new String(file(18000, 60), StandardCharsets.UTF_8))
                .getAsJsonObject();
        var request = data.getAsJsonObject("job").getAsJsonArray("trains")
                .get(0).getAsJsonObject();
        request.add("fixed", JSON.toJsonTree(new Timetable.Fixed(1, 0, Map.of())));
        var version = db.publish(data.toString().getBytes(StandardCharsets.UTF_8), "编图", T);
        db.enable(version, DATE, "维护", T);
        return db;
    }

    private static DispatchPlan.Order create(DispatchCentre db, int dayOffset) {
        var date = DATE.plusDays(dayOffset);
        var plan = db.day(date);
        var edited = PlanFile.decode(PlanFile.encode(plan));
        int number = edited.orders.stream().mapToInt(DispatchPlan.Order::number)
                .max().orElse(106) + 1;
        var order = new DispatchPlan.Order(
                number, "调度命令", "到乙站停车待令", List.of(plan.names().get(1)),
                "调度员", "G123", "", false);
        edited.orders.add(order);
        edited.notes.put("命令/" + number + "/wire", "调度命令");
        db.commit(PlanFile.decode(PlanFile.encode(edited)), plan.revision,
                "调度员", T + DAY * dayOffset + 10);
        return db.day(date).orders.getFirst();
    }

    private static void sendToStation(DispatchCentre db, int dayOffset, DispatchPlan.Order order) {
        var plan = db.day(DATE.plusDays(dayOffset));
        var site = plan.sites.get(1).id();
        db.message(
                site, "调度命令", plan.section, "调度员",
                "第 " + order.number() + " 号 " + order.train() + "\n" + order.text(),
                T + DAY * dayOffset + 20, order.revision());
        db.receive(site, T + DAY * dayOffset + 30);
    }

    @Test
    void sameNumberNextDayIsNewStationOrder() {
        var db = dailyCentre();
        var first = create(db, 0);
        var site = db.day(DATE).sites.get(1).id();
        sendToStation(db, 0, first);
        sendToStation(db, 0, first);
        assertEquals(1, db.station(site).mail.size());
        db.sign(site, db.station(site).mail.getFirst().id, "首日值班员", T + 40);

        var restored = DispatchCentre.read(db.snapshot());
        var next = create(restored, 1);
        sendToStation(restored, 1, next);
        var mail = restored.station(site).mail;
        assertEquals(2, mail.size());
        assertEquals("首日值班员", mail.getFirst().signer);
        assertEquals(0, mail.getLast().signed);
        assertNotEquals(first.id(), next.id());
        assertNotEquals(first.revision(), next.revision());
    }

    @Test
    void editedOrderContentNeedsFreshStationSignature() {
        var db = dailyCentre();
        var issued = create(db, 0);
        var site = db.day(DATE).sites.get(1).id();
        sendToStation(db, 0, issued);
        db.sign(site, db.station(site).mail.getFirst().id, "值班员", T + 40);
        var corrected = new DispatchPlan.Order(
                issued.number(), issued.type(), "更正文", issued.receivers(),
                issued.dispatcher(), issued.train(), issued.engine(), issued.work(), issued.id());
        db.message(site, "调度命令", db.day(DATE).section, "调度员",
                corrected.text(), T + 50, corrected.revision());
        assertTrue(db.receive(site, T + 60));
        assertEquals(2, db.station(site).mail.size());
        assertEquals(0, db.station(site).mail.getLast().signed);
    }

    @Test
    void orderIdentitySurvivesFilesAndContentChangesRequireNewReceipts() {
        var plan = dailyCentre().day(DATE);
        var issued = new DispatchPlan.Order(
                107, "调度命令", "原文", List.of("乙"), "调度员", "G123", "", false);
        plan.orders.add(issued);
        var decoded = PlanFile.decode(PlanFile.encode(plan)).orders.getFirst();
        assertEquals(issued.id(), decoded.id());
        assertEquals(issued.revision(), decoded.revision());
        var changed = new DispatchPlan.Order(
                decoded.number(), decoded.type(), "更正文", decoded.receivers(),
                decoded.dispatcher(), decoded.train(), decoded.engine(), decoded.work(), decoded.id());
        var redirected = new DispatchPlan.Order(
                decoded.number(), decoded.type(), decoded.text(), List.of("甲"),
                decoded.dispatcher(), decoded.train(), decoded.engine(), decoded.work(), decoded.id());
        var separate = new DispatchPlan.Order(
                issued.number(), issued.type(), issued.text(), issued.receivers(),
                issued.dispatcher(), issued.train(), issued.engine(), issued.work());
        assertNotEquals(decoded.revision(), changed.revision());
        assertNotEquals(decoded.revision(), redirected.revision());
        assertNotEquals(issued.revision(), separate.revision());
    }

    @Test
    void legacyPlanOrderGetsStableDateScopedIdentity() {
        var plan = dailyCentre().day(DATE);
        plan.orders.add(new DispatchPlan.Order(
                107, "调度命令", "原文", List.of("乙"), "调度员", "G123", "", false));
        var json = JsonParser.parseString(new String(PlanFile.encode(plan), StandardCharsets.UTF_8))
                .getAsJsonObject();
        json.getAsJsonArray("orders").get(0).getAsJsonObject().remove("id");
        byte[] legacy = json.toString().getBytes(StandardCharsets.UTF_8);
        var first = PlanFile.decode(legacy).orders.getFirst();
        var again = PlanFile.decode(legacy).orders.getFirst();
        assertNotNull(first.id());
        assertEquals(first.id(), again.id());
        json.addProperty("date", DATE.plusDays(1).toString());
        var otherDay = PlanFile.decode(json.toString().getBytes(StandardCharsets.UTF_8))
                .orders.getFirst();
        assertNotEquals(first.id(), otherDay.id());
    }

    @Test
    void copyingAnIssuanceIntoAnotherDayRequiresANewIdentity() {
        var db = dailyCentre();
        var first = create(db, 0);
        var next = db.day(DATE.plusDays(1));
        var edited = PlanFile.decode(PlanFile.encode(next));
        edited.orders.add(first);
        assertThrows(IllegalArgumentException.class,
                () -> db.commit(edited, next.revision, "调度员", T + DAY + 10));
    }

    private static RadioDispatch.Delivery sendToCab(
            RadioDispatch app, GsmNetwork.Port desk, UUID rack, DispatchPlan.Order order) {
        return app.issue(
                desk, rack, order.revision(), order.train(), order.number(), order.type(),
                order.dispatcher(), "调度员", order.engine(), order.text());
    }

    @Test
    void replacementCabGetsNewOrderAfterMidnight() throws Exception {
        var db = dailyCentre();
        var firstOrder = create(db, 0);
        var nextOrder = create(db, 1);
        var constructor = GsmNetwork.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        var network = constructor.newInstance();
        var exchange = GsmNetwork.class.getDeclaredMethod("exchange", String.class, boolean.class);
        exchange.setAccessible(true);
        exchange.invoke(network, "switch", true);
        var desk = network.attach(UUID.randomUUID(), null, () -> BlockPos.ZERO, () -> true);
        var firstCab = network.attach(
                UUID.randomUUID(), null, () -> BlockPos.ZERO.east(3), () -> true);
        var nextCab = network.attach(
                UUID.randomUUID(), null, () -> BlockPos.ZERO.east(10), () -> true);
        UUID rack = UUID.randomUUID();
        var app = new RadioDispatch();
        var listen = RadioDispatch.class.getDeclaredMethod(
                "listen", GsmNetwork.Port.class, Predicate.class);
        listen.setAccessible(true);
        listen.invoke(app, desk, (Predicate<UUID>) rack::equals);
        var firstInbox = new ArrayList<RadioDispatch.Document>();
        var nextInbox = new ArrayList<RadioDispatch.Document>();
        RadioDispatch.receive(firstCab, firstInbox::add);
        RadioDispatch.receive(nextCab, nextInbox::add);

        assertTrue(firstCab.registerTrain("G123", 1));
        sendToCab(app, desk, rack, firstOrder);
        assertTrue(RadioDispatch.sign(firstCab, firstInbox.getFirst(), "首日司机"));
        assertTrue(sendToCab(app, desk, rack, firstOrder).confirmed());
        assertEquals(1, firstInbox.size());
        firstCab.close();
        assertTrue(nextCab.registerTrain("G123", 1));
        assertEquals(nextCab.number(), desk.resolve("G123").orElseThrow());
        var delivery = sendToCab(app, desk, rack, nextOrder);
        assertAll(
                () -> assertEquals(1, nextInbox.size()),
                () -> assertFalse(delivery.confirmed()),
                () -> assertEquals(nextCab.number(), delivery.radio()));
    }
}
