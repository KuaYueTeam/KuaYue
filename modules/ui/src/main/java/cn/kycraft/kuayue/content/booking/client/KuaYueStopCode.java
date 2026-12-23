package cn.kycraft.kuayue.content.booking.client;

import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.random.RandomGenerator;

/**
 * The bugchecks this workstation can emulate.
 *
 * <p>Numbers, labels, parameters and the explanatory paragraphs are the ones Windows 2000 printed,
 * already broken into the same 80-column lines so the screen can paint them verbatim.</p>
 */
enum KuaYueStopCode {
    BOOT_DEVICE("0x0000007B", "INACCESSIBLE_BOOT_DEVICE",
            "0xF641F84C", "0x00000034", "0x00000000", "0x00000000",
            """
            If this is the first time you've seen this Stop error screen,
            restart your computer. If this screen appears again, follow
            these steps:

            Check for viruses on your computer. Remove any newly installed
            hard drives or hard drive controllers. Check your hard drive
            to make sure it is properly configured and terminated.
            Run CHKDSK /F to check for hard drive corruption, and then
            restart your computer.

            Refer to your Getting Started manual for more information on
            troubleshooting Stop errors.
            """),
    PAGE_FAULT("0x00000050", "PAGE_FAULT_IN_NONPAGED_AREA",
            "0xE1234560", "0x00000001", "0x00000000", "0x00000000",
            """
            If this is the first time you've seen this Stop error screen,
            restart your computer. If this screen appears again, follow
            these steps:

            Check to make sure any new hardware or software is properly
            installed. If this is a new installation, ask your hardware
            or software manufacturer for any Windows 2000 updates you
            might need.

            If problems continue, disable or remove any newly installed
            hardware or software. Disable BIOS memory options such as
            caching or shadowing. If you need to use Safe Mode to remove
            or disable components, restart your computer, press F8 to
            select Advanced Startup Options, and then select Safe Mode.

            Refer to your Getting Started manual for more information on
            troubleshooting Stop errors.
            """),
    DRIVER("0x000000D1", "DRIVER_IRQL_NOT_LESS_OR_EQUAL",
            "0x00000028", "0x00000002", "0x00000000", "0xF5B77A21",
            """
            If this is the first time you've seen this Stop error screen,
            restart your computer. If this screen appears again, follow
            these steps:

            Check to make sure any new hardware or software is properly
            installed. If this is a new installation, ask your hardware
            or software manufacturer for any Windows 2000 updates you
            might need.

            If problems continue, disable or remove any newly installed
            hardware or software. Disable BIOS memory options such as
            caching or shadowing. If you need to use Safe Mode to remove
            or disable components, restart your computer, press F8 to
            select Advanced Startup Options, and then select Safe Mode.

            Refer to your Getting Started manual for more information on
            troubleshooting Stop errors.
            """),
    UNHANDLED("0x0000001E", "KMODE_EXCEPTION_NOT_HANDLED",
            "0xC0000005", "0x8046B6A0", "0x00000000", "0x00000000",
            """
            If this is the first time you've seen this Stop error screen,
            restart your computer. If this screen appears again, follow
            these steps:

            Check to make sure any new hardware or software is properly
            installed. If this is a new installation, ask your hardware
            or software manufacturer for any Windows 2000 updates you
            might need.

            If problems continue, disable or remove any newly installed
            hardware or software. Disable BIOS memory options such as
            caching or shadowing. If you need to use Safe Mode to remove
            or disable components, restart your computer, press F8 to
            select Advanced Startup Options, and then select Safe Mode.

            Refer to your Getting Started manual for more information on
            troubleshooting Stop errors.
            """);

    final String number;
    final String label;
    private final String parameters;
    private final String[] advice;

    KuaYueStopCode(String number, String label, String first, String second, String third, String fourth,
                   String advice) {
        this.number = number;
        this.label = label;
        this.parameters = String.join(",", first, second, third, fourth);
        this.advice = advice.lines().toArray(String[]::new);
    }

    /** The rows of the Windows 2000 STOP screen, in the order it printed them. */
    String[] lines() {
        var rows = new ArrayList<String>(advice.length + 3);
        rows.add("*** STOP: " + number + " (" + parameters + ")");
        rows.add(label);
        rows.add("");
        rows.addAll(List.of(advice));
        return rows.toArray(String[]::new);
    }

    /**
     * Pick the bugcheck for a boot, if any.
     *
     * <p>A machine that has just been stopped for this reason boots cleanly: Windows 2000 only parks
     * here when the configuration is really broken, and rebooting clears the transient cases. A
     * developer can force a code with {@code boot.stop} in {@code system.properties}.</p>
     */
    static KuaYueStopCode atBoot(KuaYueBootMode mode, boolean recovering, KuaYueStopCode forced,
                                 RandomGenerator random) {
        if (recovering) return null;
        if (forced != null) return forced;
        if (mode != KuaYueBootMode.CLASSIC || random.nextInt(100) != 0) return null;
        var codes = values();
        return codes[random.nextInt(codes.length)];
    }

    static KuaYueStopCode fromFailure(RuntimeException error, String phase) {
        if (error instanceof UncheckedIOException) return BOOT_DEVICE;
        if (error instanceof IndexOutOfBoundsException || error instanceof NullPointerException) return PAGE_FAULT;
        if (phase.equals("Drawing a window")) return DRIVER;
        return UNHANDLED;
    }
}
