package cn.kycraft.kuayue.content.booking.client;

import cn.kycraft.kuayue.time.RailwayClock;

import cn.kycraft.kuayue.content.booking.KynFeed;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class KynObituary {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("uuuu年M月d日 HH时mm分", Locale.CHINA);

    private KynObituary() {}

    static String heading(KynFeed.Entry notice) { return "沉痛悼念 " + notice.text() + " 同志"; }

    static String closing(KynFeed.Entry notice) { return notice.text() + " 同志永垂不朽！"; }

    static List<String> paragraphs(KynFeed.Entry notice) {
        String name = notice.text() + "同志";
        String date = DATE.format(Instant.ofEpochMilli(notice.time()).atZone(RailwayClock.ZONE));
        String incident = notice.incident().isEmpty() ? "" : notice.incident() + "，";
        var text = new ArrayList<String>();
        text.add("服务器管理员、共同游戏世界运行秩序的维护者" + name + "，于" + date
                + "在本服务器游戏进程中" + incident + "不幸逝世。KYN 新闻中心谨向" + name
                + "致以沉痛哀悼，并向与其一道参与服务器建设、维护与日常游玩的全体同伴，郑重通报这一消息。");
        if (notice.deaths() > 1) {
            text.add("此为同一轮事件的连续追踪通稿。截至本稿发出，本轮已记录" + notice.deaths()
                    + "次游戏内死亡。上列时刻和事故经过以最近一次记录为准，后续情况将由本站另行通报。");
        }
        text.add("服务器的建设与运行，凝结着许多玩家共同付出的时间与心力。地图上的线路、站场和公共设施，来自建设者一次又一次的勘察、铺设与修整；这些成果能够供不同玩家共同使用，也有赖于管理人员维护秩序、照看公共空间，并在出现分歧时作出协调。" + name + "是承担这份职责的同伴之一。");
        text.add("管理权限背后，是维护共同规则的责任。面对不同建设方案，需要听取参与者的意见；遇到公共设施受损或运行中断，需要查明情况并协助处理；发生玩家纠纷时，更需要耐心辨明经过，兼顾各方感受。许多此类工作不见于工程图纸，却与每位玩家在服务器里的日常体验息息相关。");
        text.add("今闻噩耗，本站同仁深感悲痛。" + name + "在游戏中的逝世，是本服管理工作所遭遇的一次损失。于共事者而言，这份哀悼也关乎那些共同守护过的设施、共同维护过的秩序，以及在建设尚未完成时，仍有人愿意留下来照管的日常。");
        text.add("值此悼念之际，KYN 首页暂撤日常新闻，将本讣告置于显要位置。谨请各位玩家以庄重、克制之态度看待本次游戏内事件，尊重当事玩家及其同伴。关于事件经过，本站以服务器已记录的事实为据。后续如有复归消息，将另发通稿，向关切此事的玩家说明。");
        text.add("愿共同建设的心意得到珍视，愿维持秩序与相互协助的努力为人所记。KYN 新闻中心谨代表本刊，向" + name + "致以深切悼念，向参与本服建设与管理的同伴致以敬意。");
        text.add("特此讣告。");
        return List.copyOf(text);
    }
}
