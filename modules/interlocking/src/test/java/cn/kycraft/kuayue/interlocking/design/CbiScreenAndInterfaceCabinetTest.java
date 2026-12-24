package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.InterlockingProject.Page;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.Op;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.Value;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.Value.*;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.design.CbiScreenLayout.ButtonWidget;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.PointPort;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.PortBindingDescriptor;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.ResolutionStatus;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.Role;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.SectionPort;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.SignalPort;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.ZonePort;
import cn.kycraft.kuayue.interlocking.signal.turnout.PointMachine;
import cn.kycraft.kuayue.interlocking.survey.Station6502Test;
import cn.kycraft.kuayue.interlocking.survey.SurveyDocument;
import cn.kycraft.kuayue.storage.VfsWorkVolume;
import cn.kycraft.lattice.core.vfs.VfsPath;
import cn.kycraft.lattice.core.vfs.VirtualFileSystem;
import cn.kycraft.lattice.core.vfs.backend.DirectoryVfs;
import cn.kycraft.lattice.core.vfs.backend.InMemoryVfs;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.*;

/**
 * Step 3 & Step 4 acceptance suite covering A1–A8:
 * standalone CBI screen VFS design, hot-attach identity audit, double-turnout rename resilience,
 * custom permission non-bypass, real UU lamp feedback, TD5 removal & latch retention, and
 * per-section ZRA+SGA emergency release through the 6502 interface cabinet.
 */
class CbiScreenAndInterfaceCabinetTest {
    @TempDir Path tempDir;

    private static List<SurveyDocument> qingheSurveyOnly() throws Exception {
        return RelayPlantTest.station("清河列车进路").sheets;
    }

    private static InterlockingProject buildQinghe6502() throws Exception {
        var src = new InterlockingProject(qingheSurveyOnly(), new InterlockingProject.Edits());
        for (var g : src.station.ends.keySet()) {
            src.station.configure(
                    g,
                    new StationDesign.Profile(
                            StationDesign.LineLayout.DOUBLE,
                            StationDesign.Use.BOTH,
                            StationDesign.BlockEquipment.AUTO_FOUR,
                            StationDesign.Detection.TRACK_CIRCUIT,
                            StationDesign.BlockMode.AUTOMATIC,
                            false,
                            false));
        }
        new StationDiff(src).apply();
        var generated = Station6502.generate(src, Station6502Test.standardPacks()).project();
        return DesignFiles.decode(DesignFiles.encode(generated));
    }

    private record Rig(
            RelayPlant plant,
            RelayPlant.Unit desk,
            RelayPlant.Unit firstRack,
            InterfaceCabinet6502.Bridge cabinet) {}

    private static Rig installPlantWithCabinet(InterlockingProject p, RelayPlan plan) {
        var plant = new RelayPlant(UUID.randomUUID(), "清河", "minecraft:overworld", plan);
        var td = plan.panels.getFirst();
        var origin = BlockPos.ZERO;
        var front = Direction.SOUTH;
        var desk =
                plant.install(
                        RelayPlant.Kind.DESK,
                        origin,
                        front,
                        PanelSurface.width(td),
                        PanelSurface.height(td));
        RelayPlant.Unit firstRack = null;
        for (int r = 0; r < plan.racks; r++) {
            var rack = plant.install(RelayPlant.Kind.RACK, origin.north(3 + r * 3), front, 2, 3);
            if (firstRack == null) {
                firstRack = rack;
                plant.link(desk, rack, false);
            } else {
                plant.link(firstRack, rack, false);
            }
        }
        var frame = plant.install(RelayPlant.Kind.FRAME, origin.east(6), front, 2, 3);
        plant.link(firstRack, frame, false);
        for (String id : plan.terminals) {
            plant.bind(frame, id);
        }
        for (var s : plan.list) plant.sim.insert(s, true);
        var cabinet = new InterfaceCabinet6502.Bridge(UUID.randomUUID(), "清河接口柜", () -> plant);
        cabinet.bindToRack(plant, firstRack);
        return new Rig(plant, desk, firstRack, cabinet);
    }

    private static void wireSimulatedField(
            InterlockingProject p,
            RelayPlant plant,
            Map<String, PointMachine> motors,
            Map<String, Map<String, Integer>> levels,
            String frozenSignalId,
            boolean[] freeze) {
        plant.sim.lamps.forEach(
                (id, cmd) -> {
                    if (freeze != null && freeze[0] && id.equals(frozenSignalId)) return;
                    var lamps = levels.computeIfAbsent(id, k -> new HashMap<>());
                    var live = new LinkedHashSet<String>();
                    cmd.forEach(
                            (key, mode) -> {
                                int lvl =
                                        RelayField.level(
                                                lamps.getOrDefault(key, 0), !"灭".equals(mode));
                                lamps.put(key, lvl);
                                if (RelayField.ok(lvl)) live.add(key);
                            });
                    var pins = p.schema(id).signalFeedback(live);
                    if (!LampFeed.matches(cmd, live)) pins.put("开放", false);
                    pins.forEach((pin, v) -> plant.sim.input(id, pin, Value.of(v)));
                });
    }

    private static void connectAllTerminals(InterlockingProject p, RelayPlant plant) {
        for (String id : plant.plan.terminals) {
            p.schema(id).initialFeedback().forEach((k, v) -> plant.sim.input(id, k, Value.of(v)));
        }
    }

    private static String roleKey(InterlockingProject p, String instanceId, String roleId) {
        var tmpl = p.edits.templates.get(p.edits.instances.get(instanceId).template());
        return tmpl.roles.entrySet().stream()
                .filter(r -> roleId.equals(r.getValue().id()))
                .map(Map.Entry::getKey)
                .findFirst()
                .orElseThrow();
    }

    private static Map<String, String> qByTrack(InterlockingProject p) {
        var map = new LinkedHashMap<String, String>();
        for (var id : p.edits.instances.keySet()) {
            if (!"Q".equals(p.combinations.templateCode(id))) continue;
            String host =
                    p.edits.instances.get(id).children().get(roleKey(p, id, "host")).target();
            map.put(host, id);
        }
        return map;
    }

    private static boolean coilUp(RelayPlant plant, String owner, String member) {
        var sockets = plant.plan.sockets.get(new Page(owner, member));
        if (sockets != null && !sockets.isEmpty()) {
            return plant.sim.up.get(sockets.getFirst().index());
        }
        return plant.sim.memory.getOrDefault(new Page(owner, member).id(), OFF) == ON;
    }

    @Test
    void a1_independentScreenDesignAndVfsRoundTrip() throws Exception {
        // Pure survey input: no Td5Layout, no Station6502, no 6502 project.
        var sheets = qingheSurveyOnly();
        var layout = CbiScreenLayout.generate(sheets, Set.of(), "清河独立 CBI 画面");
        assertFalse(layout.pages().isEmpty());
        var page = layout.pages().getFirst();
        assertFalse(page.sections().isEmpty());
        assertFalse(page.points().isEmpty());
        assertFalse(page.signals().isEmpty());
        assertFalse(page.buttons().isEmpty());
        assertFalse(layout.referencedPorts().isEmpty());

        // Edits: rename title, move a widget, hide a widget, toggle read-only, add a custom button.
        var firstBtn = page.buttons().getFirst();
        var customBtn =
                new ButtonWidget(
                        "custom:1",
                        "备用按钮",
                        firstBtn.port(),
                        120,
                        120,
                        false,
                        false,
                        false,
                        true);
        var edited =
                layout.withTitle("清河复示屏")
                        .withReadOnly(true)
                        .moveWidget(page.pageId(), firstBtn.widgetId(), 321.5, 222.5)
                        .setWidgetVisible(page.pageId(), firstBtn.widgetId(), false)
                        .addButtonWidget(page.pageId(), customBtn);

        assertTrue(edited.readOnly());
        assertEquals("清河复示屏", edited.title());
        assertEquals(
                321.5,
                edited.pages().getFirst().buttons().stream()
                        .filter(b -> b.widgetId().equals(firstBtn.widgetId()))
                        .findFirst()
                        .orElseThrow()
                        .x());
        assertFalse(
                edited.pages().getFirst().buttons().stream()
                        .filter(b -> b.widgetId().equals(firstBtn.widgetId()))
                        .findFirst()
                        .orElseThrow()
                        .visible());

        // VFS round-trip on both InMemoryVfs and DirectoryVfs.
        try (var mem = new InMemoryVfs("test:cbi-mem");
                var dir = new DirectoryVfs("test:cbi-dir", tempDir)) {
            for (var vfs : List.<VirtualFileSystem>of(mem, dir)) {
                var volume = new VfsWorkVolume(UUID.randomUUID(), vfs);
                CbiScreenLayout.exportToVolume(volume, "清河主屏", edited);
                assertTrue(vfs.isRegularFile(VfsPath.of(CbiScreenCodec.path("清河主屏"))));
                assertEquals(List.of("清河主屏"), CbiScreenCodec.listVolume(volume));
                var restored = CbiScreenCodec.readFromVolume(volume, "清河主屏");
                assertEquals(edited, restored);
            }
        }

        // NBT round-trip and multi-panel persistence in InterlockingProject.Edits alongside panels.
        assertEquals(edited, CbiScreenCodec.decodeNbt(CbiScreenCodec.encodeNbt(edited)));
        var proj = buildQinghe6502();
        int originalPanels = proj.edits.panels.size();
        assertTrue(originalPanels > 0);
        proj.edits.cbiScreens.put("main", layout);
        proj.edits.cbiScreens.put("repeater", edited);
        var reopened = DesignFiles.decode(DesignFiles.encode(proj));
        assertEquals(originalPanels, reopened.edits.panels.size());
        assertEquals(layout, reopened.edits.cbiScreens.get("main"));
        assertEquals(edited, reopened.edits.cbiScreens.get("repeater"));
    }

    @Test
    void a2AndA3_hotAttachIdentityCheckDoubleTurnoutRenameAndMismatchRejection()
            throws Exception {
        var sheets = qingheSurveyOnly();
        var pureScreen = CbiScreenLayout.generate(sheets, Set.of(), "清河热接入画面");

        var project = buildQinghe6502();
        var plan = new RelayPlan(project);
        var rig = installPlantWithCabinet(project, plan);
        var cabinet = rig.cabinet();

        assertTrue(cabinet.hostOnline());
        assertEquals("6502_INTERFACE", cabinet.hostKind());

        // Zero port audit errors when attaching pure-survey screen to existing unmodified 6502 plant.
        var issues = cabinet.auditScreenPorts(pureScreen.referencedPorts());
        assertTrue(issues.isEmpty(), () -> "Expected clean hot-attach audit, got: " + issues);

        // Sync double-turnout pairings from the host onto the independent screen layout.
        var synced = pureScreen.syncTurnoutGroups(cabinet.availablePorts());
        var pairedBinding =
                cabinet.availablePorts().stream()
                        .filter(
                                b ->
                                        b.primaryPort() instanceof PointPort p
                                                && p.role() == Role.CA
                                                && b.memberForks().size() == 2)
                        .findFirst()
                        .orElseThrow();
        var it = pairedBinding.memberForks().iterator();
        String forkA = it.next();
        String forkB = it.next();
        var widgetA =
                synced.pages().getFirst().points().stream()
                        .filter(w -> w.forkId().equals(forkA))
                        .findFirst()
                        .orElseThrow();
        assertEquals(Set.of(forkA, forkB), widgetA.groupForks());

        // Rename both turnouts in a recompiled 6502 plant: UUID anchor still resolves identically.
        String area = project.sheets.getFirst().id().toString();
        var renamedEdits = project.edits.copy();
        renamedEdits.names.put(forkA, "甲1#");
        renamedEdits.names.put(forkB, "甲3#");
        var renamedPlan = new RelayPlan(new InterlockingProject(project.sheets, renamedEdits));
        var renamedRig = installPlantWithCabinet(project, renamedPlan);
        assertTrue(
                renamedRig.cabinet().auditScreenPorts(pureScreen.referencedPorts()).isEmpty());
        assertEquals(
                Set.of(forkA, forkB),
                PortBindingDescriptor.resolve(
                                renamedRig.cabinet().availablePorts(),
                                new PointPort(area, forkB, Role.CA))
                        .binding()
                        .memberForks());

        // Wrong UUID yields MISSING; mismatched zone fork set yields MISMATCH.
        String badUuid = UUID.randomUUID().toString();
        var badSigIssues =
                cabinet.auditScreenPorts(List.of(new SignalPort(area, badUuid, Role.LA)));
        assertEquals(1, badSigIssues.size());
        assertEquals(ResolutionStatus.MISSING, badSigIssues.getFirst().status());

        var validZone =
                cabinet.availablePorts().stream()
                        .filter(
                                b ->
                                        b.primaryPort() instanceof ZonePort z
                                                && z.role() == Role.ZRA
                                                && !b.memberForks().isEmpty())
                        .findFirst()
                        .orElseThrow();
        var wrongForks = new TreeSet<>(validZone.memberForks());
        wrongForks.add(badUuid);
        var mismatchIssues =
                cabinet.auditScreenPorts(List.of(new ZonePort(area, wrongForks, Role.ZRA)));
        assertEquals(1, mismatchIssues.size());
        assertEquals(ResolutionStatus.MISMATCH, mismatchIssues.getFirst().status());
    }

    @Test
    void a4AndA5_customPermissionNotBypassedAndPrefixComboTriggersZrj() throws Exception {
        var project = buildQinghe6502();
        var area = project.sheets.getFirst().id().toString();

        // Pick X LA button and find the Op.BIND page feeding X's head (LXZ) and its paired @LAJ aux.
        String xLaKey =
                project.panelElements.entrySet().stream()
                        .filter(e -> "X LA".equals(e.getValue().name()))
                        .findFirst()
                        .orElseThrow()
                        .getKey();
        var allProjectPages = new HashSet<>(project.pages());
        Page targetPage = null;
        String headOwner = null;
        int readNodeId = -1;
        for (var pg : project.pages()) {
            var inst = project.edits.instances.get(pg.owner());
            if (inst == null) continue;
            String candidateOwner = null;
            for (var child : inst.children().entrySet()) {
                if (CombinationTemplate.binding(child.getKey()).equals(pg.member())) {
                    candidateOwner = child.getValue().target();
                    break;
                }
            }
            if (candidateOwner == null) continue;
            var g = project.graph(pg);
            for (var n : g.nodes) {
                if (n.op == Op.READ && xLaKey.equals(n.target) && "按下".equals(n.port)) {
                    targetPage = pg;
                    headOwner = candidateOwner;
                    readNodeId = n.id;
                    break;
                }
            }
            if (targetPage != null) break;
        }
        assertNotNull(targetPage, "Expected a binding page reading X LA");
        assertNotNull(headOwner, "Expected targetPage to bind X's head combination");
        String foundLajOwner = null;
        if (allProjectPages.contains(new Page(headOwner, "@LAJ"))) {
            foundLajOwner = headOwner;
        } else {
            for (var e : project.edits.instances.entrySet()) {
                if (!allProjectPages.contains(new Page(e.getKey(), "@LAJ"))) continue;
                final String targetHead = headOwner;
                boolean linksHead =
                        e.getValue().children().values().stream()
                                .anyMatch(link -> targetHead.equals(link.target()));
                if (linksHead) {
                    foundLajOwner = e.getKey();
                    break;
                }
            }
        }
        assertNotNull(foundLajOwner, "Expected paired @LAJ combination for X");
        final String lajOwner = foundLajOwner;

        // Add a custom permission logic page (@ALLOW_OP, Op.RESULT) driven by a maintained key,
        // AND-ed in front of X LA so neither TD5 nor the interface cabinet can bypass it.
        String allowBtnKey =
                cn.kycraft.kuayue.interlocking.plan.Td5Layout.elementId(
                        area, "custom", "ALLOW_OP_BTN");
        project.edits.panels
                .get(area)
                .elements()
                .put(
                        allowBtnKey,
                        new cn.kycraft.kuayue.interlocking.plan.Td5Layout.Element(
                                "自定义许可",
                                cn.kycraft.kuayue.interlocking.plan.Td5Layout.Role.BUTTON,
                                "custom",
                                true));
        project.rebuild();
        var allowPage =
                project.create(targetPage.owner(), "ALLOW_OP", "自定义许可", false);
        var allowGraph = project.graph(allowPage).copy();
        var allowRead = allowGraph.add(Op.READ, allowBtnKey, "按下", 0, 0);
        allowGraph.output().sources.set(0, allowRead.id);
        project.edits.graphs.put(allowPage.id(), allowGraph);

        var g = project.graph(targetPage).copy();
        var oldReadId = readNodeId;
        var allowNode = g.add(Op.READ, allowPage.owner(), allowPage.member(), 0, 0);
        var andNode = g.add(Op.AND, "", "", 0, 0);
        g.wire(oldReadId, andNode, 0);
        g.wire(allowNode.id, andNode, 1);
        for (var n : g.nodes) {
            if (n.id == oldReadId || n.id == andNode.id) continue;
            for (int i = 0; i < n.sources.size(); i++) {
                if (n.sources.get(i) == oldReadId) n.sources.set(i, andNode.id);
            }
        }
        project.edits.graphs.put(targetPage.id(), g);
        project.rebuild();

        var plan = new RelayPlan(project);
        var rig = installPlantWithCabinet(project, plan);
        var plant = rig.plant();
        var cabinet = rig.cabinet();
        connectAllTerminals(project, plant);

        var xLaPort =
                plan.portBindings().stream()
                        .filter(b -> b.elementKey().equals(xLaKey))
                        .findFirst()
                        .orElseThrow()
                        .primaryPort();

        // Find the relay coil inside lajOwner that X LA energizes (e.g. @LAJ).
        Page lajCoil =
                plan.coils.keySet().stream()
                        .filter(k -> lajOwner.equals(k.owner()) && "@LAJ".equals(k.member()))
                        .findFirst()
                        .orElseGet(
                                () ->
                                        plan.coils.keySet().stream()
                                                .filter(k -> lajOwner.equals(k.owner()))
                                                .findFirst()
                                                .orElseThrow());

        // Settle initial 6502 relays before testing.
        for (int t = 1; t <= 6; t++) plant.tick(t);

        // While @ALLOW_OP is OFF, neither TD5 nor cabinet press may energize LAJ!
        UUID client = UUID.randomUUID();
        assertTrue(cabinet.pressPort(client, xLaPort, 10, true).accepted());
        for (int t = 10; t <= 14; t++) plant.tick(t);
        assertFalse(coilUp(plant, lajCoil.owner(), lajCoil.member()));

        // Also press via TD5 desk path: must be blocked by the exact same custom permission.
        plant.pressTransient(rig.desk().id(), xLaKey, 20, 6, true);
        for (int t = 20; t <= 24; t++) plant.tick(t);
        assertFalse(coilUp(plant, lajCoil.owner(), lajCoil.member()));

        // Grant the custom permission: cabinet press now passes through and energizes LAJ!
        plant.setLatch(rig.desk().id(), allowBtnKey, true);
        for (int t = 26; t <= 29; t++) plant.tick(t);
        assertTrue(cabinet.pressPort(client, xLaPort, 30, true).accepted());
        for (int t = 30; t <= 34; t++) plant.tick(t);
        assertTrue(coilUp(plant, lajCoil.owner(), lajCoil.member()));

        // Verify prefix combo ZRA + X LA synthesizes a 10-tick overlapping pulse and energizes F/@ZRJ.
        var zraBinding =
                plan.portBindings().stream()
                        .filter(b -> b.primaryPort() instanceof ZonePort z && z.role() == Role.ZRA)
                        .findFirst()
                        .orElseThrow();
        var sgaBinding =
                plan.portBindings().stream()
                        .filter(b -> b.primaryPort() instanceof SectionPort && b.requiresSealConfirm())
                        .findFirst()
                        .orElseThrow();
        // Unconfirmed seal combo must return requiresConfirmation=true without firing.
        var unconfirmed =
                cabinet.pressComboPorts(client, zraBinding.primaryPort(), sgaBinding.primaryPort(), 50, false);
        assertFalse(unconfirmed.accepted());
        assertTrue(unconfirmed.requiresConfirmation());

        // Confirmed ZRA + SGA combo drives overlapping 10-tick pulse.
        var confirmed =
                cabinet.pressComboPorts(client, zraBinding.primaryPort(), sgaBinding.primaryPort(), 50, true);
        assertTrue(confirmed.accepted());
        plant.tick(55);
        assertEquals(ON, plant.sim.inputs.get(new Page(zraBinding.elementKey(), "按下")));
        assertEquals(ON, plant.sim.inputs.get(new Page(sgaBinding.elementKey(), "按下")));
        var fOwner =
                plan.coils.keySet().stream()
                        .filter(k -> plan.code(k.owner()).equals("F") && "@ZRJ".equals(k.member()))
                        .map(Page::owner)
                        .findFirst()
                        .orElse(null);
        if (fOwner != null) {
            assertTrue(coilUp(plant, fOwner, "@ZRJ"));
        }
        // Ends cleanly after 10 ticks.
        plant.prepare(60);
        assertEquals(OFF, plant.sim.inputs.get(new Page(zraBinding.elementKey(), "按下")));
        assertEquals(OFF, plant.sim.inputs.get(new Page(sgaBinding.elementKey(), "按下")));

        // Verify client disconnect clears only transient presses and keeps latches untouched.
        var latchPort =
                plan.portBindings().stream()
                        .filter(PortBindingDescriptor::maintained)
                        .findFirst()
                        .orElseThrow()
                        .primaryPort();
        assertTrue(cabinet.setLatchPort(client, latchPort, true).accepted());
        assertTrue(cabinet.pressPort(client, xLaPort, 70, true).accepted());
        cabinet.clientDisconnected(client);
        assertEquals(OFF, plant.sim.inputs.get(new Page(xLaKey, "按下")));
        String latchKey =
                PortBindingDescriptor.resolve(cabinet.availablePorts(), latchPort)
                        .binding()
                        .elementKey();
        assertTrue(plant.isLatched(latchKey));
    }

    @Test
    void a6_qingheReceiveXToS3ReportsDoubleYellowOnlyAfterRealFeedback() throws Exception {
        var p = buildQinghe6502();
        var path =
                p.plan.ways.values().stream()
                        .filter(
                                w ->
                                        "X".equals(p.plan.signals.get(w.from()).number())
                                                && "X3".equals(p.plan.signals.get(w.to()).number()))
                        .findFirst()
                        .orElseThrow();
        String x = path.from();
        var plan = new RelayPlan(p);
        var rig = installPlantWithCabinet(p, plan);
        var plant = rig.plant();
        var cabinet = rig.cabinet();
        connectAllTerminals(p, plant);

        var motors = new LinkedHashMap<String, PointMachine>();
        for (String id : p.plan.arms.keySet()) motors.put(id, new PointMachine());
        var levels = new HashMap<String, Map<String, Integer>>();
        long[] clock = {20};
        boolean[] freezeX = {false};

        Runnable stepOnce =
                () -> {
                    wireSimulatedField(p, plant, motors, levels, x, freezeX);
                    plant.tick(clock[0]++);
                    assertTrue(plant.sim.fault.isEmpty(), plant.sim.fault);
                    motors.forEach(
                            (k, m) -> {
                                m.command(plant.sim.points.getOrDefault(k, 0));
                                m.tick();
                                m.feedback((pin, v) -> plant.sim.input(k, pin, Value.of(v)));
                            });
                };

        for (int t = 0; t < 40; t++) stepOnce.run();

        // Freeze X feedback, then order X -> S3 through the 6502 interface cabinet.
        freezeX[0] = true;
        UUID client = UUID.randomUUID();
        for (String label : List.of("X LA", "S3 LA")) {
            String key =
                    p.panelElements.entrySet().stream()
                            .filter(e -> label.equals(e.getValue().name()))
                            .findFirst()
                            .orElseThrow()
                            .getKey();
            var port =
                    plan.portBindings().stream()
                            .filter(b -> b.elementKey().equals(key))
                            .findFirst()
                            .orElseThrow()
                            .primaryPort();
            assertTrue(cabinet.pressPort(client, port, clock[0], true).accepted());
            for (int t = 0; t < 18; t++) stepOnce.run();
        }

        Map<String, String> cmd = Map.of();
        var commandedLit = new LinkedHashSet<String>();
        for (int t = 0; t < 155; t++) {
            stepOnce.run();
            cmd = plant.sim.lamps.getOrDefault(x, Map.of());
            commandedLit.clear();
            cmd.forEach(
                    (lamp, mode) -> {
                        if (!"灭".equals(mode)) commandedLit.add(lamp);
                    });
            if (commandedLit.size() == 2
                    && commandedLit.stream().allMatch(l -> l.startsWith("U"))) {
                break;
            }
        }
        assertEquals(2, commandedLit.size());

        // Before real feedback arrives, cabinet telemetry MUST NOT report UU or open=ON.
        var before = cabinet.telemetrySnapshot().signal(x).orElseThrow();
        assertFalse(before.aspects().contains("UU"));
        assertNotEquals(ON, before.open());

        // Deliver real proved lamp feedback: now cabinet telemetry reports UU.
        var feedback = p.schema(x).provedAspect(commandedLit, false, cmd);
        feedback.forEach((pin, on) -> plant.sim.input(x, pin, Value.of(on)));
        plant.tick(clock[0]++);
        var after = cabinet.telemetrySnapshot().signal(x).orElseThrow();
        assertTrue(after.online());
        assertEquals(ON, after.valid());
        assertEquals(ON, after.open());
        assertTrue(after.aspects().contains("UU"));
    }

    @Test
    void a7_removeTd5DeskKeepsCabinetRunningAndDisconnectHoldsLatches() throws Exception {
        var p = buildQinghe6502();
        var plan = new RelayPlan(p);
        var rig = installPlantWithCabinet(p, plan);
        var plant = rig.plant();
        var cabinet = rig.cabinet();
        connectAllTerminals(p, plant);

        var latchBinding =
                plan.portBindings().stream()
                        .filter(PortBindingDescriptor::maintained)
                        .findFirst()
                        .orElseThrow();
        var transientBinding =
                plan.portBindings().stream()
                        .filter(b -> !b.maintained() && b.primaryPort() instanceof SignalPort)
                        .findFirst()
                        .orElseThrow();

        UUID client = UUID.randomUUID();
        assertTrue(cabinet.setLatchPort(client, latchBinding.primaryPort(), true).accepted());
        assertTrue(plant.isLatched(latchBinding.elementKey()));

        // Remove TD5 desk completely: interface cabinet continues operating and reading telemetry.
        plant.remove(rig.desk());
        assertTrue(cabinet.hostOnline());
        assertTrue(cabinet.telemetrySnapshot().online());
        assertTrue(cabinet.pressPort(client, transientBinding.primaryPort(), 20, true).accepted());
        assertEquals(ON, plant.sim.inputs.get(new Page(transientBinding.elementKey(), "按下")));
        assertTrue(plant.isLatched(latchBinding.elementKey()));
        assertEquals(ON, plant.sim.inputs.get(new Page(latchBinding.elementKey(), "按下")));

        // Detach interface cabinet too (all operator devices offline): latch stays ON, telemetry UNKNOWN.
        cabinet.detach();
        assertFalse(cabinet.hostOnline());
        assertTrue(plant.isLatched(latchBinding.elementKey()));
        assertEquals(ON, plant.sim.inputs.get(new Page(latchBinding.elementKey(), "按下")));
        var offlineSnap = cabinet.telemetrySnapshot();
        assertFalse(offlineSnap.online());
        assertTrue(
                offlineSnap.signals().stream()
                        .allMatch(s -> !s.online() && s.valid() == UNKNOWN && s.open() == UNKNOWN));

        // NBT save/load preserves maintained latch even with zero operator units connected.
        var reloaded = RelayPlant.load(plant.save());
        assertTrue(reloaded.isLatched(latchBinding.elementKey()));
        assertEquals(ON, reloaded.sim.inputs.get(new Page(latchBinding.elementKey(), "按下")));
    }

    @Test
    void a8_perSectionEmergencyReleaseViaCabinetComboPorts() throws Exception {
        var p = buildQinghe6502();
        var arrival =
                p.plan.ways.values().stream()
                        .filter(
                                w ->
                                        !w.block()
                                                && "X".equals(p.plan.signals.get(w.from()).number())
                                                && "S3"
                                                        .equals(
                                                                p.plan.signals
                                                                        .get(p.plan.terminal(w))
                                                                        .number()))
                        .findFirst()
                        .orElseThrow();
        String x = arrival.from();
        var qMap = qByTrack(p);
        var routeQTracks = arrival.tracks().stream().filter(qMap::containsKey).distinct().toList();
        assertTrue(routeQTracks.size() >= 2);
        String area = p.station.managedStationAreas().getFirst();
        String t1 = routeQTracks.get(0);
        String t2 = routeQTracks.get(1);
        String q1 = qMap.get(t1);
        String q2 = qMap.get(t2);

        var plan = new RelayPlan(p);
        var rig = installPlantWithCabinet(p, plan);
        var plant = rig.plant();
        var cabinet = rig.cabinet();
        connectAllTerminals(p, plant);

        var motors = new LinkedHashMap<String, PointMachine>();
        for (String id : p.plan.arms.keySet()) motors.put(id, new PointMachine());
        var levels = new HashMap<String, Map<String, Integer>>();
        long[] clock = {20};
        boolean[] overrideX = {false};

        Runnable stepOnce =
                () -> {
                    wireSimulatedField(p, plant, motors, levels, x, overrideX);
                    plant.tick(clock[0]++);
                    assertTrue(plant.sim.fault.isEmpty(), plant.sim.fault);
                    motors.forEach(
                            (k, m) -> {
                                m.command(plant.sim.points.getOrDefault(k, 0));
                                m.tick();
                                m.feedback((pin, v) -> plant.sim.input(k, pin, Value.of(v)));
                            });
                };

        for (int t = 0; t < 40; t++) stepOnce.run();

        // Establish and lock route X -> S3 via the interface cabinet.
        UUID client = UUID.randomUUID();
        for (String label : List.of("X LA", "S3 LA")) {
            String key =
                    p.panelElements.entrySet().stream()
                            .filter(e -> label.equals(e.getValue().name()))
                            .findFirst()
                            .orElseThrow()
                            .getKey();
            var port =
                    plan.portBindings().stream()
                            .filter(b -> b.elementKey().equals(key))
                            .findFirst()
                            .orElseThrow()
                            .primaryPort();
            assertTrue(cabinet.pressPort(client, port, clock[0], true).accepted());
            for (int t = 0; t < 18; t++) stepOnce.run();
        }
        for (int t = 0; t < 155; t++) stepOnce.run();
        assertTrue(coilUp(plant, q1, "@QJJ"));
        assertFalse(coilUp(plant, q1, "@SJ"));
        assertTrue(coilUp(plant, q2, "@QJJ"));
        assertFalse(coilUp(plant, q2, "@SJ"));
        assertEquals(p.name(area), cabinet.stationName(area));
        var snapshot = cabinet.telemetrySnapshot();
        for (var id : List.of(t1, t2)) {
            var held =
                    snapshot.sections().stream()
                            .filter(s -> id.equals(s.sectionId()))
                            .findFirst()
                            .orElseThrow();
            assertEquals(ON, held.locked());
            assertEquals(OFF, held.unlocking(), "QJJ picked up on an established route");
        }

        var t1Sga = new SectionPort(area, t1, Role.SGA);
        String f1Id =
                p.edits.instances.get(q1).children().get(roleKey(p, q1, "F")).target();
        String zraKey =
                p.combinations.drivers.getOrDefault(new Page(f1Id, "#ZRA"), List.of()).stream()
                        .flatMap(
                                pg -> {
                                    var dg = p.graph(pg);
                                    int slot = dg.output().bindings.indexOf("#ZRA");
                                    if (slot < 0) return java.util.stream.Stream.empty();
                                    int srcId = dg.output().sources.get(slot);
                                    return dg.nodes.stream()
                                            .filter(n -> n.id == srcId && n.op == Op.READ)
                                            .map(n -> n.target);
                                })
                        .findFirst()
                        .orElseThrow();
        var zraPort =
                plan.portBindings().stream()
                        .filter(b -> b.elementKey().equals(zraKey))
                        .findFirst()
                        .orElseThrow()
                        .primaryPort();

        // Unconfirmed combo must demand seal confirmation.
        var needConfirm = cabinet.pressComboPorts(client, zraPort, t1Sga, clock[0], false);
        assertTrue(needConfirm.requiresConfirmation());

        // 1. X is still open (double yellow): ZRA + t1 SGA MUST NOT unlock t1.
        assertTrue(cabinet.pressComboPorts(client, zraPort, t1Sga, clock[0], true).accepted());
        for (int t = 0; t < 14; t++) stepOnce.run();
        assertTrue(coilUp(plant, q1, "@QJJ"));
        assertFalse(coilUp(plant, q1, "@SJ"));
        assertTrue(coilUp(plant, q2, "@QJJ"));
        assertFalse(coilUp(plant, q2, "@SJ"));

        // 2. X goes dark (no red proof yet): ZRA + t1 SGA MUST STILL NOT unlock t1.
        overrideX[0] = true;
        p.schema(x).signalFeedback(Set.of()).forEach((pin, v) -> plant.sim.input(x, pin, Value.of(v)));
        for (int t = 0; t < 4; t++) stepOnce.run();
        assertTrue(cabinet.pressComboPorts(client, zraPort, t1Sga, clock[0], true).accepted());
        for (int t = 0; t < 14; t++) stepOnce.run();
        assertTrue(coilUp(plant, q1, "@QJJ"));
        assertFalse(coilUp(plant, q1, "@SJ"));

        // 3. Red proof arrives: ZRA + t1 SGA unlocks ONLY t1; t2 remains locked.
        p.schema(x)
                .signalFeedback(Set.of("H"))
                .forEach((pin, v) -> plant.sim.input(x, pin, Value.of(v)));
        for (int t = 0; t < 4; t++) stepOnce.run();
        assertTrue(cabinet.pressComboPorts(client, zraPort, t1Sga, clock[0], true).accepted());
        for (int t = 0; t < 14; t++) stepOnce.run();

        assertFalse(coilUp(plant, q1, "@QJJ"));
        assertTrue(coilUp(plant, q1, "@SJ"), "Pressed section must unlock after red proof");
        assertTrue(coilUp(plant, q2, "@QJJ"), "Adjacent section QJJ must stay ON");
        assertFalse(coilUp(plant, q2, "@SJ"), "Adjacent section must stay locked");
    }
}
