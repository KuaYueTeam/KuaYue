package cn.kycraft.kuayue.interlocking.signal;

import static cn.kycraft.kuayue.interlocking.signal.SignalModule.*;

import cn.kycraft.kuayue.interlocking.design.TerminalOffice;
import cn.kycraft.kuayue.interlocking.signal.entry.StationEntry;
import cn.kycraft.kuayue.interlocking.signal.line.*;
import cn.kycraft.kuayue.interlocking.survey.PaperAcceptance;

import com.mojang.authlib.GameProfile;

import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.common.util.FakePlayer;

import java.util.*;

public final class TerminalGameTest {
    @net.neoforged.neoforge.gametest.PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 340)
    public static void localTerminalAndLatePeer(GameTestHelper test) {
        var s =
                new StationSurveyGameTest.Site(test, 37000) {
                    @Override
                    BlockPos rail(int x, int lane) {
                        return base.offset(x, 0, lane);
                    }

                    TerminalOffice home;
                    UUID firstId;
                    ItemStack otherHalf, spareForTest;

                    void buildStation(int center) {
                        for (int arm : List.of(-1, 1)) {
                            device(
                                    "exit" + center + arm,
                                    STATION_EXIT,
                                    center + arm * 12,
                                    0,
                                    arm > 0);
                        }
                        device(
                                "outer" + center,
                                STATION_ENTRY,
                                center + (center < 0 ? -28 : 28),
                                0,
                                center < 0);
                    }

                    void joints(int center) {
                        for (int arm : List.of(-1, 1))
                            device(
                                    "stock" + center + arm,
                                    INSULATOR,
                                    center + arm * 12,
                                    0,
                                    arm > 0,
                                    2);
                    }

                    final FakePlayer player =
                            new FakePlayer(
                                    level, new GameProfile(UUID.randomUUID(), "terminal-test"));

                    BlockHitResult hit(BlockPos pos) {
                        player.setPos(pos.getCenter().add(0, 1, 0));
                        return new BlockHitResult(pos.getCenter(), Direction.UP, pos, false);
                    }

                    void select(String label) {
                        var item = player.getMainHandItem();
                        require(
                                item.onItemUseFirst(
                                                new UseOnContext(
                                                        player,
                                                        InteractionHand.MAIN_HAND,
                                                        hit(sites.get(label))))
                                        .consumesAction(),
                                "select " + label);
                    }

                    UUID install(String gate, String head, BlockPos box) {
                        player.setItemInHand(
                                InteractionHand.MAIN_HAND, new ItemStack(TERMINAL_BOX.getEntry()));
                        select(gate);
                        if (head != null) select(head);
                        level.setBlockAndUpdate(box, TERMINAL_BOX.getEntry().defaultBlockState());
                        String key = head != null ? "case" : "case_" + gate;
                        sites.put(key, box);
                        select(key);
                        var loc = target(gate).determineGraphLocation();
                        var edge = loc.graph.getConnection(loc.edge.map(loc.graph::locateNode));
                        var t = InterstationTerminal.measured(edge, (StationEntry) point(gate));
                        require(
                                t != null
                                        && (head == null
                                                ? t.head() == null
                                                : t.head() != null
                                                        && t.head().id().equals(point(head).id)),
                                "surveyed local terminal");
                        return t.id();
                    }

                    void insert(BlockPos box, ItemStack card, boolean spare) {
                        player.setItemInHand(InteractionHand.MAIN_HAND, card);
                        player.setShiftKeyDown(spare);
                        level.getBlockState(box)
                                .useItemOn(
                                        card, level, player, InteractionHand.MAIN_HAND, hit(box));
                        player.setShiftKeyDown(false);
                        require(card.isEmpty(), "module installed");
                    }
                };
        for (int x = -60; x <= 160; x++) s.layStraight(x, 0);
        test.runAtTickTime(
                50,
                () -> {
                    s.device("X", STATION_ENTRY, 15, 0, false);
                    s.buildStation(-17);
                    s.device("A", AXLE_COUNTER, 20, 0, true);
                    s.device("T", PASSING_SIGNAL, 60, 0, true);
                });
        test.runAtTickTime(
                100,
                () -> {
                    s.joints(-17);
                    s.device("joint", INSULATOR, 15, 0, false, 2);
                });
        test.runAtTickTime(
                155,
                () -> {
                    var ca = s.rail(15, 0).above(2).north(4);
                    var caOuter = s.rail(-45, 0).above(2).north(4);
                    var db = TerminalLines.get(s.level);
                    var x = s.install("X", "A", ca);
                    s.install("outer-17", null, caOuter);
                    var a = db.row(x);
                    s.require(
                            a != null && db.head(a) != null && s.point("joint") != null,
                            "insulator and terminal coexist");
                    s.require(db.rename(a, "地狱站"), "local label before the peer exists");
                    var paper = PaperAcceptance.terminalStation(test, s::rail, -17, "AA");
                    s.require(paper.map().gates.stream().anyMatch(g -> g.terminal() != null
                            && x.equals(g.terminal().id()) && g.directionName().equals("地狱站")),
                            "the local TEP supplies the surveyed label");
                    s.home =
                            new TerminalOffice(
                                    test,
                                    s.player,
                                    paper,
                                    ca.above(3),
                                    x);
                    var player = s.player;
                    player.setItemInHand(
                            InteractionHand.MAIN_HAND, new ItemStack(LINE_MODULE.getEntry()));
                    LINE_MODULE.getEntry().use(s.level, player, InteractionHand.MAIN_HAND);
                    var first = player.getMainHandItem().copy();
                    var second =
                            player.getInventory().items.stream()
                                    .skip(1)
                                    .filter(v -> v.is(LINE_MODULE.getEntry()))
                                    .findFirst()
                                    .orElseThrow()
                                    .copy();
                    s.spareForTest = first.copy();
                    s.insert(ca, first, false);
                    s.require(db.peer(a) == null, "no remote at initial commissioning");
                    s.firstId = x;
                    s.otherHalf = second;
                    s.buildStation(117);
                    s.device("S", STATION_ENTRY, 85, 0, true);
                    s.device("B", AXLE_COUNTER, 80, 0, false);
                });
        test.runAtTickTime(205, () -> s.joints(117));
        test.runAtTickTime(
                255,
                () -> {
                    var ca = s.rail(15, 0).above(2).north(4);
                    var cb = s.rail(85, 0).above(2).north(4);
                    var cbOuter = s.rail(145, 0).above(2).north(4);
                    var x = s.firstId;
                    var second = s.otherHalf;
                    var db = TerminalLines.get(s.level);
                    var a = db.row(x);
                    var y = s.install("S", "B", cb);
                    s.install("outer117", null, cbOuter);
                    s.require(db.rename(db.row(y), "随便填"), "independent far-end label");
                    var far =
                            new TerminalOffice(
                                    test,
                                    s.player,
                                    PaperAcceptance.terminalStation(test, s::rail, 117, "BB"),
                                    cb.above(3),
                                    y);
                    s.insert(cb, second.copy(), true);
                    s.require(db.peer(a) == null, "spare is not a peer");
                    s.insert(cb, second, false);
                    s.require(
                            db.connected(a, db.row(y)),
                            "two inward signals and an intermediate passing signal");
                    s.home.checkPair(test, far);
                    s.require(!db.diagnose(a).contains("随便填"), "no peer name in diagnostics");
                    var saved = db.save(new CompoundTag(), s.level.registryAccess());
                    var loaded = TerminalLines.load(saved, s.level.registryAccess());
                    s.require(
                            loaded.connected(loaded.row(x), loaded.row(y))
                                    && loaded.row(x).terminal().directionName().equals("临时方向")
                                    && loaded.row(y).terminal().directionName().equals("随便填"),
                            "reload physical index");
                    var rows = saved.getList("Rows", net.minecraft.nbt.Tag.TAG_COMPOUND);
                    CompoundTag xRow = null;
                    CompoundTag yRow = null;
                    for (int i = 0; i < rows.size(); i++) {
                        var tag = rows.getCompound(i);
                        if (tag.hasUUID("Id")) {
                            var rowId = tag.getUUID("Id");
                            if (x.equals(rowId)) xRow = tag;
                            else if (y.equals(rowId)) yRow = tag;
                        }
                    }
                    s.require(
                            xRow != null && yRow != null && xRow.contains("Working"),
                            "paired terminal rows present in saved archive");
                    yRow.put("Working", xRow.getCompound("Working").copy());
                    var duplicate = TerminalLines.load(saved, s.level.registryAccess());
                    s.require(
                            duplicate.peer(duplicate.row(x)) == null,
                            "two copies of the same half must not connect");
                    s.device("middle", STATION_ENTRY, 45, 0, true);
                });
        test.runAtTickTime(
                305,
                () -> {
                    var ca = s.rail(15, 0).above(2).north(4);
                    var cb = s.rail(85, 0).above(2).north(4);
                    var db = TerminalLines.get(s.level);
                    var x = s.firstId;
                    var a = db.row(x);
                    var y = db.peer(a).id();
                    s.require(
                            s.point("middle") != null && !db.connected(a, db.row(y)),
                            "cannot skip newly built station");
                    s.home.checkTerminalRemovalRescansOffline(
                            test, () -> s.level.removeBlock(ca, false));
                    s.require(
                            db.row(x) == null
                                    && db.peer(db.row(y)) == null
                                    && s.point("X") != null
                                    && s.point("A") != null,
                            "remove only terminal");
                    var replacement = s.install("X", "A", ca);
                    s.require(
                            !x.equals(replacement) && db.row(x) == null,
                            "same position cannot adopt the old plan");
                    var card = s.spareForTest;
                    s.player.setItemInHand(InteractionHand.MAIN_HAND, card);
                    s.level.getBlockState(ca).useItemOn(card, s.level, s.player,
                            InteractionHand.MAIN_HAND, s.hit(ca));
                    s.require(!card.isEmpty() && db.peer(db.row(y)) == null,
                            "stale selection must not insert into the sole replacement row");
                    s.player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                    s.level.getBlockState(ca).useItemOn(ItemStack.EMPTY, s.level, s.player,
                            InteractionHand.MAIN_HAND, s.hit(ca));
                    s.insert(ca, card, false);
                    s.require(db.peer(db.row(y)) == db.row(replacement),
                            "explicit selection enables the new row");
                    s.level.removeBlock(ca, false);
                    s.level.removeBlock(cb, false);
                    s.level.removeBlock(s.rail(-45, 0).above(2).north(4), false);
                    s.level.removeBlock(s.rail(145, 0).above(2).north(4), false);
                    for (var chunk : s.forced) s.level.setChunkForced(chunk.x, chunk.z, false);
                    test.succeed();
                });
    }
}
