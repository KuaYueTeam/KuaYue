package cn.kycraft.kuayue.interlocking.signal;

import cn.kycraft.kuayue.interlocking.signal.passing.PassingSignalBlockEntity;
import cn.kycraft.kuayue.interlocking.signal.platform.StationExitBlockEntity;
import cn.kycraft.kuayue.interlocking.survey.PassingSignalPaperAcceptance;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Actual track targets and survey-paper actions, with no fabricated survey geometry. */
public class PassingSignalSurveyGameTest {
    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 400)
    public static void oneMarkerTwoSeparateLines(GameTestHelper helper) {
        var site = new StationSurveyGameTest.Site(helper, 29300) {
            @Override BlockPos rail(int x, int lane) { return base.offset(x, 0, lane); }
        };
        for (int x = 0; x <= 48; x++) {
            site.layStraight(x, 0);
            site.layStraight(x, 8);
        }
        helper.runAtTickTime(60, () -> site.device("signal", SignalModule.PASSING_SIGNAL, 20, 0, true));
        helper.runAtTickTime(100, () -> site.device("joint", SignalModule.INSULATOR, 20, 0, true, 2));
        helper.runAtTickTime(150, () -> {
            var work = new PassingSignalPaperAcceptance(helper, site::rail, site.sites::get);
            work.boundaries();
            for (var chunk : site.forced) site.level.setChunkForced(chunk.x, chunk.z, false);
            helper.succeed();
        });
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 400)
    public static void savedPassingSignalsReachLkjImport(GameTestHelper helper) {
        var site =
                new StationSurveyGameTest.Site(helper, 28000) {
                    @Override
                    BlockPos rail(int x, int lane) {
                        return base.offset(x, 0, lane);
                    }
                };
        for (int x = 0; x <= 100; x++) site.layStraight(x, 0);
        helper.runAtTickTime(
                60,
                () -> {
                    site.device("west", SignalModule.STATION_ENTRY, 5, 0, true);
                    site.device("east", SignalModule.STATION_ENTRY, 95, 0, false);
                    site.device("forward", SignalModule.PASSING_SIGNAL, 40, 0, true);
                    site.device("reverse", SignalModule.PASSING_SIGNAL, 60, 0, false);
                    site.device("exitWest", SignalModule.STATION_EXIT, 30, 0, false);
                    site.device("exitEast", SignalModule.STATION_EXIT, 70, 0, true);
                });
        var work = new PassingSignalPaperAcceptance(helper, site::rail, site.sites::get);
        helper.runAtTickTime(
                100,
                () -> {
                    site.device("coJoint", SignalModule.INSULATOR, 40, 0, true, 2);
                    site.device("soloJoint", SignalModule.INSULATOR, 50, 0, true, 2);
                    site.device("outsideJoint", SignalModule.INSULATOR, 2, 0, true, 2);
                });
        helper.runAtTickTime(
                150,
                () -> {
                    var forward =
                            (PassingSignalBlockEntity)
                                    site.level.getBlockEntity(site.sites.get("forward"));
                    var reverse =
                            (PassingSignalBlockEntity)
                                    site.level.getBlockEntity(site.sites.get("reverse"));
                    helper.assertTrue(
                            forward != null && forward.signal() != null,
                            "Forward physical block has a track edge point");
                    helper.assertTrue(
                            reverse != null && reverse.signal() != null,
                            "Reverse physical block has a track edge point");
                    forward.signal().number("T401");
                    reverse.signal().number("T602");
                    forward.getBehaviour(SignalConfigurationBehaviour.TYPE)
                            .apply(
                                    new SignalConfiguration(
                                            java.util.List.of(
                                                    SignalConfiguration.Column.parse("L H2 U"),
                                                    SignalConfiguration.Column.parse("B A")),
                                            false,
                                            true,
                                            8,
                                            30));
                    var exitId = site.point("exitEast").id;
                    var exit =
                            ((StationExitBlockEntity)
                                            site.level.getBlockEntity(site.sites.get("exitEast")))
                                    .getBehaviour(SignalConfigurationBehaviour.TYPE);
                    helper.assertTrue(
                            exit.configuration()
                                    .equals(SignalConfiguration.Preset.EXIT.configuration()),
                            "New exits use the ordinary exit preset");
                    exit.apply(SignalConfiguration.Preset.EXIT_SHUNT.configuration());
                    work.capture(
                            forward.signal().id,
                            reverse.signal().id,
                            site.point("coJoint").id,
                            site.point("soloJoint").id,
                            exitId);
                    exit.apply(SignalConfiguration.Preset.EXIT.configuration());
                    helper.assertTrue(
                            site.point("exitEast").id.equals(exitId),
                            "Changing exit presets preserves the same track edge point");
                    forward.signal().number("CHANGED-AFTER-SAVE");
                    forward.getBehaviour(SignalConfigurationBehaviour.TYPE)
                            .apply(SignalConfiguration.Preset.PASSING.configuration());
                    site.level.destroyBlock(site.sites.get("coJoint"), false);
                    site.level.destroyBlock(site.sites.get("reverse"), false);
                });
        helper.runAtTickTime(
                210,
                () -> {
                    work.importSaved();
                    for (var chunk : site.forced)
                        site.level.setChunkForced(chunk.x, chunk.z, false);
                    helper.succeed();
                });
    }
}
