package cn.kycraft.kuayue.content.booking;

import cn.kycraft.kuayue.time.RailwayClock;

import net.minecraft.nbt.CompoundTag;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

public record KynModeration(Action action, boolean admin, String authority, String reason, long expires) {
    enum Action {
        GRANT("授予管理员权限"), REVOKE("撤销管理员权限"), KICK("踢出服务器"), BAN("封禁账号");

        final String label;
        Action(String label) { this.label = label; }
    }

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("uuuu年M月d日 HH:mm");

    public KynModeration {
        authority = KynFeed.clean(authority, 64);
        var plainReason = KynFeed.clean(reason, 513);
        reason = plainReason.codePointCount(0, plainReason.length()) > 512
                ? KynFeed.clean(plainReason, 512) + "…" : plainReason;
    }

    KynFeed.Kind kind() {
        if (action == Action.GRANT || action == Action.REVOKE) return KynFeed.Kind.PERSONNEL;
        return admin ? KynFeed.Kind.ADMIN_DISCIPLINE : KynFeed.Kind.PLAYER_RULING;
    }

    String heading(String name) {
        return switch (kind()) {
            case PERSONNEL -> name + " · " + action.label;
            case ADMIN_DISCIPLINE -> "关于管理员 " + name + " 处理情况的通报";
            default -> name + " · " + action.label + "决定";
        };
    }

    public String edition() {
        return switch (kind()) {
            case PERSONNEL -> "KYN 公告栏　人事变动";
            case ADMIN_DISCIPLINE -> "KYN 公告栏　纪律通报";
            default -> "KYN 公告栏　处理决定";
        };
    }

    String summary(String name) { return "服务器记录显示，已对 " + name + " 执行「" + action.label + "」。"; }

    public List<String> paragraphs(KynFeed.Entry article) {
        var sections = new ArrayList<String>();
        String time = time(article.time());
        if (kind() == KynFeed.Kind.PERSONNEL) {
            sections.add("人事公告｜据服务器 OP 名单变更记录，" + article.text() + " 的管理员权限于 " + time
                    + (action == Action.GRANT ? " 授予。" : " 撤销。") + "现将本次变动予以公告。");
            return List.copyOf(sections);
        }
        if (admin) {
            sections.add("现将管理员 " + article.text() + " 的处理情况通报如下。据服务器记录，相关措施于 " + time + " 执行。");
        } else {
            sections.add("一、当事人与执行时间。当事玩家：" + article.text() + "。执行时间：" + time + "。");
        }
        if (!authority.isEmpty()) sections.add("执行来源：" + authority + "。");
        String source = action == Action.BAN ? "封禁名单记录" : "踢出指令记录";
        boolean genericReason = reason.isEmpty() || "Banned by an operator.".equalsIgnoreCase(reason)
                || "Kicked by an operator".equalsIgnoreCase(reason) || "Kicked by an operator.".equalsIgnoreCase(reason);
        sections.add((admin ? "处理依据" : "二、记录所载理由") + "（" + source + "）："
                + (genericReason ? "未载明具体违规事实。" : "「" + reason + "」"));
        sections.add((admin ? "处理结果：" : "三、处理决定：") + action.label + (action == Action.BAN
                ? (expires > 0 ? "，到期时间为 " + time(expires) + "。" : "，封禁记录未设到期时间。") : "。"));
        sections.add(admin ? "特此通报。" : "本决定据服务器执行记录刊发。");
        return List.copyOf(sections);
    }

    private static String time(long value) { return TIME.format(Instant.ofEpochMilli(value).atZone(RailwayClock.ZONE)); }

    CompoundTag save() {
        var tag = new CompoundTag();
        tag.putString("action", action.name());
        tag.putBoolean("admin", admin);
        tag.putString("authority", authority);
        tag.putString("reason", reason);
        tag.putLong("expires", expires);
        return tag;
    }

    static KynModeration read(CompoundTag tag) {
        return new KynModeration(Action.valueOf(tag.getString("action")), tag.getBoolean("admin"),
                tag.getString("authority"), tag.getString("reason"), tag.getLong("expires"));
    }
}
