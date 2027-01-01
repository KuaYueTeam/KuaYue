package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.StationSheet.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import cn.kycraft.kuayue.interlocking.signal.SignalModule;

import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import com.mojang.authlib.GameProfile;

import cn.kycraft.lattice.core.saved.ScopedNbtSavedData;
import cn.kycraft.lattice.create.content.train.drive.CabCommand;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.*;

import java.nio.file.*;
import java.util.*;

public class MaintainerGameRegression {
    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe")
    public static void heldFileCentreStrokePersistsIndependentRailMarks(GameTestHelper h) throws Exception {
        var player = new FakePlayer(h.getLevel(), new GameProfile(UUID.randomUUID(), "survey-centre"));
        var item = new ItemStack(SignalModule.STATION_PLAN.getEntry());
        var sheet = new StationSheet();
        sheet.id();
        var rails = new ArrayList<Rail>();
        for (int z : List.of(0, 5, 10)) {
            rails.add(new Rail("rail" + z, "a" + z, "b" + z, 0, 20,
                    List.of(new Vec3(0, 64, z), new Vec3(20, 64, z))));
        }
        sheet.document.map = new SurveyRails(rails, List.of(), Set.of());
        sheet.station("星河", "XH");
        sheet.save(item);
        player.setItemInHand(InteractionHand.MAIN_HAND, item);
        var session = StockSurvey.get(player);
        session.openEditor(null);
        var revision = PaperArchive.get(item).revision;
        SurveyEditorActions.handle(player, session, "centres\t0\t7\t6\t正场", revision);
        var saved = StationSheet.of(item);
        h.assertTrue(saved.document.centres.size() == 2 && saved.centreAt(rails.getLast().point(7)).isEmpty(),
                "one gesture marks only the two crossed rails");
        var first = saved.centreAt(rails.getFirst().point(7)).orElseThrow();
        var other = saved.centreAt(rails.get(1).point(7)).orElseThrow();
        h.assertTrue(!first.id.equals(other.id), "each centre has an independent identity");
        SurveyEditorActions.handle(player, session, "centres\t0\t7\t11\t过期", revision);
        h.assertTrue(StationSheet.of(item).document.centres.size() == 2, "a stale gesture cannot extend the stroke");
        var route = new Route(new RouteService(UUID.randomUUID(), false, 0));
        route.adopted = new RoutePlan();
        route.adopted.start = new Waypoint(first.point);
        route.adopted.end = new Waypoint(rails.getFirst().point(20));
        route.adopted.path = List.of(new Leg("rail0", 7, 20));
        saved.document.lines.add(new Line(route.service.line(), "星河线"));
        saved.document.routes.add(route);
        saved.save(item);
        var current = PaperArchive.get(item).revision;
        SurveyEditorActions.handle(player, session, "removeCentre\t" + first.id, current);
        h.assertTrue(StationSheet.of(item).document.centres.size() == 2, "route protects its centre");
        SurveyEditorActions.handle(player, session, "removeRoute\t" + route.id, revision);
        h.assertTrue(StationSheet.of(item).document.routes.size() == 1, "stale deletion rejected");
        SurveyEditorActions.handle(player, session, "removeRoute\t" + route.id, current);
        h.assertTrue(StationSheet.of(item).document.routes.isEmpty(), "remove route by id");
        var scanner = new SurveyScan();
        var scan = scanner.scan(item);
        SurveyEditorActions.handle(player, session, "removeCentre\t" + first.id, PaperArchive.get(item).revision);
        var remaining = StationSheet.of(item).document.centres;
        h.assertTrue(remaining.size() == 1 && remaining.getFirst().id.equals(other.id),
                "removing one centre leaves the other rail intact");
        var printed = StationSheet.of(scanner.print(scan, new ItemStack(Items.PAPER)));
        h.assertTrue(printed.document.centres.size() == 2 && printed.document.centres.stream()
                        .allMatch(c -> c.name.equals("正场") && c.point.at() == 7),
                "printed snapshot retains independent measured positions and labels");
        session.closeEditor();
        h.succeed();
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe")
    public static void surveySealScanAndRevise(GameTestHelper h) throws Exception {
        var player = new FakePlayer(h.getLevel(), new GameProfile(UUID.randomUUID(), "survey-desk"));
        var work = new ItemStack(SignalModule.STATION_PLAN.getEntry());
        var sheet = new StationSheet();
        sheet.id();
        var track = new Rail("desk", "a", "b", 0, 10, List.of(new Vec3(0, 64, 0), new Vec3(10, 64, 0)));
        sheet.document.map = new SurveyRails(List.of(track), List.of(), Set.of());
        sheet.station("星河", "XH");
        sheet.save(work);
        player.setItemInHand(InteractionHand.MAIN_HAND, work);
        var session = StockSurvey.get(player);
        session.openEditor(null);
        SurveyEditorActions.handle(player, session, "stock\t0\t4", PaperArchive.get(work).revision);
        h.assertTrue(session.draft != null, "select from physical drawing");
        session.closeEditor();
        var desk = new PaperMenu(player, PaperMenu.Kind.DESK);
        desk.slot(1).set(new ItemStack(Items.PAPER));
        desk.action(player, "seal", "");
        var sealed = desk.slot(2).remove(1);
        var original = StationSheet.of(sealed).snapshot();
        h.assertTrue(original.sealed && !PaperArchive.id(work).equals(PaperArchive.id(sealed))
                && original.id.equals(sheet.id()) && original.station.equals(sheet.document.station)
                && original.stocks.isEmpty() && session.draft != null, "snapshot excludes live operation");
        var scanner = new SurveyScan();
        byte[] scan = scanner.scan(work);
        session.openEditor(null);
        SurveyEditorActions.handle(player, session, "name\tIG", PaperArchive.get(work).revision);
        h.assertTrue(StationSheet.of(work).document.stocks.size() == 1, "work can be edited after sealing");
        var print = scanner.print(scan, new ItemStack(Items.PAPER));
        h.assertTrue(StationSheet.of(print).document.equals(original)
                && !PaperArchive.id(print).equals(PaperArchive.id(work)), "scan and print stay fixed");
        player.setItemInHand(InteractionHand.MAIN_HAND, sealed);
        var readOnly = StockSurvey.get(player);
        readOnly.openEditor(null);
        SurveyEditorActions.handle(player, readOnly, "station\t改名\tGM", PaperArchive.get(sealed).revision);
        desk = new PaperMenu(player, PaperMenu.Kind.DESK);
        desk.action(player, "clear", "");
        h.assertTrue(StationSheet.of(sealed).document.equals(original), "sealed original is read-only");
        desk.slot(1).set(new ItemStack(Items.PAPER));
        desk.action(player, "revise", "");
        var revised = desk.slot(2).remove(1);
        var revision = StationSheet.of(revised);
        h.assertTrue(!revision.document.sealed && original.id.equals(revision.id())
                && original.station.equals(revision.document.station)
                && !PaperArchive.id(revised).equals(PaperArchive.id(sealed)), "independent revision, same station and sheet");
        revision.station("修订", "XD");
        revision.save(revised);
        h.assertTrue(StationSheet.of(sealed).document.equals(original), "revising never changes original");
        h.succeed();
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe")
    public static void blankPaperCopy(GameTestHelper h) {
        var player = new FakePlayer(h.getLevel(), new GameProfile(UUID.randomUUID(), "audit-copy"));
        player.setItemInHand(
                InteractionHand.MAIN_HAND, new ItemStack(SignalModule.STATION_PLAN.getEntry()));
        var menu = new PaperMenu(player, PaperMenu.Kind.DESK);
        menu.slot(1).set(new ItemStack(Items.PAPER));
        // A normal available button must not throw for a normal blank drawing.
        menu.action(player, "copy", "");
        h.assertTrue(
                menu.slot(2).getItem().is(SignalModule.STATION_PLAN.getEntry()),
                "blank copy is produced");
        h.assertTrue(menu.slot(1).getItem().isEmpty(), "copy consumes one paper");
        h.assertTrue(
                PaperArchive.id(menu.slot(2).getItem()) == null, "blank copy needs no archive");
        h.succeed();
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe")
    public static void shortDisplayIdsAreNotStationIdentity(GameTestHelper h) {
        var items = new ArrayList<ItemStack>();
        for (int i = 1; i <= 2; i++) {
            var sheet = new StationSheet();
            sheet.id();
            sheet.document.station = new UUID(i, 0xABCDEF);
            sheet.document.stationCode = "S" + i;
            sheet.document.name = "Independent station " + i;
            sheet.document.map = new SurveyRails(List.of(), List.of(), Set.of());
            var item = new ItemStack(SignalModule.STATION_PLAN.getEntry());
            sheet.save(item);
            items.add(item);
        }
        var network = new PaperNetwork(items);
        System.out.println("MAINTAINER_AUDIT short IDs: " + network.conflicts());
        h.assertTrue(
                network.conflicts().isEmpty(),
                "different full UUIDs and station codes must not conflict solely on display"
                        + " suffix");
        h.succeed();
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 100)
    public static void tdsOwnsBrakingWhileSelected(GameTestHelper h) {
        var level = h.getLevel();
        var pos = new BlockPos(6400, 128, 0);
        var bodyChunk = new net.minecraft.world.level.ChunkPos(pos);
        level.setChunkForced(bodyChunk.x, bodyChunk.z, true);
        var block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("simurail:physics_bogey"));
        h.assertTrue(block != Blocks.AIR, "installed Simurail required");
        level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(pos, block.defaultBlockState());
        level.setBlockAndUpdate(pos.above(), Blocks.REDSTONE_BLOCK.defaultBlockState());
        var body =
                dev.ryanhcode.sable.api.SubLevelAssemblyHelper.assembleBlocks(
                        level,
                        pos,
                        java.util.List.of(pos, pos.above()),
                        new dev.ryanhcode.sable.companion.math.BoundingBox3i(pos, pos.above()));
        var activeBogey = new PhysicsBogeyBlockEntity[1];
        h.runAtTickTime(
                12,
                () -> {
                    var bogey =
                            body.getPlot().getLoadedChunks().stream()
                                    .flatMap(c -> c.getChunk().getBlockEntities().values().stream())
                                    .filter(b -> b instanceof PhysicsBogeyBlockEntity)
                                    .map(b -> (PhysicsBogeyBlockEntity) b)
                                    .findFirst()
                                    .orElseThrow();
                    activeBogey[0] = bogey;
                    var group = bogey.getGroup();
                    float nativeBrake = bogey.getGroupBrakeStrength();
                    h.assertTrue(
                            nativeBrake == 1,
                            "precondition: vanilla Simurail redstone brake is fully applied");
                    var ownership =
                            cn.kycraft.lattice.create.compat.drive.ExternalTrainCarriers.ownership(bogey);
                    h.assertTrue(ownership != null, "Native physical carriage ownership required");
                    var controls = ownership.getFirst().drivingControl().at(ownership.getSecond());
                    var cab = UUID.randomUUID();
                    controls.submit(cab, new CabCommand(CabCommand.Reverser.FORWARD, 4, 4, 4));
                    controls.select(cab);
                });
        h.runAtTickTime(
                14,
                () -> {
                    float tdsBrake = activeBogey[0].getGroupBrakeStrength();
                    h.assertTrue(
                            tdsBrake == 0,
                            "TDS must own the brake after its selected cab input phase");
                    dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level)
                            .removeSubLevel(
                                    body,
                                    dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason
                                            .REMOVED);
                    level.setChunkForced(bodyChunk.x, bodyChunk.z, false);
                    h.succeed();
                });
    }

    static final class Payload extends SavedData {
        static final Factory<Payload> FACTORY =
                new Factory<>(Payload::new, (t, r) -> new Payload(), null);

        @Override
        public CompoundTag save(CompoundTag t, HolderLookup.Provider p) {
            t.putInt("value", 42);
            return t;
        }
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe")
    public static void storageRemovalSurvivesReload(GameTestHelper h) throws Exception {
        var dir = Files.createTempDirectory("maintainer-storage-audit-");
        var store =
                new ScopedNbtSavedData<Payload>(
                        "documents",
                        Payload.FACTORY,
                        dir,
                        h.getLevel().registryAccess(),
                        h.getLevel().getServer().getFixerUpper());
        var file = dir.resolve("documents/known.dat");
        var root = new CompoundTag();
        root.put("data", new CompoundTag());
        NbtUtils.addCurrentDataVersion(root);
        NbtIo.writeCompressed(root, file);
        h.assertTrue(store.get("known") != null, "precondition: native .dat file can be read");
        h.assertTrue(
                store.getAllSavedNames().equals(List.of("known")),
                "native .dat records are enumerated");
        store.get("known").setDirty();
        store.save(
                dir,
                h.getLevel().registryAccess()); // Queue a real NeoForge write before removing it.
        store.remove("known");
        h.assertTrue(
                store.get("known") == null && store.getAllSavedNames().isEmpty(),
                "tombstone hides pending removal");
        store.save(dir, h.getLevel().registryAccess());
        var reopened =
                new ScopedNbtSavedData<Payload>(
                        "documents",
                        Payload.FACTORY,
                        dir,
                        h.getLevel().registryAccess(),
                        h.getLevel().getServer().getFixerUpper());
        boolean revived = reopened.get("known") != null;
        System.out.println("MAINTAINER_AUDIT removed storage revives=" + revived);
        h.assertTrue(!revived && !Files.exists(file), "removal survives reload and queued writes");
        store.computeIfAbsent("known").setDirty();
        store.save(dir, h.getLevel().registryAccess());
        net.neoforged.neoforge.common.IOUtilities.waitUntilIOWorkerComplete();
        h.assertTrue(Files.exists(file), "removed key can be recreated");
        store.remove("known");
        store.computeIfAbsent("known");
        store.save(dir, h.getLevel().registryAccess());
        net.neoforged.neoforge.common.IOUtilities.waitUntilIOWorkerComplete();
        h.assertTrue(Files.exists(file), "recreation cancels an unsaved removal");
        Files.delete(file);
        Files.delete(file.getParent());
        Files.delete(dir);
        h.succeed();
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe")
    public static void branchExtensionAndCorrectionInvalidateRoutes(GameTestHelper h) {
        var player = new FakePlayer(h.getLevel(), new GameProfile(UUID.randomUUID(), "stock-edit"));
        var stem =
                new Rail("stem", "a", "j", 0, 10, List.of(new Vec3(0, 64, 0), new Vec3(10, 64, 0)));
        var left =
                new Rail(
                        "left", "j", "b", 0, 10, List.of(new Vec3(10, 64, 0), new Vec3(20, 64, 0)));
        var right =
                new Rail(
                        "right",
                        "j",
                        "c",
                        0,
                        10,
                        List.of(new Vec3(10, 64, 0), new Vec3(10, 64, 10)));
        var map =
                new SurveyRails(
                        List.of(stem, left, right),
                        List.of(),
                        Set.of("stem+>left+", "stem+>right+"));
        var sheet = new StationSheet();
        sheet.id();
        sheet.document.map = map;
        var stock = add(sheet.document.stocks, new Stock());
        stock.name = "I";
        stock.point = stem.point(5);
        stock.pins = List.of(stem.point(5));
        stock.path = List.of(new Leg("stem", 0, 10));
        var route =
                add(
                        sheet.document.routes,
                        new Route(new RouteService(UUID.randomUUID(), false, 0)));
        route.adopted = new RoutePlan();
        var pin = add(route.adopted.via, new Waypoint());
        pin.stock = stock.id;
        route.adopted.path = List.of(new Leg("stem", 0, 10), new Leg("right", 0, 10));
        working(route).preview = List.copyOf(route.adopted.path);
        var item = new ItemStack(SignalModule.STATION_PLAN.getEntry());
        sheet.save(item);
        var draft = SurveyDraft.stock(sheet.document, stem.point(5));
        draft.select(left.point(5));
        h.assertTrue(
                draft.path().stream().anyMatch(l -> l.edge().equals("left")),
                "branch changed draft");
        h.assertTrue(
                !route.pending() && pathOf(stock).size() == 1,
                "draft did not alter saved stock or dependent route");
        draft.undo();
        draft.select(right.point(5));
        h.assertTrue(
                draft.path().stream().anyMatch(l -> l.edge().equals("right")),
                "undo permits another branch");
        var committed = draft.commit(sheet.document, "I");
        h.assertTrue(
                committed.document.routes.getFirst().pending(),
                "commit invalidates dependent route");
        h.assertTrue(
                committed.document.stocks.getFirst().id.equals(stock.id),
                "edit preserves physical stock identity");
        h.succeed();
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe")
    public static void heldFileDraftPausesAndLogoutDiscardsOnlyTheDraft(GameTestHelper h) {
        var player =
                new FakePlayer(h.getLevel(), new GameProfile(UUID.randomUUID(), "draft-lifetime"));
        var sheet = new StationSheet();
        sheet.id();
        var rail =
                new Rail(
                        "lifetime",
                        "a",
                        "b",
                        0,
                        10,
                        List.of(new Vec3(0, 64, 0), new Vec3(10, 64, 0)));
        sheet.document.map = new SurveyRails(List.of(rail), List.of(), Set.of());
        var item = new ItemStack(SignalModule.STATION_PLAN.getEntry());
        sheet.save(item);
        player.setItemInHand(InteractionHand.MAIN_HAND, item);
        var session = StockSurvey.get(player);
        session.openEditor(null);
        long revision = PaperArchive.get(item).revision;
        SurveyEditorActions.handle(player, session, "stock\t0\t5", revision);
        var draft = session.draft;
        SurveyEditorActions.handle(player, session, "range", revision);
        h.assertTrue(draft != null && session.draft == draft && session.editor,
                "server rejects a context replacement while the draft exists");
        session.closeEditor();
        var original = StationSheet.of(item).snapshot();
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        StockSurvey.sync(player);
        player.setItemInHand(InteractionHand.MAIN_HAND, item.copy());
        h.assertTrue(
                StockSurvey.get(player).draft == draft,
                "same archive resumes after putting file away");
        var other = new ItemStack(SignalModule.STATION_PLAN.getEntry());
        new StationSheet().save(other);
        player.setItemInHand(InteractionHand.MAIN_HAND, other);
        h.assertTrue(
                StockSurvey.get(player).draft == null, "another file does not receive the draft");
        player.setItemInHand(InteractionHand.MAIN_HAND, item);
        StockSurvey.logout(
                new net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent(
                        player));
        h.assertTrue(StockSurvey.get(player).draft == null, "logout discards online draft");
        h.assertTrue(
                original.equals(StationSheet.of(item).snapshot()),
                "pause and logout leave the saved file intact");
        h.succeed();
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe")
    public static void populatedAtlasKeepsAllInferredConnections(GameTestHelper h) {
        int stations = 128;
        var line = UUID.randomUUID();
        var items = new ArrayList<ItemStack>();
        // 128 measured stations, 127 automatic intervals, actual paths and calibrations.
        for (int i = 0; i < stations * 2 - 1; i++) {
            var sheet = new StationSheet();
            sheet.id();
            String edge = "atlas-" + i;
            var rail =
                    new Rail(
                            edge,
                            "n" + i,
                            "n" + (i + 1),
                            0,
                            100,
                            List.of(new Vec3(i * 100, 64, 0), new Vec3((i + 1) * 100, 64, 0)));
            var start =
                    i % 2 == 0 && i > 0
                            ? new Point(
                                    edge,
                                    0,
                                    rail.xyz(0),
                                    new Point("atlas-" + (i - 1), 100, rail.xyz(0)).key())
                            : rail.point(0);
            var end =
                    i % 2 == 0 && i < stations * 2 - 2
                            ? new Point(
                                    edge,
                                    100,
                                    rail.xyz(100),
                                    new Point("atlas-" + (i + 1), 0, rail.xyz(100)).key())
                            : rail.point(100);
            sheet.document.map =
                    new SurveyRails(
                            List.of(rail),
                            List.of(
                                    new Gate(start, true, SignalKind.ENTRY),
                                    new Gate(end, false, SignalKind.ENTRY)),
                            Set.of());
            if (i % 2 == 0) {
                sheet.document.station = UUID.randomUUID();
                sheet.document.stationCode = "S" + i;
            }
            sheet.document.lines.add(new Line(line, "Populated atlas"));
            var route = add(sheet.document.routes, new Route(new RouteService(line, false, 0)));
            if (i % 2 == 0) {
                route.adopted = new RoutePlan();
                route.adopted.start = new Waypoint(start);
                route.adopted.end = new Waypoint(end);
                route.adopted.path = List.of(new Leg(edge, 0, 100));
            }
            var mark = add(route.mileage, new MileageMark());
            mark.point = rail.point(50);
            mark.millimetres = i * 100000L + 50000;
            var item = new ItemStack(SignalModule.STATION_PLAN.getEntry());
            sheet.save(item);
            items.add(item);
        }
        long began = System.nanoTime();
        var network = new PaperNetwork(items);
        double millis = (System.nanoTime() - began) / 1_000_000d;
        System.out.println(
                "MAINTAINER_POPULATED_ATLAS sheets="
                        + items.size()
                        + " visits="
                        + network.visits().size()
                        + " build_ms="
                        + millis);
        h.assertTrue(
                network.conflicts().isEmpty(),
                "populated atlas is unambiguous: " + network.conflicts());
        h.assertTrue(
                network.links().size() == stations - 1,
                "every adjacent station pair is connected: " + network.links().size());
        h.assertTrue(
                network.visits().size() == items.size(), "one effective route per measured sheet");
        h.succeed();
    }
}
