package cn.kycraft.kuayue.content.booking.client;

import net.minecraft.ReportedException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Turns a broken workstation into the Windows 2000 STOP screen.
 *
 * <p>Simulated stops always reboot by themselves, exactly like the real machine. Stops caused by a
 * genuine exception are allowed to reboot too, but only a few times in a row: a screen that throws
 * on every launch would otherwise park the player in an endless blue-screen/reboot loop, so after
 * {@link #MAX_AUTO_REBOOTS} attempts the machine stays stopped and has to be left with {@code Esc}.</p>
 */
public final class KuaYueOsRecovery {
    private static final Logger LOGGER = LoggerFactory.getLogger(KuaYueOsRecovery.class);
    private static final int MAX_AUTO_REBOOTS = 3;
    private static KuaYueOsSession active;
    private static int failuresInARow;

    private KuaYueOsRecovery() { }

    private static RuntimeException recoverable(RuntimeException error) {
        Throwable cause = error;
        while (cause instanceof ReportedException reported) cause = reported.getReport().getException();
        return cause instanceof RuntimeException runtime ? runtime : null;
    }

    static void activate(KuaYueOsSession session) {
        active = session;
        failuresInARow = 0;
    }

    public static boolean handleScreenFailure(Screen source, String phase, RuntimeException error) {
        var session = active;
        if (session == null || !session.ownsScreen(source)) return false;
        return handleFailure(session, source, phase, error);
    }

    static boolean handleFailure(KuaYueOsSession session, Screen source, String phase, RuntimeException error) {
        if (source != session.currentScreen()) return true;
        var failure = recoverable(error);
        if (failure == null) return false;
        if (session.recoveryPending) return true;
        session.recoveryPending = true;
        LOGGER.error("KuaYueOS stopped during {}", phase, error);
        var minecraft = Minecraft.getInstance();
        Screen expectedScreen = session.currentScreen();
        minecraft.tell(() -> {
            session.recoveryPending = false;
            if (session.currentScreen() == expectedScreen) showSessionFailure(session, phase, failure);
        });
        return true;
    }

    static void failedLaunch(KuaYueOsSession session, Screen outside, Runnable retry, RuntimeException error) {
        var failure = recoverable(error);
        if (failure == null) throw error;
        String phase = "Starting the workstation";
        LOGGER.error("KuaYueOS stopped during {}", phase, error);
        if (session != null) {
            showSessionFailure(session, phase, failure);
        } else {
            show(new KuaYueStopScreen(KuaYueStopCode.fromFailure(failure, phase), retry,
                    () -> Minecraft.getInstance().setScreen(outside), false));
        }
    }

    private static void showSessionFailure(KuaYueOsSession session, String phase, RuntimeException failure) {
        failuresInARow++;
        show(session, new KuaYueStopScreen(KuaYueStopCode.fromFailure(failure, phase),
                session::restartAfterStop, session::exitAfterStop, failuresInARow <= MAX_AUTO_REBOOTS));
    }

    static void simulated(KuaYueOsSession session, KuaYueStopCode code) {
        failuresInARow = 0;
        show(session, new KuaYueStopScreen(code, session::restartAfterStop, session::exitAfterStop, true));
    }

    private static void show(KuaYueOsSession session, KuaYueStopScreen screen) {
        if (session.usesMonitor()) session.showScreen(screen);
        else show(screen);
    }

    private static void show(KuaYueStopScreen screen) {
        var minecraft = Minecraft.getInstance();
        var previous = minecraft.screen;
        try {
            minecraft.setScreen(screen);
        } catch (RuntimeException error) {
            if (minecraft.screen != previous || recoverable(error) == null) throw error;
            LOGGER.warn("Cannot close the failed screen normally", error);
            // Do not run the failed screen's removal hook a second time.
            minecraft.screen = null;
            minecraft.setScreen(screen);
        }
    }
}
