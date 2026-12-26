package cn.kycraft.kuayue.content.booking;

import cn.kycraft.kuayue.storage.SoftwareReg;
import cn.kycraft.kuayue.storage.Workstation;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.*;

public record TerminalPrinter(Workstation computer, SimpleContainer tray) {
    public static TerminalPrinter install(ServerLevel level, BlockPos pos) {
        level.setBlockAndUpdate(pos, TicketOfficeComputer.BLOCK.get().defaultBlockState());
        level.setBlockAndUpdate(pos.east(), ComputerHardware.PRINTER.get().defaultBlockState());
        var computer = (OfficeDevice) level.getBlockEntity(pos);
        var printer = (OfficeDevice) level.getBlockEntity(pos.east());
        cn.kycraft.kuayue.storage.DeviceLinks.applyPair(pos, computer, pos.east(), printer);
        computer.installed.add(SoftwareReg.builtin("design"));
        return new TerminalPrinter(computer.connect(SoftwareReg.builtin("design")), printer.slots);
    }
}
