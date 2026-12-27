package cn.kycraft.kuayue.interlocking.survey;

import cn.kycraft.kuayue.driving.survey.LkjSurveyImport;

import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;
import static org.junit.jupiter.api.Assertions.*;
import java.util.*;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class SurveyDraftTest {
    static SurveyDocument fork() {
        var d = new SurveyDocument(); d.id=UUID.randomUUID();
        var stem = rail("stem","a","j",0,10); var left=rail("left","j","b",10,20); var right=rail("right","j","c",10,20);
        d.map=new SurveyRails(List.of(stem,left,right),List.of(new Gate(stem.point(0),false,SignalKind.EXIT),new Gate(left.point(10),true,SignalKind.EXIT),new Gate(right.point(10),true,SignalKind.EXIT)),Set.of("stem+>left+","stem+>right+"));
        var stock=new Stock();stock.name="I";stock.point=stem.point(5);stock.pins=List.of(stock.point);stock.path=List.of(new Leg("stem",0,10));d.stocks.add(stock);
        var route=new Route(new RouteService(UUID.randomUUID(),RouteService.Direction.DOWN,0));route.adopted=new RoutePlan();route.adopted.path=List.copyOf(stock.path);var via=new Waypoint(stock.point);via.stock=stock.id;route.adopted.via.add(via);d.routes.add(route);
        return d;
    }
    private static Rail rail(String edge,String a,String b,double x,double y) { return new Rail(edge,a,b,0,10,List.of(new Vec3(x,0,0),new Vec3(y,0,0))); }
    private static Point at(SurveyDocument d,String edge,double p) { return d.map.pointAt(edge,p); }

    @Test void changingAndUndoingDraftNeverChangesArchivedStockOrDependencies() {
        var d=fork();var original=d.copy();var draft=SurveyDraft.stock(d,at(d,"stem",5));
        draft.select(at(d,"left",5));assertEquals(d,original);assertTrue(draft.complete());
        assertTrue(draft.undo());assertEquals(List.of(new Leg("stem",0,10)),draft.path());assertEquals(d,original);
        draft.select(at(d,"right",5));var committed=draft.commit(d,"3道");
        assertEquals(d,original);assertEquals(d.stocks.getFirst().id,committed.document.stocks.getFirst().id);
        assertEquals("3道",committed.document.stocks.getFirst().name);assertTrue(committed.document.routes.getFirst().pending());
    }
    @Test void unconnectedAndOutsideClicksDoNotChangeDraft() {
        var d=fork();var draft=SurveyDraft.stock(d,at(d,"stem",5));var before=draft.path();
        assertEquals("未测绘",draft.select(new Point("missing",0,Vec3.ZERO)));assertEquals(before,draft.path());
        draft.select(at(d,"stem",5));assertEquals(before,draft.path());
    }
    @Test void stockMayBeSavedExplicitlyIncompleteAndKeepsItsIdentity() {
        var d=fork();var draft=SurveyDraft.stock(d,at(d,"stem",5));assertFalse(draft.complete());
        var saved=draft.commit(d,"未完股道");assertFalse(saved.document.stocks.getFirst().pending);
        assertEquals(d.stocks.getFirst().id,saved.document.stocks.getFirst().id);
    }
    @Test void concurrentChangesRejectCommitWithoutOverwriting() {
        var d=fork();var draft=SurveyDraft.stock(d,at(d,"stem",5));d.stocks.getFirst().name="其他玩家改名";
        assertThrows(IllegalArgumentException.class,()->draft.commit(d,"覆盖"));assertEquals("其他玩家改名",d.stocks.getFirst().name);
    }
    @Test void wheelSelectsActionsWithoutExecutingAndUndoReturnsToSelect() {
        var d=fork();var session=new StockSurvey(d.id);session.draft=SurveyDraft.stock(d,at(d,"stem",5));
        session.draft.select(at(d,"left",5));var path=session.draft.path();session.cycle(1);
        assertEquals(SurveyToolState.Action.UNDO,session.action);assertEquals(path,session.draft.path());
        session.action(null);assertEquals(SurveyToolState.Action.SELECT,session.action);assertEquals(1,session.draft.path().size());
        session.cycle(-1);assertNotNull(session.draft);session.action(null);assertNull(session.draft);assertFalse(d.routes.getFirst().pending());
    }
    @Test void finishAndCancelNamingRetainsSameDraft() {
        var d=fork();var session=new StockSurvey(d.id);session.draft=SurveyDraft.stock(d,at(d,"stem",5));
        var draft=session.draft;session.cycle(1);session.cycle(1);assertSame(draft,session.draft);
        session.action(null);assertSame(draft,session.draft);assertEquals(d.stocks.getFirst().path,session.draft.path());
        session.answer(null,"dismiss","",session.dialogToken());assertSame(draft,session.draft);
        assertEquals(SurveyToolState.Action.SELECT,session.action);
    }
    @Test void fieldMainlineAlwaysAsksForServiceEvenWithAPreviousDirection() {
        var d = LkjStockImportTest.papers(180).getFirst();
        d.selection.line = d.lines.getFirst().id();
        d.selection.direction = RouteService.Direction.UP;
        var session = new StockSurvey(d.id);
        session.selectTool(SurveyToolState.Tool.MAINLINE.ordinal());
        var location = at(d, "s0", 90);
        var before = d.copy();
        session.select(null, new StationSheet(d), location);
        assertTrue(session.editor);
        assertEquals(location, session.target);
        assertNull(session.draft);
        assertTrue(session.operation.rows().isEmpty());
        assertEquals(before, d);
    }

    @Test void mainlineConnectsChosenStockWithoutChoosingParallelShortestStock() {
        var d=LkjStockImportTest.papers(180).getFirst();d.selection.line=d.lines.getFirst().id();d.selection.direction=RouteService.Direction.DOWN;
        var draft=SurveyDraft.mainline(d,at(d,"s0",90));var before=d.copy();
        draft.select(at(d,"join0",30));draft.select(at(d,"join1",10));
        assertTrue(draft.complete());var saved=draft.commit(d,"");assertEquals(before,d);
        var route=saved.visit(false);assertNotNull(route);assertTrue(route.path().stream().anyMatch(l->l.edge().equals("s0")));
        assertTrue(route.path().stream().noneMatch(l->l.edge().equals("m0")));
    }
    @Test void incompleteMainlineCannotCommitAndOppositeServicesAreIndependent() {
        var d=LkjStockImportTest.papers(180).getFirst();d.selection.line=d.lines.getFirst().id();d.selection.direction=RouteService.Direction.UP;
        var down=d.routes.getFirst().copy();var draft=SurveyDraft.mainline(d,at(d,"s0",90));
        assertThrows(IllegalArgumentException.class,()->draft.commit(d,""));
        draft.select(at(d,"join1",10));draft.select(at(d,"join0",30));
        var saved=draft.commit(d,"");assertEquals(down,saved.document.routes.stream().filter(r->r.service.direction()==RouteService.Direction.DOWN).findFirst().orElseThrow());
        assertEquals("join1",saved.visit(false).path().getFirst().edge());
    }
    @Test void ambiguousConnectionRequiresAnExplicitBranchRatherThanTheShortestPath() {
        var d=fork();
        var stem=d.map.rails.getFirst();
        var left=rail("left","j","merge",10,20);
        var right=new Rail("right","j","merge",0,30,List.of(new Vec3(10,0,0),new Vec3(20,0,0)));
        var tail=rail("tail","merge","end",20,30);
        d.map=new SurveyRails(List.of(stem,left,right,tail),
                List.of(new Gate(stem.point(0),true,SignalKind.ENTRY),new Gate(tail.point(10),false,SignalKind.ENTRY)),
                Set.of("stem+>left+","stem+>right+","left+>tail+","right+>tail+"));
        d.selection.line=d.routes.getFirst().service.line();
        var draft=SurveyDraft.mainline(d,stem.point(5));var initial=draft.path();
        assertTrue(draft.select(tail.point(10)).contains("多条"));assertEquals(initial,draft.path());
        draft.select(right.point(15));assertTrue(draft.complete(),"chosen branch fills the remaining unique connection to entry boundary");
        draft.select(tail.point(10));assertTrue(draft.complete());
        assertTrue(draft.path().stream().anyMatch(l->l.edge().equals("right")));
        assertTrue(draft.path().stream().noneMatch(l->l.edge().equals("left")));
    }

    @Test void reopeningSavedBranchCanUndoAndReplaceItWithoutReplacingStockIdentity() {
        var d=fork();var first=SurveyDraft.stock(d,at(d,"stem",5));first.select(at(d,"left",5));
        var saved=first.commit(d,"I").document;var original=saved.copy();
        var edit=SurveyDraft.stock(saved,at(saved,"stem",5));assertTrue(edit.undo());
        edit.select(at(saved,"right",5));assertEquals(original,saved);
        var changed=edit.commit(saved,"I").document.stocks.getFirst();
        assertEquals(saved.stocks.getFirst().id,changed.id);
        assertTrue(changed.path.stream().anyMatch(l->l.edge().equals("right")));
        assertTrue(changed.path.stream().noneMatch(l->l.edge().equals("left")));
    }

    @Test void serverRefusesContextReplacementWhileAStockDraftExists() {
        var d=fork();var session=new StockSurvey(d.id);session.tool=SurveyToolState.Tool.STOCK;
        var draft=SurveyDraft.stock(d,at(d,"stem",5));session.draft=draft;
        session.selectTool(SurveyToolState.Tool.MAINLINE.ordinal());
        assertEquals(0,session.dialogToken());
        session.openEditor(null);
        assertTrue(session.editor);
        assertSame(draft,session.draft);
        session.closeEditor();
        assertFalse(session.editor);
        assertSame(draft,session.draft);assertEquals(SurveyToolState.Tool.STOCK,session.tool);
        assertNull(session.target);
    }

    @Test void selectingAnActionDoesNotExecuteItUntilConfirmed() {
        var d=fork();var session=new StockSurvey(d.id);session.tool=SurveyToolState.Tool.STOCK;
        session.draft=SurveyDraft.stock(d,at(d,"stem",5));var draft=session.draft;
        session.selectAction(SurveyToolState.Action.FINISH.ordinal(),false,null);
        assertEquals(0,session.dialogToken());assertSame(draft,session.draft);
        session.selectAction(SurveyToolState.Action.FINISH.ordinal(),true,null);
        assertTrue(session.dialogToken()>0);assertSame(draft,session.draft);
        session.answer(null,"dismiss","",session.dialogToken());
        session.selectAction(SurveyToolState.Action.CANCEL.ordinal(),false,null);assertSame(draft,session.draft);
        session.selectAction(SurveyToolState.Action.CANCEL.ordinal(),true,null);assertNull(session.draft);
        assertFalse(d.routes.getFirst().pending());
    }

}
