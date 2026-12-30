package cn.kycraft.kuayue.overhead_line;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.overhead_line.wire.ContactLines;
import cn.kycraft.lattice.content.line.LineViews;
import cn.kycraft.kuayue.overhead_line.init.OverheadLineFactoies;
import cn.kycraft.kuayue.overhead_line.tab.AllCrativeTabs;
import io.micronaut.context.annotation.Context;
import jakarta.annotation.PostConstruct;
import cn.kycraft.lattice.registration.Reg;
import cn.kycraft.lattice.registration.RegistryGroup;

@Context
public class OverheadLineModule {

    public static final RegistryGroup REGISTRY_GROUP = new RegistryGroup().setParent(KuaYue.REGISTRY);

    @PostConstruct
    public void init(){
        AllCrativeTabs.register();
        OverheadLineFactoies.register();
        LineViews.registerInline(ContactLines.CARRIER);
    }
}
