package cn.kycraft.kuayue.interlocking.signal;

import cn.kycraft.kuayue.interlocking.signal.shunt.ShuntSignal;
import cn.kycraft.kuayue.interlocking.signal.shunt.ShuntSignalBlockEntity;
import cn.kycraft.kuayue.interlocking.survey.CreateSurveyRails;
import cn.kycraft.kuayue.interlocking.survey.SurveyRails;
import cn.kycraft.kuayue.interlocking.survey.SurveySignalNumbers;

import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.track.TrackTargetingBlockItem;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.*;

/** Real graph installation in both orders; this does not turn surveyed signals into sensors. */
public final class SignalInsulatorCoexistenceGameTest {
    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 350)
    public static void signalsAndInsulatorsCoexistInEitherOrderWithoutAllowingOtherPoints(
            GameTestHelper helper) {
        var site =
                new StationSurveyGameTest.Site(helper, 34000) {
                    @Override
                    BlockPos rail(int x, int lane) {
                        return base.offset(x, 0, lane);
                    }
                };
        for (int x = 0; x <= 95; x++) site.layStraight(x, 0);
        var types =
                List.of(
                        SignalModule.STATION_ENTRY,
                        SignalModule.STATION_EXIT,
                        SignalModule.PASSING_SIGNAL,
                        SignalModule.SHUNT_SIGNAL);
        Map<String, UUID> identities = new HashMap<>();
        helper.runAtTickTime(
                60,
                () -> {
                    for (int n = 0; n < types.size() * 2; n++)
                        site.device(
                                "first" + n,
                                n % 2 == 0 ? types.get(n / 2) : SignalModule.INSULATOR,
                                10 + n * 10,
                                0,
                                true,
                                -2);
                });
        helper.runAtTickTime(
                110,
                () -> {
                    for (int n = 0; n < types.size() * 2; n++) {
                        site.require(
                                site.point("first" + n) != null,
                                "first physical point installed " + n);
                        identities.put("first" + n, site.point("first" + n).id);
                        site.device(
                                "second" + n,
                                n % 2 == 0 ? SignalModule.INSULATOR : types.get(n / 2),
                                10 + n * 10,
                                0,
                                true,
                                2);
                    }
                });
        helper.runAtTickTime(
                170,
                () -> {
                    for (int n = 0; n < types.size() * 2; n++) {
                        var first = site.point("first" + n);
                        var second = site.point("second" + n);
                        site.require(
                                first != null && second != null,
                                "both real points coexist in order " + n);
                        identities.put("second" + n, second.id);
                        site.require(!first.id.equals(second.id), "independent point UUIDs " + n);
                        var loc = site.target("first" + n).determineGraphLocation();
                        var edge =
                                loc.graph
                                        .getConnectionsFrom(
                                                loc.graph.locateNode(loc.edge.getFirst()))
                                        .get(loc.graph.locateNode(loc.edge.getSecond()));
                        site.require(
                                Math.abs(first.getLocationOn(edge) - second.getLocationOn(edge))
                                        < 1e-9,
                                "exact same physical graph coordinate " + n);
                        site.require(
                                !first.canCoexistWith(EdgePointType.STATION, true)
                                        && !second.canCoexistWith(EdgePointType.STATION, false),
                                "stations remain disallowed " + n);
                        site.device(
                                "duplicateSignal" + n, types.get(n / 2), 10 + n * 10, 0, true, 4);
                        site.device(
                                "duplicateJoint" + n,
                                SignalModule.INSULATOR,
                                10 + n * 10,
                                0,
                                true,
                                -4);
                        site.device(
                                "unsupported" + n,
                                SignalModule.AXLE_COUNTER,
                                10 + n * 10,
                                0,
                                true,
                                6);
                    }
                });
        helper.runAtTickTime(
                240,
                () -> {
                    for (int n = 0; n < types.size() * 2; n++) {
                        site.require(
                                site.point("duplicateSignal" + n) == null,
                                "duplicate same signal rejected " + n);
                        site.require(
                                site.point("duplicateJoint" + n) == null,
                                "duplicate same insulation rejected " + n);
                        site.require(
                                site.point("unsupported" + n) == null,
                                "unrelated axle counter rejected " + n);
                        site.require(
                                identities.get("first" + n).equals(site.point("first" + n).id)
                                        && identities
                                                .get("second" + n)
                                                .equals(site.point("second" + n).id),
                                "failed placements preserve original points " + n);
                    }
                    String key = "first" + (types.indexOf(SignalModule.SHUNT_SIGNAL) * 2);
                    var marker = (ShuntSignal) site.point(key);
                    var be =
                            (ShuntSignalBlockEntity) site.level.getBlockEntity(site.sites.get(key));
                    var item = SignalModule.SHUNT_SIGNAL.getBlock().getEntry().asItem();
                    site.require(
                            item instanceof TrackTargetingBlockItem
                                    && BuiltInRegistries.ITEM
                                            .getKey(item)
                                            .toString()
                                            .equals("kuayue:shunt_signal"),
                            "independent track-targeting item");
                    var drops =
                            Block.getDrops(be.getBlockState(), site.level, be.getBlockPos(), be);
                    site.require(
                            drops.size() == 1
                                    && drops.getFirst().is(item)
                                    && drops.getFirst().getCount() == 1,
                            "breaking a shunt signal returns its own item");
                    var style = be.getBehaviour(SignalConfigurationBehaviour.TYPE);
                    site.require(
                            style.preset == SignalConfiguration.Preset.SHUNT,
                            "unique shunt editor");
                    site.require(
                            marker.configuration().columns().getFirst().codes().equals("B A"),
                            "lunar white above blue");
                    var edited = SignalConfiguration.Preset.SHUNT.templates.get(1).layout();
                    marker.levels(java.util.Map.of("A", 100));
                    style.apply(edited);
                    site.require(marker.levels().getOrDefault("A", 0) == 100, "mast edit extinguished signal");
                    var saved = new net.minecraft.nbt.CompoundTag();
                    var palette = new com.simibubi.create.content.trains.graph.DimensionPalette();
                    marker.write(saved, site.level.registryAccess(), palette);
                    saved.getCompound("Installation").putString("Columns", "damaged");
                    var restored = new ShuntSignal();
                    restored.read(saved, site.level.registryAccess(), false, palette);
                    site.require(!restored.installationValid(), "corrupt layout accepted");
                    var roundTrip = new net.minecraft.nbt.CompoundTag();
                    restored.write(roundTrip, site.level.registryAccess(), palette);
                    site.require(saved.get("Installation").equals(roundTrip.get("Installation")),
                            "stored layout replaced before repair");
                    restored.configuration(edited);
                    site.require(restored.installationValid(), "manual repair failed");
                    var map = CreateSurveyRails.capture(site.target(key).determineGraphLocation());
                    var numbered = SurveySignalNumbers.rename(map, marker.id, "D1");
                    var gate =
                            numbered.gates.stream()
                                    .filter(g -> g.id().equals(marker.id))
                                    .findFirst()
                                    .orElseThrow();
                    site.require(
                            gate.configuration().equals(edited),
                            "real TEP supplies edited lamps and post");
                    site.require(
                            gate.kind() == SurveyRails.SignalKind.SHUNT && !gate.boundary(),
                            "shunt is not an exit or survey cut");
                    site.require(
                            SurveySignalNumbers.label(gate).equals("调车-D1"),
                            "independent survey number");
                    site.require(
                            numbered.gates.stream()
                                            .filter(g -> g.kind() == SurveyRails.SignalKind.SHUNT)
                                            .count()
                                    == 2,
                            "both installation orders visible on one paper");
                    site.require(
                            numbered.insulators.stream()
                                    .anyMatch(j -> j.point().equals(gate.point())),
                            "coincident independent joint retained");
                    for (var chunk : site.forced)
                        site.level.setChunkForced(chunk.x, chunk.z, false);
                    helper.succeed();
                });
    }
}
