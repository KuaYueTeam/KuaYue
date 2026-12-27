package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.plan.*;
import cn.kycraft.kuayue.interlocking.survey.*;

import net.minecraft.nbt.*;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.*;

class RelayPlantTest {
    static InterlockingProject station(String name) throws Exception {
        var file = Path.of("src/test/resources/fixtures/qinghe/" + name + ".nbt");
        var p =
                cn.kycraft.kuayue.interlocking.design.HistoricalDesignFixture.read(
                        NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()));
        var sheet = p.sheets.getFirst();
        for (var g : sheet.map().gates)
            if (g.entry() && g.terminal() == null)
                CorridorFixtures.wire(sheet, g.number(), null);
        var panel =
                Td5Layout.generate(
                        sheet, p.plan, p.edits.names, p.edits.paired, null, Map.of());
        p.edits.panels.put(panel.area(), panel);
        return new InterlockingProject(p.sheets, p.edits);
    }

    @Test
    void qinghe() throws Exception {
        for (String name : List.of("清河列车进路", "清河调车与二方向")) {
            var p = station(name);
            var plan = new RelayPlan(p);
            var addresses = new HashSet<String>();
            for (var s : plan.list) {
                assertTrue(addresses.add(s.address()));
                assertTrue(s.layer() >= 1 && s.layer() <= 10 && s.hole() >= 1 && s.hole() <= 10);
            }
            System.out.println(
                    name
                            + " "
                            + plan.list.size()
                            + " relays "
                            + plan.coils.size()
                            + " originals "
                            + plan.racks
                            + " racks "
                            + plan.outputs.size()
                            + " outputs");
            assertTrue(plan.list.stream().anyMatch(s -> s.label().equals("XJJ")));
            assertTrue(
                    plan.modules.entrySet().stream()
                            .anyMatch(
                                    e ->
                                            plan.code(e.getKey()).equals("LXZ")
                                                    && e.getValue().size() > 10));
            for (var module : plan.modules.values()) {
                int top = module.getFirst().layer();
                for (int n = 0; n < module.size(); n++) {
                    assertEquals(module.getFirst().rack(), module.get(n).rack());
                    assertEquals(top - n / 10, module.get(n).layer());
                    assertEquals(n % 10 + 1, module.get(n).hole());
                }
            }
            var sim = new RelayRuntime(plan);
            sim.installed.set(0, plan.list.size());
            Arrays.fill(sim.islands, 0);
            for (var key : plan.terminals) sim.endpoints.put(key, 0);
            for (int i = 0; i < 5; i++) sim.tick(i);
            assertEquals("", sim.fault);
            assertEquals(plan.list, new RelayPlan(DesignFiles.decode(DesignFiles.encode(p))).list);
        }
    }

    @Test
    void unplugDoesNotMakeBackContactAndDelaysSurviveReload() throws Exception {
        var p = station("清河列车进路");
        String area = p.sheets.getFirst().id().toString();
        var src = p.create(area, "TSTJ", "受试", true);
        var f = p.create(area, "TFJ", "前接点", false);
        var b = p.create(area, "TBJ", "后接点", false);
        var g = new LogicGraph();
        var high = g.add(Op.TRUE, "", "", 0, 0);
        var out = g.add(Op.STATE, area, src.member(), 100, 0);
        out.setDelayTicks = 4;
        g.wire(high.id, out, 0);
        p.edits.graphs.put(src.id(), g);
        for (var k : List.of(f, b)) {
            g = new LogicGraph();
            var tap = g.add(Op.READ, area, src.member(), 0, 0);
            if (k.equals(b)) {
                var n = g.add(Op.NOT, "", "", 40, 0);
                g.wire(tap.id, n, 0);
                tap = n;
            }
            out = g.add(Op.RESULT, area, k.member(), 100, 0);
            g.wire(tap.id, out, 0);
            p.edits.graphs.put(k.id(), g);
        }
        var plan = new RelayPlan(p);
        var plant = new RelayPlant(UUID.randomUUID(), "清河", "test", plan);
        var s = plan.sockets.get(src).getFirst();
        int forward = plan.sockets.get(f).getFirst().index(),
                reverse = plan.sockets.get(b).getFirst().index();
        assertEquals(RelayPlan.Type.DELAY, s.type());
        for (int i = 0; i <= s.rack(); i++)
            plant.install(
                    RelayPlant.Kind.RACK,
                    new net.minecraft.core.BlockPos(i * 3, 70, 10),
                    net.minecraft.core.Direction.SOUTH,
                    2,
                    3);
        var cabinet =
                plant.units.values().stream()
                        .filter(u -> u.number() == s.rack())
                        .findFirst()
                        .orElseThrow();
        for (var socket : plan.list)
            if (socket.rack() == s.rack()) plant.insert(cabinet, socket.type());
        var full = plant;
        assertThrows(
                IllegalArgumentException.class, () -> full.insert(cabinet, RelayPlan.Type.NORMAL));
        plant.tick(15);
        assertTrue(plant.sim.up.get(reverse));
        assertFalse(plant.sim.up.get(forward));
        plant = RelayPlant.load(plant.save());
        plant.tick(17);
        assertTrue(plant.sim.up.get(reverse));
        plant.tick(18);
        plant.tick(19);
        assertTrue(plant.sim.up.get(forward));
        assertFalse(plant.sim.up.get(reverse));
        var hit =
                net.minecraft.world.phys.Vec3.atLowerCornerOf(cabinet.origin())
                        .add((s.hole() - .5) * .2, .21 + (s.layer() - 1) * .26, 1);
        assertEquals(s, plant.take(cabinet, hit));
        plant.tick(20);
        assertFalse(plant.sim.up.get(reverse));
        assertFalse(plant.sim.up.get(forward));
        assertEquals(s, plant.insert(cabinet, s.type()));
        plant.tick(21);
        assertTrue(plant.sim.up.get(reverse));
    }

    @Test
    void consoleHarnessAndSleep() throws Exception {
        var p = station("清河列车进路");
        var plan = new RelayPlan(p);
        var plant = new RelayPlant(UUID.randomUUID(), "清河", "test", plan);
        var td = plan.panels.getFirst();
        var pos = net.minecraft.core.BlockPos.ZERO;
        var front = net.minecraft.core.Direction.SOUTH;
        int w = PanelSurface.width(td), h = PanelSurface.height(td);
        assertEquals(
                "需要至少 " + w + "x" + h + " 大小的控制盘",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> plant.install(RelayPlant.Kind.DESK, pos, front, w - 1, h + 3))
                        .getMessage());
        assertThrows(
                IllegalArgumentException.class,
                () -> plant.install(RelayPlant.Kind.DESK, pos, front, w + 1, h - 1));
        var desk = plant.install(RelayPlant.Kind.DESK, pos, front, w, h);
        var a = plant.install(RelayPlant.Kind.RACK, pos.north(3), front, 2, 3);
        var b = plant.install(RelayPlant.Kind.RACK, pos.north(5), front, 2, 3);
        var frame = plant.install(RelayPlant.Kind.FRAME, pos.north(7), front, 2, 3);
        plant.link(desk, a, false);
        plant.link(a, b, false);
        plant.link(b, frame, false);
        var key = plan.terminals.getFirst();
        plant.bind(frame, key);
        assertEquals(plant.sim.islands[0], plant.sim.island(key));
        var cap =
                td.fixtures().stream()
                        .filter(c -> td.elements().get(c.element()).role() == Td5Layout.Role.BUTTON)
                        .findFirst()
                        .orElseThrow();
        assertFalse(
                plant.press(
                                desk,
                                new net.minecraft.world.phys.Vec3(
                                        PanelSurface.of(desk, plan.panels.getFirst())
                                                .x(cap.pos().x()),
                                        1
                                                - PanelSurface.of(desk, plan.panels.getFirst())
                                                        .y(cap.pos().y()),
                                        PanelSurface.FRONT),
                                30)
                        .isBlank());
        var tiles = new RelayTile.DeskTile[w][h];
        for (int x = 0; x < w; x++) for (int y = 0; y < h; y++) {
            tiles[x][y] = new RelayTile.DeskTile();
            assertEquals(RelayTile.make(plant,desk,x,y),tiles[x][y].update(plant,desk,x,y));
        }
        var button = new InterlockingProject.Page(cap.element(), "按下");
        assertEquals(Value.ON, plant.sim.inputs.get(button));
        plant.tick(35);
        assertEquals(Value.ON, plant.sim.inputs.get(button));
        plant.tick(36);
        for (int x = 0; x < w; x++) for (int y = 0; y < h; y++)
            assertEquals(RelayTile.make(plant,desk,x,y),tiles[x][y].update(plant,desk,x,y));
        String dsa =
                td.elements().entrySet().stream()
                        .filter(e -> e.getValue().name().contains("DSA"))
                        .map(Map.Entry::getKey)
                        .findFirst()
                        .orElseThrow();
        plant.actuate(dsa, td.elements().get(dsa), 36);
        assertEquals(Value.OFF, plant.sim.inputs.get(button));
        plant.link(a, b, true);
        assertNotEquals(plant.sim.islands[0], plant.sim.island(key));
        var reload = RelayPlant.load(plant.save());
        assertEquals(2, reload.links.size());
        assertEquals(4, reload.units.size());
        assertEquals(frame.id(), reload.bindings.get(key));
        assertEquals(Set.of(dsa), reload.pressed.keySet());
        reload.actuate(dsa, td.elements().get(dsa), 99);
        assertTrue(reload.pressed.isEmpty());
        assertTrue(reload.tick(100));
        long evals = reload.sim.evaluations;
        for (int i = 101; i < 5101; i++) reload.tick(i);
        assertEquals(evals, reload.sim.evaluations);
        reload.remove(b);
        assertTrue(reload.sim.island(key) < 0);
    }

    @Test
    void brightness() {
        assertFalse(RelayField.ok(29));
        assertTrue(RelayField.ok(30));
        assertEquals(15, RelayField.level(0, true));
        assertEquals(30, RelayField.level(15, true));
        assertEquals(100, RelayField.level(99, true));
        assertEquals(0, RelayField.level(1, false));
    }

    @Test
    void firstSamplesMatchTrialWithAllRelaysPresent() throws Exception {
        for (String name : List.of("清河列车进路", "清河调车与二方向")) {
            var p = station(name);
            var trial = new DesignTrial(p);
            var plan = new RelayPlan(p);
            var sim = new RelayRuntime(plan);
            Arrays.fill(sim.islands, 0);
            sim.installed.set(0, plan.list.size());
            assertTrue(p.check().isEmpty());
            for (var id : plan.terminals) {
                sim.endpoints.put(id, 0);
                p.schema(id)
                        .initialFeedback()
                        .forEach((port, on) -> sim.input(id, port, Value.of(on)));
            }
            for (var id : p.panelElements.keySet()) {
                sim.endpoints.put(id, 0);
                sim.input(id, "按下", Value.OFF);
            }
            var sample =
                    plan.coils.keySet().stream()
                            .filter(
                                    k ->
                                            Set.of(
                                                            "XJJ", "LXJ", "QJ", "GJ", "1LJ", "2LJ",
                                                            "2DQJ", "KJ")
                                                    .contains(plan.title(k)))
                            .toList();
            assertFalse(sample.isEmpty());
            for (int i = 0; i < 5; i++) {
                if (i == 2) {
                    String track = p.plan.of(InterlockingPlan.Kind.TRACK).getFirst();
                    trial.occupation(track, Value.ON);
                    sim.input(track, "占用", Value.ON);
                    sim.input(track, "空闲", Value.OFF);
                }
                sim.tick(i);
                assertEquals("", sim.fault);
                for (var k : sample)
                    assertEquals(
                            trial.current(p, k) == Value.ON,
                            sim.up.get(plan.sockets.get(k).getFirst().index()),
                            p.name(k.owner()) + " " + plan.title(k) + " tick " + i);
                var step = trial.advance(p, "", null);
                assertEquals(step.trackCodes(), sim.codes);
            }
        }
    }

    @Test
    void realPanelButtonFeedsContactsAndReturnsToPanel() throws Exception {
        var p = station("清河列车进路");
        var b = p.edits.panels.values().iterator().next();
        var cap =
                b.fixtures().stream()
                        .filter(c -> b.elements().get(c.element()).role() == Td5Layout.Role.BUTTON)
                        .findFirst()
                        .orElseThrow();
        var aj = p.create(b.area(), "TESTAJ", "按钮继电器", false);
        var g = new LogicGraph();
        var button = g.add(Op.READ, cap.element(), "按下", 0, 0);
        var coil = g.add(Op.RESULT, aj.owner(), aj.member(), 100, 0);
        g.wire(button.id, coil, 0);
        p.edits.graphs.put(aj.id(), g);
        var echo = new LogicGraph();
        var contact = echo.add(Op.READ, aj.owner(), aj.member(), 0, 0);
        var feedback = echo.add(Op.RESULT, cap.element(), "点亮", 100, 0);
        echo.wire(contact.id, feedback, 0);
        p.edits.graphs.put(cap.element() + "/点亮", echo);
        var plan = new RelayPlan(p);
        var socket = plan.sockets.get(aj).getFirst();
        var plant = new RelayPlant(UUID.randomUUID(), "清河", "test", plan);
        var pos = net.minecraft.core.BlockPos.ZERO;
        var face = net.minecraft.core.Direction.SOUTH;
        var desk =
                plant.install(
                        RelayPlant.Kind.DESK,
                        pos,
                        face,
                        PanelSurface.width(b),
                        PanelSurface.height(b));
        var racks = new ArrayList<RelayPlant.Unit>();
        for (int i = 0; i <= Math.max(1, socket.rack()); i++)
            racks.add(plant.install(RelayPlant.Kind.RACK, pos.north(3 + i), face, 2, 3));
        var rack = racks.get(socket.rack());
        plant.link(rack, desk, false);
        var other = racks.get(socket.rack() == 0 ? 1 : 0);
        var bridge = new InterfaceCabinet6502.Bridge(UUID.randomUUID(), "接口柜", () -> plant);
        bridge.bindToRack(plant, other);
        assertNotEquals(plant.unitIslands.get(desk.id()), plant.sourceIsland(bridge.sourceUnitId()));
        plant.sim.insert(socket, true);
        plant.press(
                desk,
                new net.minecraft.world.phys.Vec3(
                        PanelSurface.of(desk, plan.panels.getFirst()).x(cap.pos().x()),
                        1 - PanelSurface.of(desk, plan.panels.getFirst()).y(cap.pos().y()),
                        PanelSurface.FRONT),
                1);
        plant.tick(1);
        assertTrue(plant.sim.up.get(socket.index()));
        assertEquals(1, plant.lights(desk).get(cap.element()));
        assertFalse(plant.sim.panel(plant.sourceIsland(bridge.sourceUnitId())).containsKey(cap.element()));
        plant.link(rack, desk, true);
        plant.tick(2);
        assertTrue(plant.lights(desk).isEmpty());
        assertFalse(plant.sim.up.get(socket.index()));
        plant.link(rack, desk, false);
        plant.tick(3);
        assertTrue(plant.lights(desk).isEmpty(), "reconnection must not replay the disconnected source");
        plant.pressTransient(desk.id(), cap.element(), 3, 6, true);
        plant.tick(3);
        assertEquals(1, plant.lights(desk).get(cap.element()));
        plant.sim.insert(socket, false);
        plant.tick(4);
        assertTrue(plant.lights(desk).isEmpty());
        plant.sim.insert(socket, true);
        plant.tick(5);
        assertEquals(1, plant.lights(desk).get(cap.element()));
        plant.tick(9);
        assertTrue(plant.lights(desk).isEmpty());
    }

    @Test
    void directContactWithoutAnyCoilStillFeedsOutput() throws Exception {
        var base = station("清河列车进路");
        var edits = new InterlockingProject.Edits();
        edits.station.routes = new LinkedHashMap<>();
        var p = new InterlockingProject(base.sheets, edits);
        var signal =
                p.plan.of(InterlockingPlan.Kind.SIGNAL).stream()
                        .filter(k -> p.lamps(k).contains("H") && !p.plan.external.contains(k))
                        .findFirst()
                        .orElseThrow();
        for (var k : p.pages()) {
            if (!p.definition(k).device()) continue;
            var g = new LogicGraph();
            var enabled = g.add(Op.TRUE, "", "", 0, 0);
            var out = g.add(p.definition(k).type(), k.owner(), "output", 100, 0);
            if (out.op == Op.LAMP) out.rule("", "H", enabled.id);
            if (out.op == Op.CODE) out.rule("上行", "LU", enabled.id);
            p.edits.graphs.put(k.id(), g);
        }
        var plan = new RelayPlan(p);
        assertTrue(plan.list.isEmpty());
        var sim = new RelayRuntime(plan);
        sim.islands[0] = 0;
        sim.endpoints.put(signal, 0);
        sim.tick(0);
        assertEquals("亮", sim.lamps.get(signal).get("H"));
        sim.disconnect(signal);
        sim.tick(1);
        assertTrue(sim.lamps.isEmpty());
    }
}
