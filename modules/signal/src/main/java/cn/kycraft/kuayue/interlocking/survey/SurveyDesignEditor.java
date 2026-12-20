package cn.kycraft.kuayue.interlocking.survey;

import net.minecraft.server.level.ServerPlayer;

/** Editor supplied by the interlocking module to survey menus through Micronaut. */
@FunctionalInterface
public interface SurveyDesignEditor {
    void open(ServerPlayer player);
}
