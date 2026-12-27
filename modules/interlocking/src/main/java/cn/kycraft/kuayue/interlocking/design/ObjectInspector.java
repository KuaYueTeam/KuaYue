package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.*;

import java.util.Locale;
import java.util.Map;

/** Properties of the selected station object and its route conflicts. */
final class ObjectInspector {
    private final DesignLayout ui;

    ObjectInspector(DesignLayout ui) {
        this.ui = ui;
    }

    void draw() {
        var p = ui.project;
        String id = ui.selected;
        var d = p.objects.get(id);
        if (d == null) return;
        var w = p.plan.ways.get(id);
        if (d.kind() == Kind.AREA) {
            long count =
                    p.plan.ways.values().stream()
                            .filter(
                                    r ->
                                            r.area().equals(id)
                                                    && (r.block()
                                                            || p.enabledRoutes.contains(r.id())))
                            .count();
            boolean station =
                    p.plan.areaKinds.get(id) == AreaKind.STATION;
            ui.label(station ? count + " 条进路" : count + " 个闭塞分区");
            if (ui.root.modes.active() == DesignModes.Mode.DESIGN) ui.button("新建总线", ui.wiring::create);
            ui.button(station ? "查看进路" : "查看闭塞分区", () -> ui.filter(station ? Kind.ROUTE : Kind.BLOCK));
            ui.button("查看信号机", () -> ui.filter(Kind.SIGNAL));
            ui.button("查看绝缘区段", () -> ui.filter(Kind.TRACK));
            return;
        }
        if (w != null) {

            ui.label(String.format(Locale.ROOT, "%.1f m    %d 个区段", w.length(), w.tracks().size()));
            if (!w.block()) {
                ui.button("删除进路", ui::deleteRoute);
            }
            var others =
                    p.plan.ways.values().stream()
                            .filter(
                                    a ->
                                            (a.block() || p.enabledRoutes.contains(a.id()))
                                                    && a.from().equals(w.from())
                                                    && a.to().equals(w.to()))
                            .toList();
            if (others.size() > 1) {
                ui.options(
                        others.stream().map(a -> a.id()).toList(),
                        id,
                        k -> {
                            var way = p.plan.ways.get(k);
                            return (p.basic(k) ? "基本 " : "经由 ")
                                    + Math.round(way.length())
                                    + " m · "
                                    + way.points().keySet().stream()
                                            .map(p::name)
                                            .reduce((a, b) -> a + " " + b)
                                            .orElse("");
                        },
                        ui::select);
                if (!w.block() && !p.basic(id)) ui.button("用作基本进路", () -> ui.edit(() -> p.makeBasic(id)));
            }
            if (p.plan.incompleteWays.contains(id)) ui.label("缺少转辙机，补装后更新测绘图");
            for (var e : p.plan.wayExits.getOrDefault(id, Map.of()).entrySet()) {
                var fork = p.plan.measured.get(e.getKey());
                if (fork.exits().size() > 2) ui.label("经由 " + fork.outlet(e.getValue()) + " 方向");
            }
            if (!w.points().isEmpty()) ui.label("经由道岔");
            w.points()
                    .forEach(
                            (point, arm) ->
                                    ui.label(
                                            p.name(point)
                                                    + (p.normal(point).equals(arm)
                                                            ? "  定位"
                                                            : "  反位")));
            ui.label("沿途区段");
            for (String t : w.tracks()) {
                String part =
                        cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.key(
                                "part/" + id + "/" + t);
                if (p.partWays.containsKey(part))
                    ui.button(
                            p.name(t) + " · 通过与释放",
                            () -> {
                                ui.select(part);
                            });
                else ui.button(p.name(t), () -> ui.select(t));
            }
            if (w.block()) {
                for (String prev : p.plan.next(id, false))
                    ui.button("后方 " + p.name(prev), () -> ui.select(prev));
                for (String next : p.plan.next(id, true))
                    ui.button("前方 " + p.name(next), () -> ui.select(next));
            } else ui.button("查看冲突", this::conflicts);
            return;
        }
        switch (d.kind()) {
            case SIGNAL -> {
                if (p.plan.external.contains(id)) ui.label("邻端信号机 · 只读");

                for (var route : p.plan.ways.values())
                    if ((route.block() || p.enabledRoutes.contains(route.id()))
                            && route.from().equals(id))
                        ui.button(p.name(route.id()), () -> ui.select(route.id()));
            }
            case POINTS -> {
                ui.label("定位走向");
                var choices = p.plan.arms.get(id);
                if (!choices.isEmpty())
                    ui.options(
                            choices,
                            p.normal(id),
                            arm ->
                                    p.plan.machineSlots.containsKey(id)
                                            ? p.bladeName(id, arm)
                                            : p.name(
                                                    p.plan.ways.values().stream()
                                                            .filter(
                                                                    a ->
                                                                            arm.equals(
                                                                                    a.points()
                                                                                            .get(
                                                                                                    id)))
                                                            .findFirst()
                                                            .orElseThrow()
                                                            .id()),
                            arm -> ui.edit(() -> DesignOperations.setNormal(p, id, arm)));
                var value = p.edits.frog.getOrDefault(id, 0);
                ui.button(
                        "辙叉号数 · " + (value == 0 ? "未填" : value),
                        () ->
                                ui.prompt(
                                        "辙叉号数",
                                        value == 0 ? "" : String.valueOf(value),
                                        text -> {
                                            if (!text.matches("[0-9]{1,3}"))
                                                throw new IllegalArgumentException("请输入道岔号数");
                                            ui.edit(
                                                    () ->
                                                            p.edits.frog.put(
                                                                    id, Integer.parseInt(text)));
                                        }));
            }
            case SIGNAL_SECTION -> {
                ui.label("拖入绝缘区段 · " + p.members(id).size() + " 段");
                for (var track : p.members(id))
                    ui.button("移除 " + p.name(track), () -> ui.edit(() -> p.member(id, track)));
            }
            case TRACK -> {
                var section = p.sectionOf.get(id);
                if (section != null) ui.button("发码 · " + p.name(section), () -> ui.select(section));
                for (String joint : p.plan.joints(id))
                    ui.button("边界 " + p.name(joint), () -> ui.select(joint));
            }
            case JOINT -> {
                for (String t : p.plan.of(Kind.TRACK))
                    if (p.plan.joints(t).contains(id)) ui.button(p.name(t), () -> ui.select(t));
            }
            case BUTTON, COMBINATION -> {}
            default -> {
                if (p.edits.groups.containsKey(id)) {
                    ui.label("点击加入或移除成员");
                    for (var member : p.eligible(id))
                        ui.button(
                                (p.members(id).contains(member) ? "[√] " : "[  ] ")
                                        + p.name(member),
                                () -> ui.edit(() -> p.member(id, member)));
                } else
                    for (var member : p.members(id)) ui.button(p.name(member), () -> ui.select(member));
            }
        }
    }

    private void conflicts() {
        var p = ui.project;
        var id = ui.selected;
        ui.inspector.clearAllScrollViewChildren();
        ui.backToRoute.setDisplay(true);
        ui.inspector.verticalScroller.setValue(0f);
        var conflicts = p.conflicts(id);
        if (conflicts.isEmpty()) ui.label("无冲突");
        conflicts.forEach(
                (to, why) -> {
                    ui.label(p.name(to));
                    for (String reason : why) ui.label("  " + reason);
                });
        var choices = p.enabledRoutes.stream().filter(a -> !a.equals(id)).toList();
        if (!choices.isEmpty()) {
            ui.label("整条敌对 · 点击切换");
            ui.options(
                    choices,
                    "",
                    a ->
                            p.name(a)
                                    + (p.edits.enemies.contains(InterlockingProject.pair(a, id))
                                            ? " √"
                                            : ""),
                    a -> ui.edit(() -> p.enemy(id, a)));
        }
    }
}
