package cn.kycraft.kuayue.time;

import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.AfterAllCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

/** Fixed substitute for the world lifecycle in plain JUnit suites only. */
public final class WorldClockFixture implements BeforeAllCallback, AfterAllCallback {
    private static final ExtensionContext.Namespace CLOCK = ExtensionContext.Namespace.create(WorldClockFixture.class);

    @Override
    public void beforeAll(ExtensionContext context) {
        context.getStore(CLOCK).put("previous", RailwayClock.ready() ? RailwayClock.millis() : Long.MIN_VALUE);
        RailwayClock.publish(RailwayClock.initialTime(java.time.LocalDate.of(2026, 12, 24), 6000));
    }

    @Override
    public void afterAll(ExtensionContext context) {
        RailwayClock.publish(context.getStore(CLOCK).remove("previous", Long.class));
    }
}
