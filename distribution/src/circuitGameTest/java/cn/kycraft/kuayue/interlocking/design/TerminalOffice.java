package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.LogicGraph.Value.*;
import static cn.kycraft.kuayue.interlocking.design.StationDesign.*;

import cn.kycraft.kuayue.content.booking.TerminalPrinter;
import cn.kycraft.kuayue.interlocking.signal.line.TerminalLines;
import cn.kycraft.kuayue.interlocking.survey.*;

import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.*;

import java.io.*;
import java.util.*;

/** Two independent print runs with actual paper, persisted plans, racks and physical TEPs. */
public final class TerminalOffice {
    private final RelayPlant plant;
    private final UUID socket;
    private final RelayPlant.Unit desk;
    private final String reset;
    private final RelayPlan.AxleBinding cabinet;
    private final byte[] before;

    public TerminalOffice(
            GameTestHelper test,
            ServerPlayer player,
            SurveyDocument drawing,
            BlockPos printer,
            UUID id) {
        var level = test.getLevel();
        var raw = new InterlockingProject(List.of(drawing), new InterlockingProject.Edits());
        for (var e : raw.station.ends.values()) {
            var t = raw.station.terminal(e.gate());
            raw.station.configure(
                    e.gate(),
                    t != null && t.id().equals(id)
                            ? new Profile(
                                    LineLayout.SINGLE,
                                    Use.BOTH,
                                    BlockEquipment.D64,
                                    Detection.AXLE_COUNTER,
                                    BlockMode.AUTO_INTERSTATION,
                                    false,
                                    false)
                            : new Profile(
                                    LineLayout.DOUBLE,
                                    Use.BOTH,
                                    BlockEquipment.AUTO_FOUR,
                                    Detection.TRACK_CIRCUIT,
                                    BlockMode.AUTOMATIC,
                                    true,
                                    false));
        }
        raw.normalize();
        InterlockingProject built;
        try {
            built =
                    Station6502.generate(
                                    raw,
                                    TemplateLibrary.builtin(level.getServer().getResourceManager())
                                            .values())
                            .project();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        var device = TerminalPrinter.install(level, printer);
        var tray = device.tray();
        var world = RelayWorld.get(level);
        int prior = world.plants.size();
        tray.setItem(1, new ItemStack(Items.PAPER));
        try {
            RelayEquipment.print(player, drawing.name(), built, device.computer());
            test.fail("accepted one sheet");
        } catch (IllegalArgumentException expected) {
            test.assertTrue(
                    world.plants.size() == prior && tray.getItem(1).getCount() == 1,
                    "paper shortage must not register plant");
        }
        tray.setItem(1, new ItemStack(Items.PAPER, 2));
        RelayEquipment.print(player, drawing.name(), built, device.computer());
        var issued = RelayEquipment.read(tray.getItem(2), "Station");
        test.assertTrue(
                issued != null
                        && issued.equals(RelayEquipment.read(tray.getItem(3), "Station"))
                        && tray.getItem(1).isEmpty(),
                "two drawings, one registered plant");
        var printed = world.plants.remove(issued);
        plant = RelayPlant.load(printed.save());
        socket = id;
        cabinet = plant.plan.axleBindings.getFirst();
        before = RelayPlanCodec.encode(plant.plan).getByteArray("Definition");
        test.assertTrue(
                plant.plan.axleBindings.size() == 1 && cabinet.deviceId().equals(id.toString()),
                "measured head outside station");
        var frame = plant.install(RelayPlant.Kind.FRAME, printer.above(3), Direction.NORTH, 2, 3);
        for (int r = 0; r < plant.plan.racks; r++) {
            var unit =
                    plant.install(
                            RelayPlant.Kind.RACK,
                            printer.above(3).east(5 + r * 4),
                            Direction.NORTH,
                            2,
                            3);
            plant.link(unit, frame, false);
        }
        var board = plant.plan.panels.getFirst();
        desk = plant.install(RelayPlant.Kind.DESK, printer.above(12), Direction.NORTH,
                PanelSurface.width(board), PanelSurface.height(board));
        plant.link(desk, plant.units.values().stream()
                .filter(unit -> unit.kind() == RelayPlant.Kind.RACK).findFirst().orElseThrow(), false);
        var port = plant.plan.portBindings().stream()
                .filter(b -> b.primaryPort().role() == StandardPorts.Role.FLA).findFirst().orElseThrow();
        test.assertTrue(port.requiresSealConfirm(), "reset has to be confirmed at the panel");
        reset = port.elementKey();
        plant.bind(frame, id.toString());
        for (var slot : plant.plan.list) plant.sim.insert(slot, true);
        plant.field.rebind(new FieldIndex(plant.dimension), FieldControl.get(level));
        test.assertTrue(plant.wired(id.toString()), "installed frame resolves measured row");
    }

    private void pressReset(GameTestHelper test, long now) {
        plant.pressTransient(desk.id(), reset, now, 6, false);
        test.assertTrue(!plant.pressed.containsKey(reset), "unconfirmed panel reset must be rejected");
        plant.pressTransient(desk.id(), reset, now, 6, true);
        test.assertTrue(plant.pressed.containsKey(reset), "confirmed panel pulse");
    }

    private static void step(GameTestHelper test, OutsideLines lines, List<RelayPlant> plants, long now) {
        for (var plant : plants) plant.prepare(now);
        lines.transfer(test.getLevel(), plants, now);
        for (var plant : plants) {
            plant.finishTick(now);
            test.assertTrue(plant.sim.fault.isEmpty(), "real rack failure " + plant.sim.fault);
        }
    }

    public void checkPair(GameTestHelper test, TerminalOffice far) {
        var level = test.getLevel();
        var lines = TerminalLines.get(level);
        var left = lines.row(socket);
        var right = lines.row(far.socket);
        var transfer = new OutsideLines();
        var plants = List.of(plant, far.plant);
        long now = level.getGameTime();
        transfer.transfer(level, plants, now);
        test.assertTrue(plant.sim.inputs.get(cabinet.healthyPage()) != ON, "no initial clear");
        var a = lines.head(left);
        var b = lines.head(right);
        for (int i = 0; i < 120; i++) a.onAxlePassage(null, cabinet.intoIntervalPositive());
        pressReset(test, now);
        for (int i = 0; i < 3; i++) step(test, transfer, List.of(plant), ++now);
        test.assertTrue(left.counter().isEmpty() && right.counter().isEmpty(),
                "a broken line cannot commit one origin");
        for (int i = 0; i < 10; i++) step(test, transfer, plants, ++now);
        far.pressReset(test, now);
        for (int i = 0; i < 9; i++) step(test, transfer, plants, ++now);
        test.assertTrue(left.counter().isEmpty() && right.counter().isEmpty(),
                "reconnection cannot replay the previous confirmation");
        // Balanced activity still cancels a pending confirmation.
        a.onAxlePassage(null, cabinet.intoIntervalPositive());
        b.onAxlePassage(null, !far.cabinet.intoIntervalPositive());
        step(test, transfer, plants, ++now);
        pressReset(test, now);
        for (int i = 0; i < 9; i++) step(test, transfer, plants, ++now);
        test.assertTrue(left.counter().isEmpty() && right.counter().isEmpty(),
                "changed readings require fresh confirmations");
        far.pressReset(test, now);
        for (int i = 0; i < 9; i++) step(test, transfer, plants.reversed(), ++now);
        test.assertTrue(
                plant.sim.inputs.get(cabinet.clearPage()) == ON
                        && far.plant.sim.inputs.get(far.cabinet.clearPage()) == ON,
                "two panel confirmations establish a joint origin " + left.status());
        var baseline = left.counter();
        var revision = left.change();
        test.assertTrue(lines.rename(left, "临时方向") && left.change() == revision
                && !baseline.isEmpty() && left.counter().equals(baseline), "rename preserves axle references");
        transfer.transfer(level, plants, ++now);
        test.assertTrue(plant.sim.inputs.get(cabinet.clearPage()) == ON && left.status().contains("净轴 0"),
                "printed wiring stays valid across a local rename");
        for (int i = 0; i < 8; i++) a.onAxlePassage(null, cabinet.intoIntervalPositive());
        transfer.transfer(level, plants, ++now);
        test.assertTrue(
                plant.sim.inputs.get(cabinet.occupiedPage()) == ON
                        && left.status().contains("净轴 8"),
                "net eight");
        pressReset(test, now);
        far.pressReset(test, now);
        for (int i = 0; i < 9; i++) step(test, transfer, plants, ++now);
        test.assertTrue(plant.sim.inputs.get(cabinet.occupiedPage()) == ON
                        && left.counter().getUUID("Epoch").equals(baseline.getUUID("Epoch")),
                "healthy occupied cannot be reset");
        for (int i = 0; i < 6; i++) b.onAxlePassage(null, !far.cabinet.intoIntervalPositive());
        transfer.transfer(level, plants.reversed(), ++now);
        test.assertTrue(right.status().contains("净轴 2"), "net two");
        for (int i = 0; i < 2; i++) b.onAxlePassage(null, !far.cabinet.intoIntervalPositive());
        transfer.transfer(level, plants, ++now);
        test.assertTrue(
                plant.sim.inputs.get(cabinet.clearPage()) == ON && a.forward() + a.reverse() == 129,
                "origin preserves raw totals");
        test.assertTrue(
                Arrays.equals(before, RelayPlanCodec.encode(plant.plan).getByteArray("Definition")),
                "no rewiring of first station");
    }

    public void checkTerminalRemovalRescansOffline(GameTestHelper test, Runnable removeBox) {
        var level = test.getLevel();
        var world = RelayWorld.get(level);
        world.plants.put(plant.id, plant);
        try {
            plant.field.rescan = false;
            test.assertTrue(plant.wired(socket.toString()), "terminal initially bound before removal");
            removeBox.run();
            test.assertTrue(
                    plant.field.rescan,
                    "removing terminal box must trigger RelayWorld.markRescan immediately");
            plant.field.rebind(new FieldIndex(plant.dimension), FieldControl.get(level));
            new OutsideLines().transfer(level, List.of(plant), level.getGameTime() + 1);
            test.assertTrue(
                    !plant.wired(socket.toString()),
                    "terminal must go offline after box removal on next rescan");
            test.assertTrue(
                    plant.sim.inputs.get(cabinet.healthyPage()) != ON
                            && plant.sim.inputs.get(cabinet.clearPage()) != ON,
                    "line-side inputs must go offline after terminal box removal");
        } finally {
            plant.field.control.close();
            world.plants.remove(plant.id);
        }
    }
}
