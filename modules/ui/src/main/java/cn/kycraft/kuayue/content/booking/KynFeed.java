package cn.kycraft.kuayue.content.booking;

import cn.kycraft.kuayue.time.RailwayClock;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class KynFeed {
    public static final int LIMIT = 24;

    public enum Kind {
        TRAFFIC("信号灯前排起长队", "有列车在信号机前等候超过一分钟。乘客把这段额外停车时间称为观景环节。", 8),
        RUN_OVER("列车线路发生行车事故", "一位玩家在游戏内被列车撞倒。站务提醒，请勿将铁路用作步行捷径。", 3),
        COLLISION("列车碰撞快报", "两列车对停车位置达成了过于一致的意见。具体影响以现场调度为准。", 4),
        STATION("铁路站点启用", "路网新增一座车站。开往该站的列车，请以调度和站内公告为准。", 7),
        ROUTE("路网新增行车区间", "这个存档首次记录到一趟列车在两座车站之间运行。是否定期发车，请以调度为准。", 1),
        ODDITY("门户奇闻", "", 2),
        OBITUARY("沉痛悼念", "谨此讣告：本服管理员于游戏中不幸蒙难。KYN 谨致以沉痛哀悼，向其为本服秩序与建设所作的贡献致敬。特此公告。", 0),
        RECOVERY("复归通报", "据本服消息，该管理员已在游戏内复活并重返本服。此前的悼念公告至此结束，谨向关切此事的玩家通报。", 0),
        PERSONNEL("人事变动", "", 0),
        ADMIN_DISCIPLINE("纪律通报", "", 0),
        PLAYER_RULING("处理决定", "", 0),
        AD("分类广告", "", 0),
        POST("玩家发帖", "", 0);

        public final String headline, story;
        public final int photo;
        Kind(String headline, String story, int photo) {
            this.headline = headline;
            this.story = story;
            this.photo = photo;
        }
    }

    public record Entry(String id, Kind kind, String text, long time, UUID subject, int deaths, String incident,
                 KynModeration moderation) {
        Entry(String id, Kind kind, String text, long time, UUID subject, int deaths, String incident) {
            this(id, kind, text, time, subject, deaths, incident, null);
        }
        Entry(String id, Kind kind, String text, long time, UUID subject, int deaths) {
            this(id, kind, text, time, subject, deaths, "");
        }

        Entry(Kind kind, String text) {
            this(UUID.randomUUID().toString(), kind, clean(text, 140), RailwayClock.millis(), null, 0);
        }

        public String headline() {
            if (moderation != null) return moderation.heading(text);
            return switch (kind) {
                case ODDITY -> KynOddity.fromId(text).headline;
                case OBITUARY -> deaths > 1 ? "连续追踪：沉痛悼念" + text + "同志" : "沉痛悼念" + text + "同志";
                case RECOVERY -> text + "同志已复活";
                default -> kind.headline;
            };
        }

        public String story() {
            if (moderation != null) return moderation.summary(text);
            return kind == Kind.ODDITY ? KynOddity.fromId(text).story : kind.story;
        }

        public boolean memorial() { return kind == Kind.OBITUARY || kind == Kind.RECOVERY; }

        public boolean fullArticle() { return kind == Kind.OBITUARY || moderation != null; }

        public String detail() { return kind == Kind.ODDITY || memorial() || moderation != null ? "" : text; }
    }

    public static String clean(String text, int limit) {
        String clean = text.replaceAll("[\\p{Cntrl}\\p{Cf}§]+", " ").strip();
        return clean.substring(0, clean.offsetByCodePoints(0, Math.min(limit, clean.codePointCount(0, clean.length()))));
    }

    static void write(CompoundTag tag, String key, List<Entry> entries) {
        var rows = new ListTag();
        for (var entry : entries) {
            var row = new CompoundTag();
            row.putString("id", entry.id());
            row.putString("kind", entry.kind().name());
            row.putString("text", entry.text());
            row.putLong("time", entry.time());
            if (entry.subject() != null) row.putUUID("subject", entry.subject());
            if (entry.deaths() > 0) row.putInt("deaths", entry.deaths());
            if (!entry.incident().isEmpty()) row.putString("incident", entry.incident());
            if (entry.moderation() != null) row.put("moderation", entry.moderation().save());
            rows.add(row);
        }
        tag.put(key, rows);
    }

    public static List<Entry> read(CompoundTag tag, String key) {
        var result = new ArrayList<Entry>();
        for (Tag item : tag.getList(key, Tag.TAG_COMPOUND)) {
            if (result.size() == LIMIT) break;
            var row = (CompoundTag) item;
            String id = row.getString("id");
            if (!id.matches("[a-f0-9-]{36}")) continue;
            try {
                var kind = Kind.valueOf(row.getString("kind"));
                var moderation = row.contains("moderation", Tag.TAG_COMPOUND) ? KynModeration.read(row.getCompound("moderation")) : null;
                boolean official = kind == Kind.PERSONNEL || kind == Kind.ADMIN_DISCIPLINE || kind == Kind.PLAYER_RULING;
                if (official != (moderation != null) || moderation != null && moderation.kind() != kind) continue;
                result.add(new Entry(id, kind, clean(row.getString("text"), 140),
                        row.getLong("time"), row.hasUUID("subject") ? row.getUUID("subject") : null,
                        row.getInt("deaths"), clean(row.getString("incident"), 60), moderation));
            } catch (IllegalArgumentException ignored) {
                // Unknown event types can be skipped when reading older worlds.
            }
        }
        return List.copyOf(result);
    }
}
