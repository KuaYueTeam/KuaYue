package cn.kycraft.kuayue.driving.editor;

import java.util.List;

/** Transcription of S72's single BZ_ZS20081127 (20100729) screenshot, not a railway dataset. */
final class CompilerReference {
    static final String VERSION = "BZ_ZS20081127（20100729）";
    static final int TUNNEL_ROW = 30;
    static final int[] ROUTES = {2, 4, 7, 8, 10, 11, 13, 15, 17, 19, 20, 21, 22};

    record Row(
            String station,
            String name,
            String kind,
            String number,
            String system,
            String kilometre,
            String distance,
            int color) {
        boolean signal() {
            return !kind.isEmpty();
        }

        String[] columns() {
            return new String[] {station, name, kind, number, system, kilometre, distance};
        }
    }

    private static Row detail(String name, String value) {
        int color = name.equals("注释") ? 0xff008080 : name.equals("车站信息") ? 0xff0000ff : 0xff000000;
        return new Row("", name, "", value, "", "", "", color);
    }

    private static Row signal(
            String id, String name, String kind, String n, String km, String distance) {
        return new Row(id, name, kind, n, "标准UM71上行", km, distance, 0xffff0000);
    }

    static List<Row> rows(CompilerDraft.Tunnel tunnel) {
        return List.of(
                detail("股道信息", "014道 道岔距离[进:0205 出:0259] 修正距离:-32"),
                detail("股道信息", "015道 道岔距离[进:0205 出:0269] 修正距离:-42"),
                detail("股道信息", "016道 道岔距离[进:0205 出:0269] 修正距离:-42"),
                detail("区段限速", "范围[0305.200－0305.100] 越过距离: 163"),
                detail("注释", "货车专用限制慢行"),
                detail("线路坡度", "坡1(-2.0, 792) 坡2(1.0, 665) 坡3( 0,   0) 坡4( 0,   0) 坡5( 0,   0)"),
                detail("曲线", "范围[0305.096－0304.875] 越过距离: 267"),
                detail("曲线", "范围[0304.052－0303.881] 越过距离: 1311"),
                detail("注释", "去直通线方向，各股道允许绿黄灯确认"),
                signal("510", "安东II场", "进站", "3040", "303.906", "1457"),
                detail("车站信息", "车站中心: 913 出岔距离: 227 出岔类型:[正常] 调车限速:40"),
                detail("股道信息", "127道 道岔距离[进:0227 出:0004] 修正距离:0"),
                detail("区段限速", "范围[0303.900－0303.700] 越过距离: 6"),
                detail("坐标突变", "新标:28.247 趋势:减 越过距离:227 重复坐标序号:0 线路线编号:482"),
                detail("区段限速", "范围[0028.247－0025.800] 越过距离: 227"),
                detail("线路坡度", "坡1(1.0, 90) 坡2(2.5, 140) 坡3( 0,   0) 坡4( 0,   0) 坡5( 0,   0)"),
                signal("511", "安东交Ⅲ", "出站", "282", "28.244", "230"),
                detail("车站信息", "车站中心: 200 出岔距离: 0 出岔类型:[正常] 调车限速:40"),
                detail("标号定义", "标号:S19A19S512"),
                detail("区段限速", "范围[0028.247－0025.800] 越过距离: 0"),
                detail("线路坡度", "坡1(2.5, 392) 坡2(3.4, 554) 坡3( 0,   0) 坡4( 0,   0) 坡5( 0,   0)"),
                detail("曲线", "范围[0028.221－0027.958] 越过距离: 23"),
                detail("曲线", "范围[0027.873－0027.457] 越过距离: 371"),
                detail("曲线", "范围[0027.394－0026.872] 越过距离: 850"),
                detail("桥梁", "范围[0027.516－0026.851] 越过距离: 728"),
                signal("", "", "通过", "272", "27.299", "946"),
                detail("区段限速", "范围[0028.247－0025.800] 越过距离: 0"),
                detail("线路坡度", "坡1(3.4, 68) 坡2(11.3,1033) 坡3( 0,   0) 坡4( 0,   0) 坡5( 0,   0)"),
                detail("曲线", "范围[0026.782－0026.263] 越过距离: 517"),
                detail("语音提示", "语音内容:               越过距离: 302 车次修正值:0"),
                detail(
                        "隧道",
                        "范围["
                                + padded(tunnel.start())
                                + "－"
                                + padded(tunnel.end())
                                + "] 越过距离: "
                                + tunnel.distance()));
    }

    private static String padded(String value) {
        return String.format(java.util.Locale.ROOT, "%08.3f", new java.math.BigDecimal(value));
    }

    private CompilerReference() {}
}
