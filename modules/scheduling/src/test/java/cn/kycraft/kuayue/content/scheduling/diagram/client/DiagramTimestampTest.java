package cn.kycraft.kuayue.content.scheduling.diagram.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class DiagramTimestampTest {
    @Test
    void arrivalAndDepartureLabelsKeepTheDateAcrossMidnight() {
        var base = LocalDate.of(2026,12,31);
        assertEquals("12/30 23:59", DiagramView.timestamp(base,-1,false));
        assertEquals("12/31 23:59", DiagramView.timestamp(base,86399,false));
        assertEquals("01/01 00:00", DiagramView.timestamp(base,86400,false));
    }
}
