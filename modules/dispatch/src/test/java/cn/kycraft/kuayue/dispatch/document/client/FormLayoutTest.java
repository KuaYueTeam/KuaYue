package cn.kycraft.kuayue.dispatch.document.client;

import cn.kycraft.kuayue.dispatch.document.RailwayForm;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.Rectangle;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class FormLayoutTest {
    @Test
    void artworkMatchesAllWritableAreas() throws IOException {
        for (var form : RailwayForm.values()) {
            String path = "/assets/kuayue/textures/";
            var art = new FormArtwork(form);
            assertFalse(art.labels.isEmpty());
            assertFalse(art.rules.isEmpty());
            for (var text : art.labels) {
                assertTrue(text.size() > 0 && text.width() > 0, text.toString());
                assertTrue(text.x() >= text.width() / 2 && text.x() + text.width() / 2 <= form.width, text.toString());
                assertTrue(text.y() >= text.size() / 2 && text.y() + text.size() / 2 <= form.height, text.toString());
            }
            var icon = ImageIO.read(getClass().getResource(path + "item/" + form.id() + ".png"));
            assertEquals(16, icon.getWidth());
            assertEquals(16, icon.getHeight());
            assertNotNull(getClass().getResource("/assets/kuayue/models/item/" + form.id() + ".json"));

            Set<String> keys = new HashSet<>();
            List<Rectangle> rectangles = new ArrayList<>();
            for (var f : new FormLayout(form).fields()) {
                String label = form.id() + " " + f;
                assertTrue(keys.add(f.row() + "/" + f.key()), label);
                var box = new Rectangle(f.x(), f.y(), f.w(), f.h());
                assertTrue(new Rectangle(form.width, form.height).contains(box), label);
                assertTrue(rectangles.stream().noneMatch(box::intersects), label);
                rectangles.add(box);
                // Underlines touch the box's lower edge. The interior must remain clear.
                var inside = new Rectangle(box);
                inside.grow(-1, -1);
                for (var r : art.rules)
                    assertFalse(inside.intersectsLine(r.x1(), r.y1(), r.x2(), r.y2()), label);
                for (var text : art.labels) {
                    assertFalse(inside.intersects(text.x() - text.width() / 2, text.y() - text.size() / 2,
                            text.width(), text.size()), label);
                }
            }
        }
    }

    @Test
    void rowsContinueThroughThePartsOmittedInThePrintedExample() {
        var shuntColumns = Set.of("via", "line", "attach", "detach", "notes");
        verifyTable(RailwayForm.SHUNTING_NOTICE, 30, shuntColumns);
        verifyTable(RailwayForm.SHUNTING_NOTICE_B, 20, shuntColumns);
        verifyTable(RailwayForm.CTC_MODE_LOG, 12, Set.of("number", "reason", "inDate", "inTime",
                "inDispatcher", "inDuty", "outDate", "outTime", "outDispatcher", "outDuty", "notes"));
        verifyTable(RailwayForm.DISPATCH_ORDER_LOG, 9, Set.of("date", "time", "number", "recipient",
                "content", "repeater", "receiver", "dispatcher", "read"));
    }

    private static void verifyTable(RailwayForm form, int count, Set<String> columns) {
        var rows = new FormLayout(form).fields().stream()
                .filter(f -> f.row() >= 0)
                .collect(Collectors.groupingBy(FormLayout.Field::row,
                        Collectors.mapping(FormLayout.Field::key, Collectors.toSet())));
        assertEquals(count, rows.size());
        for (int i = 0; i < count; i++) assertEquals(columns, rows.get(i));
    }
}
