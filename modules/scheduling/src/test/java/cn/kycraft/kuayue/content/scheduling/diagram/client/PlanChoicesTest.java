package cn.kycraft.kuayue.content.scheduling.diagram.client;

import static org.junit.jupiter.api.Assertions.*;
import static org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class PlanChoicesTest {
    @Test void restoringAnOpenListDoesNotChooseARow() {
        var names = List.of("A", "B", "C", "D", "E", "F", "G", "H", "I", "J", "K");
        var selection = new AtomicInteger(-1);
        var sender = new PlanChoices(50, 100, 200, 430, names, 3, selection::set);
        sender.scroll(2);
        int[] position = sender.position(50, 100);
        var receiver = new PlanChoices(50, 100, 200, 430, names, 0, selection::set);
        receiver.restore(position);
        assertEquals(-1, selection.get());
        assertArrayEquals(position, receiver.position(50, 100));
        assertTrue(receiver.key(GLFW_KEY_ENTER));
        assertEquals(3, selection.get());

        var shorter = new PlanChoices(50, 100, 200, 430, names.subList(0, 2), 0, selection::set);
        shorter.restore(position);
        assertArrayEquals(new int[]{50, 100, 0, 1}, shorter.position(50, 100));
        assertEquals(3, selection.get());
    }
}
