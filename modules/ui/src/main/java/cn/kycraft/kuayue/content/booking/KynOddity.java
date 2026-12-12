package cn.kycraft.kuayue.content.booking;

import java.util.concurrent.ThreadLocalRandom;

enum KynOddity {
    TICKET("奇闻：售票机吐出一张去月亮的车票", "西站一台售票机吐出了一张终点是月亮的车票。旅客排队打听能否坐返程，值班员只在时刻表上找到末班车。"),
    PIGEON("奇闻：一只鸽子占了候车室广播台", "候车室的广播台被一只鸽子占据。它对着话筒叫了三遍，站内乘客误以为某趟列车改了站台。"),
    CLOCK("奇闻：车站挂钟每天快进一分钟", "有旅客发现候车室挂钟总比站台挂钟提前一分钟。站务人员把两只钟挂到一起，第二天它们却同时慢了。"),
    LUGGAGE("奇闻：无人认领的行李箱准点报站", "失物招领处一个旧行李箱每天整点发出报站声。工作人员打开箱子，发现里面只有一张时刻表和一台闹钟。"),
    TEA("奇闻：一杯茶随货车周游整条支线", "货场找到一只贴着站长姓名的搪瓷杯。交接单显示，这只杯子随货车走完了一圈支线，还被当作待领取包裹签了收。"),
    PLATFORM("奇闻：末班车走后，空站台响起掌声", "末班车驶离后，站台传来一阵掌声。值班员循声找到一台旧录音机，里面录的是车站开通时的节目。");

    final String headline, story;

    KynOddity(String headline, String story) {
        this.headline = headline;
        this.story = story;
    }

    static KynOddity fromId(String id) {
        try {
            return valueOf(id);
        } catch (IllegalArgumentException ignored) {
            return TICKET;
        }
    }

    static KynOddity next(String last) {
        var choices = values();
        int previous = last.isEmpty() ? -1 : fromId(last).ordinal();
        int index = ThreadLocalRandom.current().nextInt(choices.length - (previous < 0 ? 0 : 1));
        return choices[previous >= 0 && index >= previous ? index + 1 : index];
    }
}
