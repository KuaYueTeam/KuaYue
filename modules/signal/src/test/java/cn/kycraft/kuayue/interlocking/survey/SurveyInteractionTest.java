package cn.kycraft.kuayue.interlocking.survey;

import static org.junit.jupiter.api.Assertions.*;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SurveyInteractionTest {
    @Test void entryWithAStationDrawingRetainsTheExplicitPairingFormWithoutWritingADeclaration() {
        var other = new SurveyDocument(); other.station = UUID.randomUUID(); other.map = SurveyRails.EMPTY;
        var before = other.copy();
        assertTrue(SurveyPaper.stationPairing(true, other));
        assertEquals(before, other);
    }
    @Test void absentBlankOrNonStationPaperKeepsTheSignalNumberEntry() {
        assertFalse(SurveyPaper.stationPairing(true, null));
        var missingMap = new SurveyDocument(); missingMap.station = UUID.randomUUID();
        assertFalse(SurveyPaper.stationPairing(true, missingMap));
        var blank = new SurveyDocument();
        assertFalse(SurveyPaper.stationPairing(true, blank));
        blank.id = UUID.randomUUID(); blank.map = SurveyRails.EMPTY;
        assertFalse(SurveyPaper.stationPairing(true, blank), "a measured paper alone is not a station drawing");
        blank.station = UUID.randomUUID();
        assertFalse(SurveyPaper.stationPairing(false, blank), "non-entry signals still edit their number");
    }
}
