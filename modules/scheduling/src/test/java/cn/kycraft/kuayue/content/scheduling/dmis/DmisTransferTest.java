package cn.kycraft.kuayue.content.scheduling.dmis;
import static cn.kycraft.kuayue.content.scheduling.dmis.DispatchCentre.*;
import static cn.kycraft.kuayue.content.scheduling.dmis.DispatchCentreTest.*;
import static cn.kycraft.kuayue.content.scheduling.diagram.Timetable.*;
import cn.kycraft.kuayue.content.scheduling.diagram.DiagramFile;
import cn.kycraft.kuayue.storage.RailwayNbt;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import java.util.*;
class DmisTransferTest {
    private byte[] basic(boolean first, int count) {
        int length=42;
        var stations=new ArrayList<Station>();
        var stops=new ArrayList<Stop>();
        for (int row=0;row<length;row++) {
            stations.add(new Station(new UUID(1,row),"S"+row,List.of(new Track(new UUID(2,row),"Ⅰ"),new Track(new UUID(3,row),"Ⅱ")),0,1));
            stops.add(new Stop(row,0,new Interval(0),row==0?null:Standard.pure(120)));
        }
        var line=new Line(new UUID(4,1),"本线",stations,Collections.nCopies(length-1,new Section(30,30)));
        var requests=new ArrayList<Request>();
        for(int n=0;n<count;n++) requests.add(new Request("G"+((first?1000:2000)+n),true,new Stock("客",72,1,1),first?83700+240*n:18000+1500*n,stops));
        var job=new Job(DATE.plusDays(first?0:1).toString(),new Rules(120,new Interval(120),new Interval(120),new Interval(90)),requests);
        return DiagramFile.drawing(List.of(new Route("本线",line)),job);
    }

    @Test
    void switchedEditionKeepsEachCrossingAndEachNewTrain() {
        var db = new DispatchCentre();
        db.enable(db.publish(basic(true,10),"编图",T), DATE,"维护",T);
        db.enable(db.publish(basic(false,20),"编图",T), DATE.plusDays(1),"维护",T);
        var from = db.day(DATE);
        var next = db.day(DATE.plusDays(1));
        var saved = DispatchCentre.read(db.snapshot()).day(DATE.plusDays(1));
        assertEquals(10,from.trains.size());
        for (var page : List.of(next,saved)) {
            assertEquals(30,page.trains.size());
            assertEquals(30,page.trains.stream().map(t -> t.runKey).distinct().count());
            for (var train : from.trains) {
                var carried = page.trains.stream().filter(t -> t.runKey.equals(train.runKey)).findFirst().orElseThrow();
                assertEquals(train.calls.stream().map(c -> c.key).toList(),carried.calls.stream().map(c -> c.key).toList());
                assertEquals(train.end().dep - 1440,carried.end().dep);
            }
            for (int i=0; i<20; i++) {
                String number = "G" + (2000+i);
                assertEquals(1,page.trains.stream().filter(t -> t.number.equals(number)).count());
            }
        }
    }

    @Test
    void fullMemoAndOrdinaryLimitsUseTheSamePacketCodec() {
        var buf = new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        try {
            var args = List.of("station", "标".repeat(96), "文".repeat(3000));
            DmisMenu.writeArgs(buf,"memo",args);
            assertEquals(args,DmisMenu.readArgs(buf,"memo"));
            assertEquals(0,buf.readableBytes());
            assertThrows(RuntimeException.class, () -> DmisMenu.writeArgs(buf,"memo",List.of("s","x","文".repeat(3001))));
            assertThrows(RuntimeException.class, () -> DmisMenu.writeArgs(buf,"other",args));
        } finally { buf.release(); }
    }

    @Test
    void incompleteSheetIsNeverPublishedAndRejectedDraftSurvivesLateRefresh() {
        var inbox = new DmisMenu.Incoming(8);
        assertNull(inbox.accept(0,false,new byte[]{1,2}));
        assertThrows(IllegalArgumentException.class, () -> inbox.accept(3,true,new byte[]{3}));
        assertThrows(IllegalArgumentException.class, () -> inbox.accept(2,true,new byte[]{3}));
        assertThrows(IllegalArgumentException.class, () -> inbox.accept(0,true,new byte[9]));
        assertArrayEquals(new byte[]{1,2,3},inbox.accept(0,true,new byte[]{1,2,3}));
        var menu = DmisMenu.client();
        var draft = new DispatchPlan();
        var other = new DispatchPlan();
        other.revision = 1;
        menu.plan = draft;
        menu.pending = 1;
        menu.receiveSheet(other);
        menu.completed("未保存");
        assertSame(draft,menu.plan);
        menu.receiveSheet(other);
        assertSame(draft,menu.plan);
        assertEquals(0,menu.pending);
        assertTrue(menu.error.contains("Ctrl+R"));
    }

    @Test
    void stateNbtRoundTripsTypedKeysAndLongChineseText() {
        var view = new DeskConnection.View();
        var id = UUID.randomUUID();
        view.transfers.put(id, "值班员");
        view.messages = List.of("报".repeat(30000), "完");
        var saved = RailwayNbt.write(RailwayNbt.fields(view));
        var loaded = RailwayNbt.model(RailwayNbt.read(saved),DeskConnection.View.class);
        assertEquals(view.messages,loaded.messages);
        assertEquals(view.transfers,loaded.transfers);
    }

    @Test
    void idleClockSkipsTheFullViewButSigningAndCorrectionsAreVisible() {
        var v = new DeskConnection.View();
        var order = new Batch();
        v.mail = List.of(order);
        var event = new Event();
        v.pending.put("G1",event);
        var before = v.visibleState();
        v.time++;
        assertEquals(before, v.visibleState());
        order.signed++;
        assertNotEquals(before,v.visibleState());
        var signed = v.visibleState();
        event.note = "更正";
        assertNotEquals(signed,v.visibleState());
        var copied = RailwayNbt.model(RailwayNbt.fields(v),DeskConnection.View.class);
        assertEquals(v.visibleState(),copied.visibleState());
    }

    @Test
    void acceptedSaveInstallsOnlyTheCompleteReply() {
        var menu = DmisMenu.client();
        var draft = new DispatchPlan();
        var next = new DispatchPlan();
        next.revision = 1;
        menu.plan = draft;
        menu.pending = 1;
        menu.receiveSheet(next);
        assertSame(draft,menu.plan);
        menu.completed("");
        assertSame(next,menu.plan);
        assertEquals(0,menu.pending);
        assertEquals("",menu.error);
    }

    @Test
    void stateFragmentsReassembleAboveTheOldLimit() {
        var view = new DeskConnection.View();
        var rows = new ArrayList<Batch>();
        for (int i = 0; i < 220; i++) {
            var b = new Batch();
            b.body = i + "文".repeat(3000);
            rows.add(b);
        }
        view.mail = rows;
        var bytes = RailwayNbt.write(RailwayNbt.fields(view));
        assertTrue(bytes.length > 1800000);
        var input = new DmisMenu.Incoming(PlanFile.MAX + 1800000);
        for (int offset = 0; offset < bytes.length; offset += 24000) {
            int end = Math.min(bytes.length,offset + 24000);
            var completed = input.accept(offset,end == bytes.length,Arrays.copyOfRange(bytes,offset,end));
            if (end != bytes.length) assertNull(completed);
            else {
                assertArrayEquals(bytes,completed);
                var decoded = RailwayNbt.model(RailwayNbt.read(completed),DeskConnection.View.class);
                assertEquals(view.visibleState(),decoded.visibleState());
            }
        }
    }
}
