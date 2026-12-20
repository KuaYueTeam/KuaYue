package cn.kycraft.kuayue.driving.card;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

class IckglSessionTest {
    private static void finish(IckglSession session) {
        for (int i = 0; i < 39; i++) assertFalse(session.tickWrite());
        assertTrue(session.tickWrite());
        assertFalse(session.tickWrite());
    }

    @Test
    void screenWriteCommitsOnlyAtCompletion() {
        var s = new IckglSession();
        s.selectFiles(IckglSession.REFERENCE_FILES);
        s.beginFileWrite();
        for (int i = 0; i < 39; i++) {
            assertTrue(s.cardFiles().isEmpty());
            assertFalse(s.tickWrite());
        }
        assertTrue(s.tickWrite());
        assertEquals(IckglSession.REFERENCE_FILES, s.cardFiles());
    }

    @Test
    void cancelledReplacementKeepsPreviouslyWrittenFiles() {
        var s = new IckglSession();
        s.selectFiles(IckglSession.REFERENCE_FILES);
        s.beginFileWrite();
        finish(s);
        s.selectFiles(List.of(IckglSession.REFERENCE_FILES.getFirst()));
        s.beginFileWrite();
        s.tickWrite();
        s.cancelWrite();
        assertFalse(s.busy());
        assertFalse(s.tickWrite());
        assertEquals(IckglSession.REFERENCE_FILES, s.cardFiles());
    }

    @Test
    void inFlightWritesRejectReaderChangesEraseAndSecondWrites() {
        var s = new IckglSession();
        s.beginNoticeWrite();
        assertThrows(IllegalStateException.class, s::beginNoticeWrite);
        assertThrows(IllegalStateException.class, s::eraseFiles);
        assertThrows(IllegalStateException.class, () -> s.reader(0));
        assertThrows(IllegalStateException.class, () -> s.port(1));
        assertThrows(IllegalStateException.class, () -> s.edit(0, 5, "1.234"));
        s.cancelWrite();
        assertEquals("58.146", s.notices().getFirst().cells().get(5));
    }

    @Test
    void cardAndSavedDraftStayIndependentFromLaterEdits() {
        var s = new IckglSession();
        s.saveNotices();
        s.beginNoticeWrite();
        finish(s);
        s.edit(0, 5, "59.000");
        assertEquals("58.146", s.cardNotices().getFirst().cells().get(5));
        s.loadNotices();
        assertEquals("58.146", s.notices().getFirst().cells().get(5));
    }

    @Test
    void invalidCellDoesNotPartiallyMutateRow() {
        var s = new IckglSession();
        var before = s.notices().getFirst();
        for (var invalid :
                List.of("NaN", "1.1234", "word", "1e999999999", "1e2147483647", "1000000000")) {
            assertThrows(IllegalArgumentException.class, () -> s.edit(0, 5, invalid));
            assertThrows(IllegalArgumentException.class, () -> s.edit(0, 11, invalid));
        }
        assertEquals(before, s.notices().getFirst());
    }

    @Test
    void invalidCalendarDatesAndInvertedTimeRangeAreRejected() {
        var s = new IckglSession();
        var before = s.notices();
        assertThrows(IllegalArgumentException.class, () -> s.edit(0, 12, "15-02-30"));
        assertThrows(IllegalArgumentException.class, () -> s.edit(0, 13, "25:00"));
        assertThrows(IllegalArgumentException.class, () -> s.edit(0, 14, "14-01-01"));
        assertThrows(IllegalArgumentException.class, () -> s.edit(0, 12, "1915-03-24"));
        assertThrows(IllegalArgumentException.class, () -> s.edit(0, 14, "2115-12-31"));
        assertThrows(IllegalArgumentException.class, () -> s.edit(0, 13, "08:00:30"));
        assertEquals(before, s.notices());
        s.edit(0, 14, "2099-12-31");
        s.edit(0, 16, "35");
        assertEquals(2099, s.notices().getFirst().ends().getYear());
    }

    @Test
    void decreasingChainageIsAllowedAndLengthIsNotInferred() {
        var s = new IckglSession();
        s.edit(0, 5, "500.000");
        s.edit(0, 8, "-2.000");
        assertEquals(BigDecimal.ZERO.setScale(3), s.notices().getFirst().length());
        assertEquals("-2.000", s.notices().getFirst().cells().get(8));
    }

    @Test
    void chainIdentityAndDirectionSurviveRoundTrip() {
        var s = new IckglSession();
        s.edit(0, 6, "长链");
        s.edit(0, 7, "B");
        s.edit(0, 2, "上行");
        s.beginNoticeWrite();
        finish(s);
        var read = s.cardNotices().getFirst();
        assertTrue(read.start().longChain());
        assertEquals("B", read.start().sequence());
        assertEquals(IckglNotice.Direction.UP, read.direction());
        assertThrows(IllegalArgumentException.class, () -> s.edit(0, 6, "随便"));
        assertThrows(IllegalArgumentException.class, () -> s.edit(0, 18, "错向"));
    }

    @Test
    void eraseScreenCardDoesNotEraseIndependentNoticeCard() {
        var s = new IckglSession();
        s.selectFiles(IckglSession.REFERENCE_FILES);
        s.beginFileWrite();
        finish(s);
        s.beginNoticeWrite();
        finish(s);
        s.eraseFiles();
        assertTrue(s.cardFiles().isEmpty());
        assertEquals(5, s.cardNotices().size());
    }

    @Test
    void emptyOrOversizeWriteCannotDestroyCard() {
        var s = new IckglSession();
        assertThrows(IllegalArgumentException.class, s::beginFileWrite);
        s.selectFiles(IckglSession.REFERENCE_FILES);
        s.beginFileWrite();
        finish(s);
        s.selectFiles(
                List.of(
                        new IckglSession.ScreenFile(
                                "big.BIN", IckglSession.SCREEN_CARD_CAPACITY + 1, "2015")));
        assertThrows(IllegalArgumentException.class, s::beginFileWrite);
        assertFalse(s.busy());
        assertEquals(IckglSession.REFERENCE_FILES, s.cardFiles());
    }

    @Test
    void callersCannotMutateLoadedOrReadbackLists() {
        var s = new IckglSession();
        var source = new ArrayList<>(IckglSession.REFERENCE_FILES);
        s.selectFiles(source);
        source.clear();
        assertEquals(3, s.diskFiles().size());
        s.beginFileWrite();
        finish(s);
        assertThrows(UnsupportedOperationException.class, () -> s.cardFiles().clear());
        assertThrows(UnsupportedOperationException.class, () -> s.notices().clear());
    }

    @Test
    void addDeleteAndSaveReadbackAreIndependentOperations() {
        var s = new IckglSession();
        s.beginNoticeWrite();
        finish(s);
        s.addNotice();
        assertEquals(6, s.notices().size());
        assertEquals(6, s.notices().getLast().command());
        s.saveCardNotices(s.cardNotices());
        s.deleteNotice(0);
        s.loadNotices();
        assertEquals(1, s.notices().getFirst().command());
        assertEquals(5, s.notices().size());
    }

    @Test
    void newNoticeRequiresExplicitLineAndDoesNotCopyPreviousRow() {
        var session =
                new IckglSession(new cn.kycraft.kuayue.driving.editor.LkjWorkspaceClient(null));
        session.addNotice();
        assertEquals(0, session.editorRows().getFirst().line());
        session.edit(session.sourceRow(0), 1, "1");
        session.addNotice();
        assertEquals(1, session.editorRows().getFirst().line());
        assertEquals(0, session.editorRows().getLast().line());
    }

    @Test
    void editingCategoryOnlyAffectsItsOwnRows() {
        var session =
                new IckglSession(new cn.kycraft.kuayue.driving.editor.LkjWorkspaceClient(null));
        for (var kind : IckglNotice.Kind.values()) {
            session.kind = kind;
            session.addNotice();
        }
        session.kind = IckglNotice.Kind.ADVISORY;
        session.edit(session.sourceRow(0), 19, "注意施工");
        assertEquals(1, session.editorRows().size());
        assertEquals("注意施工", session.notices().get(1).text());
        session.deleteNotice(session.sourceRow(0));
        assertTrue(session.editorRows().isEmpty());
        assertEquals(2, session.notices().size());
    }
}
