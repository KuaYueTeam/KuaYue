package cn.kycraft.kuayue.content.scheduling.dmis;

import cn.kycraft.kuayue.storage.SoftwareReg;
import net.minecraft.resources.ResourceLocation;

/** Stable application ids used for login, background collection and publishing. */
final class SchedulingSoftware {
    static final ResourceLocation DMIS = SoftwareReg.builtin("dmis");
    static final ResourceLocation STPC = SoftwareReg.builtin("stpc");
    static final ResourceLocation DMIS_MAINT = SoftwareReg.builtin("dmis_maint");
    static final ResourceLocation TIMETABLE = SoftwareReg.builtin("timetable");

    private SchedulingSoftware() {}
}
