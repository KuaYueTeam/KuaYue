package cn.kycraft.kuayue.content.booking;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

final class PaperTicketData {
    private static final List<String> FIELDS = List.of("number", "orderNumber", "from", "destination", "train", "departure",
            "seat", "price", "fareMark", "seatClass", "notice", "seller", "identity", "fromPinyin", "toPinyin", "via", "throughType");

    static CompoundTag snapshot(TicketOfficeModel.Issued ticket, BookingLedger.Connection connection) {
        var data = new CompoundTag();
        boolean through = connection != null;
        String destination = through ? connection.train().to() : ticket.to();
        var example = through ? TicketOfficeModel.throughTicketExample(ticket.train(), ticket.from(), ticket.to(), destination) : null;
        String issuer = example == null ? "郑州站" : example.issuer();
        String suffix = example == null ? "站" : "";
        data.putString("number", ticket.number());
        data.putString("orderNumber", ticket.orderNumber());
        data.putString("from", ticket.from() + suffix);
        data.putString("destination", destination + suffix);
        data.putString("train", through ? ticket.train() + "次" : ticket.train());
        data.putString("departure", LocalDate.parse(ticket.date(), DateTimeFormatter.BASIC_ISO_DATE)
                .format(DateTimeFormatter.ofPattern("yyyy年MM月dd日")) + " " + ticket.depart() + "开");
        data.putString("seat", ticket.coach().equals("-") ? "-" : ticket.coach() + "车" + ticket.seat() + "号");
        data.putString("price", "￥" + (through ? String.format(Locale.ROOT, "%.2f", ticket.price()) : TicketOfficeModel.formatMoney(ticket.price())) + "元");
        data.putString("fareMark", ticket.fareMark());
        String seatClass = ticket.seatClass().equals("不占席") ? "-" : ticket.seatClass();
        data.putString("seatClass", through ? seatClass + "  至" + ticket.to() : seatClass);
        data.putString("notice", example != null ? "限乘当日当次车  在" + example.validityDays() + "日内到有效"
                : through ? "首段限乘当日当次车，换乘时办理签证" : "限乘当日当次车");
        data.putString("seller", issuer + "售");
        String identity = ticket.passengerName();
        if (ticket.passengerId() != null) {
            String[] groups = ticket.passengerId().toString().split("-");
            groups[2] = "****";
            groups[3] = "****";
            identity = String.join("-", groups) + "  " + identity;
        }
        data.putString("identity", identity);
        data.putString("fromPinyin", TicketOfficeModel.stationByName(ticket.from()).pinyin());
        data.putString("toPinyin", TicketOfficeModel.stationByName(destination).pinyin());
        data.putString("via", through ? "（经由" + connection.routeLabel() + "）" : "");
        String tier = through ? switch (connection.tier()) {
            case 0 -> "普客";
            case 1 -> "普快";
            case 2 -> "特快";
            default -> "";
        } : "";
        data.putString("throughType", through ? "（" + tier + "至" + destination + "）" : "");
        return data;
    }

    static boolean valid(CompoundTag ticket) {
        if (ticket.size() != FIELDS.size() || ticket.getString("number").isBlank()) return false;
        return FIELDS.stream().allMatch(key -> ticket.contains(key, Tag.TAG_STRING)
                && ticket.getString(key).length() <= 128);
    }

}
