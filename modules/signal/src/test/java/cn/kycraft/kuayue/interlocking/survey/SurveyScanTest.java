package cn.kycraft.kuayue.interlocking.survey;

import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class SurveyScanTest {
    @Test void scanKeepsIndependentSheetsInAtlasOrder() throws IOException {
        var a = new SurveyDocument();
        var b = new SurveyDocument();
        var atlas = new SurveyDocument();
        a.name = "甲站";
        b.name = "乙站";
        atlas.name = "甲乙线";
        var snapshot = SurveyDocumentCodec.encodeScan(List.of(a, b), atlas);
        a.name = "更名";
        var scan = SurveyDocumentCodec.decodeScan(snapshot);
        assertEquals("甲乙线", scan.atlas().name());
        assertEquals(List.of("甲站", "乙站"), scan.sheets().stream().map(SurveyDocument::name).toList());
        scan.sheets().getFirst().name = "另存";
        assertEquals("甲站", SurveyDocumentCodec.decodeScan(snapshot).sheets().getFirst().name());
        var invalid = SurveyDocumentCodec.encodeScan(List.of(a, b), null);
        assertThrows(IOException.class, () -> SurveyDocumentCodec.decodeScan(invalid));
    }
}
