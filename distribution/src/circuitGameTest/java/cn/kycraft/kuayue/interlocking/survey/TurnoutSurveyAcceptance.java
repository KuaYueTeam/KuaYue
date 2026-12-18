package cn.kycraft.kuayue.interlocking.survey;

import cn.kycraft.kuayue.interlocking.design.*;

import com.simibubi.create.content.trains.graph.TrackGraphLocation;

import java.util.*;

public final class TurnoutSurveyAcceptance {
    private final StationSheet before = new StationSheet();
    private final InterlockingProject project;
    private final InterlockingProject.Page page;
    private final String b, c;

    public TurnoutSurveyAcceptance(TrackGraphLocation seed) {
        before.survey(seed);
        before.station("五向", "WY");
        project =
                new InterlockingProject(List.of(before.document), new InterlockingProject.Edits());
        var drives = project.plan.drives(project.plan.measured.keySet().iterator().next());
        if (drives.size() != 2) throw new IllegalStateException("补装前应有两台主机");
        b = drives.get(0);
        c = drives.get(1);
        project.edits.names.put(b, "B");
        project.edits.names.put(c, "C");
        page = project.create(c, "checkB", "检查 B 定位", false);
        var graph = project.graph(page);
        var source = graph.add(LogicGraph.Op.READ, b, "定位表示", 0, 0);
        graph.wire(source.id, graph.output(), 0);
        project.edits.graphs.put(page.id(), graph);
    }

    public void update(TrackGraphLocation seed) {
        var reverse = new TrackGraphLocation();
        reverse.graph = seed.graph;
        reverse.edge = seed.edge.swap();
        reverse.position =
                seed.graph.getConnection(seed.edge.map(seed.graph::locateNode)).getLength()
                        - seed.position;
        var more = new StationSheet();
        more.survey(reverse);
        var merged = SheetMerge.merge(before, more, true);
        var next =
                new InterlockingProject(
                        List.of(merged.document),
                        DesignFiles.decodeEdits(DesignFiles.edits(project.edits)));
        var read = DesignFiles.decode(DesignFiles.encode(next));
        var ids = read.plan.drives(read.plan.measured.keySet().iterator().next());
        if (ids.size() != 4
                || !ids.get(1).equals(b)
                || !ids.get(2).equals(c)
                || !read.name(b).equals("B")
                || !read.name(c).equals("C"))
            throw new IllegalStateException("补装后对象标识或命名变化 " + ids);
        var graph = read.graph(page);
        var input = graph.get(graph.output().sources.getFirst());
        if (input == null || !input.target.equals(b) || !input.port.equals("定位表示"))
            throw new IllegalStateException("补装后原接线丢失");
        System.out.println(
                "TURNOUT reverse survey, merged sheet and design reload retained B/C, graph and"
                        + " wire");
    }
}
