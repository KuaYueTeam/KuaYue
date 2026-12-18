package cn.kycraft.kuayue.content.tech_tree;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import org.lwjgl.glfw.GLFW;

/**
 * Configurable key bindings for 3D vehicle inspection on the blueprint table.
 */
public final class TechTreeKeyMappings {

    private static final String CATEGORY = "key.categories.kuayue.tech_tree";

    public static final KeyMapping PITCH_UP = new KeyMapping(
            "key.kuayue.inspect_pitch_up", KeyConflictContext.GUI, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_W, CATEGORY);
    public static final KeyMapping PITCH_DOWN = new KeyMapping(
            "key.kuayue.inspect_pitch_down", KeyConflictContext.GUI, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_S, CATEGORY);
    public static final KeyMapping YAW_LEFT = new KeyMapping(
            "key.kuayue.inspect_yaw_left", KeyConflictContext.GUI, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_A, CATEGORY);
    public static final KeyMapping YAW_RIGHT = new KeyMapping(
            "key.kuayue.inspect_yaw_right", KeyConflictContext.GUI, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_D, CATEGORY);
    public static final KeyMapping ROLL_LEFT = new KeyMapping(
            "key.kuayue.inspect_roll_left", KeyConflictContext.GUI, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_PAGE_UP, CATEGORY);
    public static final KeyMapping ROLL_RIGHT = new KeyMapping(
            "key.kuayue.inspect_roll_right", KeyConflictContext.GUI, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_PAGE_DOWN, CATEGORY);

    private static final KeyMapping[] ALL = {
            PITCH_UP, PITCH_DOWN, YAW_LEFT, YAW_RIGHT, ROLL_LEFT, ROLL_RIGHT
    };

    private TechTreeKeyMappings() {
    }

    public static void register(IEventBus modEventBus) {
        modEventBus.addListener(TechTreeKeyMappings::onRegisterKeyMappings);
    }

    private static void onRegisterKeyMappings(RegisterKeyMappingsEvent event) {
        for (KeyMapping mapping : ALL) {
            event.register(mapping);
        }
    }

    public static boolean isPressed(long window, KeyMapping mapping) {
        InputConstants.Key key = mapping.getKey();
        if (key.equals(InputConstants.UNKNOWN)) return false;
        if (key.getType() == InputConstants.Type.MOUSE) {
            return GLFW.glfwGetMouseButton(window, key.getValue()) == GLFW.GLFW_PRESS;
        }
        return InputConstants.isKeyDown(window, key.getValue());
    }

    public static boolean matches(int keyCode, int scanCode) {
        for (KeyMapping mapping : ALL) {
            if (mapping.matches(keyCode, scanCode)) return true;
        }
        return false;
    }

    public static Component hintText() {
        return Component.translatableWithFallback(
                "tech_tree.inspect.hint",
                "%s/%s Pitch · %s/%s Yaw · %s/%s Roll · ESC Back",
                PITCH_UP.getTranslatedKeyMessage(),
                PITCH_DOWN.getTranslatedKeyMessage(),
                YAW_LEFT.getTranslatedKeyMessage(),
                YAW_RIGHT.getTranslatedKeyMessage(),
                ROLL_LEFT.getTranslatedKeyMessage(),
                ROLL_RIGHT.getTranslatedKeyMessage()
        );
    }
}
