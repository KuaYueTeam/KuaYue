package cn.kycraft.kuayue.interlocking.signal;

import cn.kycraft.kuayue.interlocking.survey.DatuopuPaperAcceptance;

import net.minecraft.gametest.framework.*;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

public class DatuopuSurveyGameTest {
    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 400)
    public static void correctMainOnFourStockYard(GameTestHelper test) {
        var site =
                new ChangZhuGameTest.Site(test) {
                    @Override
                    List<String[]> table(String name) {
                        return super.table(name).stream()
                                .filter(row -> row[0].equals("大托铺"))
                                .toList();
                    }
                };
        site.build();
        test.runAtTickTime(
                65,
                () -> {
                    for (int z : List.of(0, 8)) {
                        site.device("N" + z, SignalModule.STATION_ENTRY, 1146, z, true);
                        site.device("S" + z, SignalModule.STATION_ENTRY, 1422, z, false);
                    }
                    for (int z : List.of(-8, 0, 8, 16)) {
                        site.device("n" + z, SignalModule.STATION_EXIT, 1260, z, false);
                        site.device("s" + z, SignalModule.STATION_EXIT, 1320, z, true);
                    }
                });
        test.runAtTickTime(
                145,
                () -> {
                    new DatuopuPaperAcceptance(test, site::rail, site.sites::get).verify();
                    test.succeed();
                });
    }
}
