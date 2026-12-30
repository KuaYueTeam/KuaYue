package cn.kycraft.kuayue.interlocking.signal.semaphore;

import cn.kycraft.kuayue.interlocking.signal.RouteIndicator;
import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration;

/** Maps a front view to the model's local axes. Only the installation is replicated. */
public final class SignalInstallationDisplay extends LowerSemaphoreDisplayModel {
    private static final int GROUP_GAP_PX = 3;
    private final SignalConfiguration installation;

    public static SignalInstallationDisplay create(
            SignalConfiguration configuration, int trackYaw) {
        return new SignalInstallationDisplay(configuration, trackYaw);
    }

    public static SignalInstallationDisplay create(
            SignalConfiguration configuration, int trackYaw, String signNumber) {
        return new SignalInstallationDisplay(configuration, trackYaw).signText(signNumber);
    }

    public SignalInstallationDisplay signText(String value) {
        setSignText(value == null ? "" : value);
        return this;
    }

    /** An independent lamp test for the editor. Sealed positions have no bulb. */
    public static SignalInstallationDisplay preview(SignalConfiguration configuration) {
        return preview(configuration, 0);
    }

    public static SignalInstallationDisplay preview(SignalConfiguration configuration, int fitted) {
        var display = create(configuration, 0);
        display.fitIndicator(fitted);
        display.lightColumn(true, display.getLeftCount());
        if (display.isDual()) display.lightColumn(false, display.getRightCount());
        return display;
    }

    private java.util.Map<String, Integer> levels;
    private int indicatorMask;
    static final int INDICATOR_PITCH = 5;

    int indicatorMask() {
        return indicatorMask;
    }

    boolean lowPost() {
        return !installation.highPost();
    }

    float indicatorIntensity(int i) {
        return levels == null ? 1f : levels.getOrDefault(RouteIndicator.lens(i), 0) / 100f;
    }

    private void fitIndicator(int fitted) {
        indicatorMask =
                installation.indicator() == SignalConfiguration.AUTO
                        ? fitted
                        : RouteIndicator.mounted(Math.max(installation.indicator(), 0));
        int rows = indicatorMask == 0 ? 0 : indicatorMask < 8 ? 1 : 2;
        setYOffset(installation.lift() + (lowPost() ? rows * INDICATOR_PITCH : 64));
    }

    public SignalInstallationDisplay levels(java.util.Map<String, Integer> values) {
        levels = values;
        fitIndicator(RouteIndicator.fitted(values));
        lightColumn(true, getLeftCount());
        if (isDual()) lightColumn(false, getRightCount());
        return this;
    }

    float intensity(SignalConfiguration.Lamp lamp) {
        return levels == null ? 1f : levels.getOrDefault(lamp.id(), 0) / 100f;
    }

    private void lightColumn(boolean negativeX, int count) {
        for (int i = 0; i < count; i++) {
            var type =
                    switch (lens(i, negativeX).color()) {
                        case L -> LightType.GREEN;
                        case U -> LightType.YELLOW;
                        case H -> LightType.RED;
                        case B -> LightType.WHITE;
                        case A -> LightType.BLUE;
                        case Z -> LightType.PURPLE;
                        case K -> LightType.OFF;
                    };
            getLight(i, negativeX)
                    .setType(intensity(lens(i, negativeX)) > 0 ? type : LightType.OFF);
        }
    }

    private SignalInstallationDisplay(SignalConfiguration configuration, int trackYaw) {
        super(configuration.columns().size() == 2, SignalConfiguration.MAX_LAMPS);
        installation = configuration;
        setLeftLightCount(column(true).lamps().size());
        if (isDual()) setRightLightCount(column(false).lamps().size());
        setAlignHead(configuration.alignTop());
        fitIndicator(0);
        setYaw(trackYaw + configuration.yaw());
    }

    // The model faces -Z, so an observer looking at it sees the +X pole on their left.
    private SignalConfiguration.Column column(boolean negativeX) {
        return negativeX ? installation.columns().getLast() : installation.columns().getFirst();
    }

    SignalConfiguration.Lamp lens(int index, boolean negativeX) {
        return column(negativeX).lamps().reversed().get(index);
    }

    int groupLift(int index, boolean negativeX) {
        var col = column(negativeX);
        int topIndex = col.lamps().size() - index - 1;
        return GROUP_GAP_PX * (col.breaks().size() - col.groupsAbove(topIndex));
    }

    boolean sideMounted() {
        return !lowPost() && !isDual();
    }

    // Index zero is the bottom lamp. Only the first lamp of each unit carries its backboard.
    int backboardSize(int index, boolean negativeX) {
        if (lowPost()) return 0;
        int offset = groupLift(index, negativeX);
        if (index > 0 && groupLift(index - 1, negativeX) == offset) return 0;
        int end = index + 1;
        int count = column(negativeX).lamps().size();
        while (end < count && groupLift(end, negativeX) == offset) end++;
        return end - index;
    }

    int fullHeight(boolean negativeX, int pitch) {
        var col = column(negativeX);
        return pitch * col.lamps().size() + GROUP_GAP_PX * col.breaks().size();
    }
}
