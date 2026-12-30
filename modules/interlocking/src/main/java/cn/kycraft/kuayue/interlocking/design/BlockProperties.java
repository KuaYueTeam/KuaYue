package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.StationDesign.*;
import java.util.*;
import java.util.function.*;

record BlockProperties(InterlockingWorkbench ui, String gate) {
    void show(WorkbenchList out){
        var s=ui.project().station;
        var v=s.profile(gate);
        var end=s.ends.get(gate);
        out.heading(end.directionName().isBlank()?"站口":end.directionName());
        choice(out,"线数",v.layout(),a->a.title,v::withLayout);
        choice(out,"接发",v.use(),a->a.title,v::withUse);
        choice(out,"制式",v.equipment(),a->a.title,a->new Profile(v.layout(),v.use(),a,
                a.automatic()?Detection.TRACK_CIRCUIT:v.axle()?Detection.AXLE_COUNTER:Detection.NONE,
                a.automatic()?BlockMode.AUTOMATIC:BlockMode.SEMI_AUTOMATIC,v.reverse(),v.minor()));
        choice(out,"检查",v.detection(),a->a.title,a->new Profile(v.layout(),v.use(),v.equipment(),a,
                v.mode(),v.reverse(),v.minor()));
        choice(out,"办理",v.mode(),a->a.title,a->new Profile(v.layout(),v.use(),v.equipment(),v.detection(),
                a,v.reverse(),v.minor()));
        out.add("允许反向",v.reverse(),()->apply(new Profile(v.layout(),v.use(),v.equipment(),v.detection(),
                v.mode(),!v.reverse(),v.minor())));
        out.add("次要方向",v.minor(),()->apply(new Profile(v.layout(),v.use(),v.equipment(),v.detection(),
                v.mode(),v.reverse(),!v.minor())));
        for(var group:s.directionGroups())if(group.ends().contains(end)&&group.ends().size()>1)
            out.add("应用到 "+group.name(),()->ui.confirm("同步本组 "+group.ends().size()+" 个站口？","应用",
                ()->ui.edit(p->p.station.configureGroup(group,v))));
        if(!v.problem().isEmpty())out.note(v.problem(),WorkbenchWidgets.RED);
        if(end.terminalId()==null)out.note("本站外线未接",WorkbenchWidgets.RAIL);
    }
    private <T extends Enum<T>> void choice(WorkbenchList out,String name,T value,
            Function<T,String> label,Function<T,Profile> set){
        out.add(name+"   "+label.apply(value),()->ui.choose(name,Arrays.asList(value.getDeclaringClass().getEnumConstants()),
                label,t->apply(set.apply(t))));
    }
    private void apply(Profile next){ui.edit(p->p.station.configure(gate,next));}
}
