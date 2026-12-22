package cn.kycraft.kuayue;

import cn.kycraft.kuayue.client.notice.NightlyNoticeClientEvents;
import cn.kycraft.kuayue.client.settings.SettingsClientEntrypoints;

import io.micronaut.context.annotation.Context;

import jakarta.annotation.PostConstruct;
import jakarta.inject.Inject;

import cn.kycraft.lattice.inject.class_loader.BeanOnlyIn;

import net.neoforged.fml.ModContainer;

@Context()
@BeanOnlyIn.Client()
public class KuaYueClientApplication {
    @Inject() ModContainer modContainer;

    @PostConstruct
    public void init() {

        SettingsClientEntrypoints.install(modContainer);
        NightlyNoticeClientEvents.install();
    }
}
