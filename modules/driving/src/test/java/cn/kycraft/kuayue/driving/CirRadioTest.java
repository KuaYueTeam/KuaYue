package cn.kycraft.kuayue.driving;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.radio.*;

import com.google.gson.Gson;

import net.minecraft.nbt.CompoundTag;

import org.junit.jupiter.api.Test;

import java.util.*;

class CirRadioTest {
    private static RadioDispatch.Document document(int number, String body) {
        return new RadioDispatch.Document(
                UUID.randomUUID(),
                "1000001",
                1,
                "G123",
                number,
                number == 0 ? "进路预告" : "调度命令",
                "清河站",
                "甲",
                "30200031",
                10000,
                body);
    }

    @Test
    void repeatingTheCurrentFocusDoesNotWriteTheRadioAgain() {
        var radio = new CirInstrument(UUID.randomUUID(), null);
        radio.action(null, "settings", 0);
        assertTrue(radio.consumePersistenceDirty());
        var before = radio.save();
        radio.action(null, "focus", 0);
        radio.action(null, "focus", -1);
        assertEquals(before, radio.save());
        assertFalse(radio.acceptsAction("focus", 0));
        assertFalse(radio.consumePersistenceDirty());
        assertTrue(radio.acceptsAction("focus", 1));
        radio.action(null, "focus", 1);
        assertFalse(radio.acceptsAction("focus", 1));
        assertTrue(radio.consumePersistenceDirty());
    }

    @Test
    void navigationPreservesTheOriginalMenuAndWorksWithoutALiveRadio() {
        var s = new CirSession();
        for (String key : List.of("settings", "1", "G", "1", "2", "3")) s.key(key);
        assertEquals("G123", s.view().values().getFirst());
        assertEquals(CirSession.Page.REGISTRATION, s.view().page());
        s.key("confirm");
        assertTrue(s.view().message().contains("未进行网络注册"));
        s.key("cancel");
        s.key("cancel");
        s.key("2");
        assertEquals(CirSession.Page.BUREAUS, s.view().page());
        s.key("2");
        assertEquals(CirSession.Page.LINES, s.view().page());
        assertEquals(0, s.view().radio().count());
        s.key("screen");
        s.key("query");
        s.key("4");
        s.key("confirm");
        assertEquals(CirSession.Page.RECORDS, s.view().page());
        assertTrue(s.view().message().contains("暂无记录"));
        s.key("master");
        assertFalse(s.view().radio().power());
        s.key("settings");
        assertEquals(CirSession.Page.MAIN, s.view().page());
    }

    @Test
    void recordsAreStoredOnceAndNewArrivalsNeverChangeTheDocumentBeingSigned() {
        var box = new CirInbox();
        var first = document(72, "测".repeat(850));
        assertTrue(box.store(first));
        assertTrue(box.store(first));
        assertTrue(box.open(0, 0));
        assertNull(box.signable());
        assertTrue(box.store(document(73, "另一个命令")));
        assertTrue(box.store(document(0, "进路已开放")));
        assertEquals(2, box.display(CirSession.Page.RECORDS, 0, 0).total());
        assertEquals(1, box.display(CirSession.Page.RECORDS, 3, 0).total());
        for (int i = 0; i < 8; i++) box.turn(1);
        assertEquals(first, box.signable());
        box.signed();
        assertNull(box.signable());
        var gson = new Gson();
        var restored = gson.fromJson(gson.toJson(box), CirInbox.class);
        var view = restored.display(CirSession.Page.DOCUMENT, 0, 0);
        assertEquals("72", view.title());
        assertEquals("已签", view.state());
        assertEquals(2, view.unread());
        assertEquals(2, view.pending());
        assertTrue(restored.open(3, 0));
        assertTrue(restored.signable().advice());
    }

    @Test
    void newNoticeReplacesSignedUnsignedAndHistoryWithoutAutoSigning() {
        var box = new CirInbox();
        var gson = new Gson();
        var state = gson.toJsonTree(new CirSession()).getAsJsonObject();
        state.addProperty("page", "DOCUMENT");
        state.addProperty("latest", true);
        state.addProperty("showNew", true);
        // With five lines, signing adds a second page containing the signature time.
        assertTrue(box.store(document(72, "甲\n乙\n丙\n丁\n戊")));
        assertTrue(box.open(0, 0));
        assertTrue(box.store(document(73, "新命令")));
        state.add("inbox", gson.toJsonTree(box));
        var reading = gson.fromJson(state, CirSession.class);
        assertTrue(reading.present());
        assertEquals("73", reading.view().radio().inbox().title());
        assertEquals(2,reading.view().radio().inbox().pending());
        assertFalse(reading.present());
        box.signed();
        state.add("inbox", gson.toJsonTree(box));
        var completed = gson.fromJson(state, CirSession.class);
        assertEquals(2, completed.view().radio().inbox().pages());
        assertTrue(completed.present());
        assertEquals("73", completed.view().radio().inbox().title());
        state.addProperty("latest", false);
        var fromHistory = gson.fromJson(state, CirSession.class);
        assertTrue(fromHistory.present());
        assertEquals("73",fromHistory.view().radio().inbox().title());
        assertFalse(fromHistory.present());
        assertTrue(fromHistory.view().message().isEmpty());
    }

    @Test
    void aFullRecorderDoesNotSilentlyAcknowledgeOrOverwriteUnsignedOrders() {
        var box = new CirInbox();
        for (int i = 1; i <= 64; i++) assertTrue(box.store(document(i, "待签")));
        assertFalse(box.store(document(65, "溢出")));
        assertTrue(box.open(0, 63));
        box.signed();
        box.close();
        assertTrue(box.store(document(65, "已腾出空间")));
        assertEquals(64, box.display(CirSession.Page.RECORDS, 0, 0).total());
    }

    @Test
    void oldPreviewIsNotAnImplicitNetworkRegistration() {
        var data = new CompoundTag();
        data.putString("Session", "{\"train\":\"G123\",\"page\":\"MAIN\"}");
        var id = UUID.randomUUID();
        var radio = new CirInstrument(id, data);
        assertTrue(CirInstrument.view(radio.snapshot(null)).radio().registration().isEmpty());
        assertEquals(radio.snapshot(null), new CirInstrument(id, radio.save()).snapshot(null));
    }

    @Test
    void radioStateIsVersionedNbtAndMalformedStorageCannotBecomeAnEmptySession() {
        var id = UUID.randomUUID();
        var radio = new CirInstrument(id,null);
        radio.action(null,"settings",0);
        var nbt = radio.save();
        assertTrue(nbt.contains("RadioSession", net.minecraft.nbt.Tag.TAG_COMPOUND));
        assertEquals(radio.snapshot(null), new CirInstrument(id,nbt).snapshot(null));
        nbt.putInt("SchemaVersion",999);
        {
            var isolated = new CirInstrument(id,nbt);
            isolated.action(null,"confirm",0);
            assertTrue(isolated.radio().isEmpty());
            assertEquals(nbt, isolated.save());
            assertEquals(nbt, CirInstrument.disconnected(nbt));
        }
        nbt.putInt("SchemaVersion",1);
        nbt.putString("RadioSession","bad");
        {
            var isolated = new CirInstrument(id,nbt);
            isolated.action(null,"confirm",0);
            assertTrue(isolated.radio().isEmpty());
            assertEquals(nbt, isolated.save());
            assertEquals(nbt, CirInstrument.disconnected(nbt));
        }
        assertEquals(CirSession.View.empty(), CirInstrument.view(null));
        assertEquals(CirSession.View.empty(), CirInstrument.view(new CompoundTag()));
    }

    @Test
    void latestClearsAdjustAndInputState() {
        var gson = new Gson();
        var box = new CirInbox();
        assertTrue(box.store(document(88, "调度命令正文")));

        var adjusting = new CirSession();
        adjusting.key("settings");
        adjusting.key("4");
        assertNotEquals(0, adjusting.view().flags());
        var adjustTree = gson.toJsonTree(adjusting).getAsJsonObject();
        adjustTree.addProperty("showNew", true);
        adjustTree.add("inbox", gson.toJsonTree(box));
        var afterAdjust = gson.fromJson(adjustTree, CirSession.class);
        assertTrue(afterAdjust.present());
        assertEquals(CirSession.Page.DOCUMENT, afterAdjust.view().page());
        assertEquals(0, afterAdjust.view().flags());
        assertTrue(afterAdjust.view().values().getFirst().isEmpty());

        var typing = new CirSession();
        for (String key : List.of("settings", "1", "G", "1", "2")) typing.key(key);
        assertEquals("G12", typing.view().values().getFirst());
        var inputTree = gson.toJsonTree(typing).getAsJsonObject();
        inputTree.addProperty("showNew", true);
        inputTree.add("inbox", gson.toJsonTree(box));
        var afterInput = gson.fromJson(inputTree, CirSession.class);
        assertTrue(afterInput.present());
        assertEquals(CirSession.Page.DOCUMENT, afterInput.view().page());
        assertEquals(0, afterInput.view().flags());
        assertTrue(afterInput.view().values().getFirst().isEmpty());
    }

    @Test
    void pageTurnsInvalidateOldConfirmationAndTheOnlySignedRecordCanBeReclaimed() {
        var inbox = new CirInbox();
        var first = document(1, "正文\n".repeat(20));
        assertTrue(inbox.store(first));
        assertTrue(inbox.open(0, 0));
        String old = inbox.context();
        inbox.turn(1);
        assertNotEquals(old, inbox.context());
        inbox.turn(99);
        assertEquals(first, inbox.signable());
        inbox.signed();
        for (int i = 2; i <= 65; i++) assertTrue(inbox.store(document(i, "命令")));
        assertFalse(inbox.contains(first.id()));
        assertFalse(inbox.store(document(66, "不得覆盖未签令")));
    }
}
