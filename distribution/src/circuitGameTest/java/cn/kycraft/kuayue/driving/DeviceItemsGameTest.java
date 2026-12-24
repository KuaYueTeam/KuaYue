package cn.kycraft.kuayue.driving;

import cn.kycraft.lattice.content.equipment.DeviceStack;
import cn.kycraft.lattice.registration.lattice.equipment.DeviceReg;

import com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu;
import com.mojang.authlib.GameProfile;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.*;
import net.minecraft.network.*;
import net.minecraft.network.protocol.*;
import net.minecraft.server.level.*;
import net.minecraft.server.network.*;
import net.minecraft.world.item.*;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.*;

public final class DeviceItemsGameTest {
    private static ServerPlayer player(GameTestHelper h, String name, BlockPos pos) {
        var l = h.getLevel();
        var p =
                new ServerPlayer(
                        l.getServer(),
                        l,
                        new GameProfile(UUID.randomUUID(), name),
                        ClientInformation.createDefault());
        p.connection =
                new ServerGamePacketListenerImpl(
                        l.getServer(),
                        new Connection(PacketFlow.SERVERBOUND),
                        p,
                        CommonListenerCookie.createInitial(p.getGameProfile(), false)) {
                    @Override
                    public void send(Packet<?> packet) {}

                    @Override
                    public void send(Packet<?> packet, PacketSendListener listener) {}
                };
        p.setPos(pos.getX() + .5, pos.getY() + 1, pos.getZ() + .5);
        return p;
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 100)
    public static void physicalBoardsPersistIdentityBytesAndSlotMoves(GameTestHelper h) {
        var inventory = new DeviceInventory(8, DeviceType.Role.EQUIPMENT);
        var item = MonitorModule.HOST.get().asItem().getDefaultInstance();
        var id = DeviceStack.identity(item);
        var state = new CompoundTag();
        state.putByteArray("Opaque", new byte[] {0, -1, 2, 3});
        DeviceStack.state(item, state);
        inventory.insert(0, item);
        inventory.insert(4, MonitorModule.CREATE_BOX.get().asItem().getDefaultInstance());
        h.assertTrue(inventory.entries().size() == 2, "Multiple boards installed in one container");
        var tag = new CompoundTag();
        inventory.write(tag, h.getLevel().registryAccess());
        var loaded = new DeviceInventory(8, DeviceType.Role.EQUIPMENT);
        loaded.read(tag, h.getLevel().registryAccess());
        var removed = loaded.remove(0);
        loaded.insert(6, removed);
        var moved = loaded.entries().stream().filter(e -> e.slot() == 6).findFirst().orElseThrow();
        h.assertTrue(
                moved.id().equals(id), "Physical identity survives persistence and a slot move");
        h.assertTrue(
                Arrays.equals(new byte[] {0, -1, 2, 3}, moved.data().getByteArray("Opaque")),
                "Opaque device bytes travel with the item");
        boolean rejected = false;
        try {
            loaded.insert(1, removed.copy());
        } catch (IllegalArgumentException expected) {
            rejected = true;
        }
        h.assertTrue(
                rejected && loaded.entries().size() == 2, "Duplicate UUID is rejected atomically");
        var malformed = tag.copy();
        var list = malformed.getList(DeviceInventory.KEY, Tag.TAG_COMPOUND);
        list.getCompound(0).putInt("Slot", 99);
        rejected = false;
        try {
            loaded.read(malformed, h.getLevel().registryAccess());
        } catch (IllegalArgumentException expected) {
            rejected = true;
        }
        h.assertTrue(
                rejected
                        && loaded.entries().stream()
                                .anyMatch(e -> e.id().equals(id) && e.slot() == 6),
                "Bad persisted slot cannot partly replace an inventory");
        System.out.println(
                "DEVICE_ITEMS PASS physical identity, slot moves, bytes, duplicate rejection and"
                        + " atomic load");
        h.succeed();
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 100)
    public static void consoleRoutesOnlyInstalledChildActionsAndRejectsStaleEpochs(
            GameTestHelper h) {
        var pos = h.absolutePos(new BlockPos(1, 2, 1));
        h.getLevel().setBlockAndUpdate(pos, CabModule.CAB.get().defaultBlockState());
        var be = (CabBlockEntity) h.getLevel().getBlockEntity(pos);
        be.devices().insert(0, MonitorModule.CIR.toStack());
        be.devices().insert(2, MonitorModule.LKJ_DISPLAY.toStack());
        var p = player(h, "DeviceActions", pos);
        CabMenu.observe(p, pos, -1);
        var observer = (CabMenu) ((ModularUIContainerMenu) p.containerMenu).uiHolder;
        CabMenu.tick(new PlayerTickEvent.Post(p));
        var readOnly = observer.view.instruments().getFirst();
        observer.action(readOnly.id(), "settings", 0, readOnly.epoch(), 1);
        CabMenu.tick(new PlayerTickEvent.Post(p));
        h.assertTrue(
                CirInstrument.view(observer.view.instruments().getFirst().data()).page()
                        == CirSession.Page.MAIN,
                "Observer must not issue device actions");
        p.closeContainer();
        CabMenu.openMaintenance(p, pos, -1);
        var menu = (CabMenu) ((ModularUIContainerMenu) p.containerMenu).uiHolder;
        CabMenu.tick(new PlayerTickEvent.Post(p));
        h.assertTrue(
                menu.view.instruments().size() == 2,
                "Console discovers only installed child instruments");
        var cir =
                menu.view.instruments().stream()
                        .filter(i -> i.type().equals(BuiltinDevices.CIR.id()))
                        .findFirst()
                        .orElseThrow();
        var lkj =
                menu.view.instruments().stream()
                        .filter(i -> i.type().equals(BuiltinDevices.LKJ_DISPLAY.id()))
                        .findFirst()
                        .orElseThrow();
        menu.action(UUID.randomUUID(), "settings", 0, 0, 1);
        menu.action(cir.id(), "settings", 0, cir.epoch() + 1, 2);
        CabMenu.tick(new PlayerTickEvent.Post(p));
        h.assertTrue(
                CirInstrument.view(menu.view.instruments().getFirst().data()).page()
                        == CirSession.Page.MAIN,
                "Forged device and stale epoch cannot act");
        menu.action(cir.id(), "settings", 0, cir.epoch(), 3);
        CabMenu.tick(new PlayerTickEvent.Post(p));
        h.assertTrue(
                CirInstrument.view(menu.view.instruments().getFirst().data()).page()
                        == CirSession.Page.SETTINGS,
                "Installed radio receives its own action");
        var unchanged =
                menu.view.instruments().stream()
                        .filter(i -> i.id().equals(lkj.id()))
                        .findFirst()
                        .orElseThrow();
        h.assertTrue(
                unchanged.data().equals(lkj.data()) && be.state.power == 0 && !be.state.engaged,
                "Radio actions do not alter LKJ or traction handles");
        be.devices().remove(0);
        menu.action(cir.id(), "cancel", 0, cir.epoch(), 4);
        CabMenu.tick(new PlayerTickEvent.Post(p));
        h.assertTrue(
                menu.view.instruments().size() == 1
                        && menu.view.instruments().getFirst().id().equals(lkj.id()),
                "Removed instrument loses view and action access");
        p.closeContainer();
        System.out.println("DEVICE_ITEMS PASS child routing, stale actions, isolation and removal");
        h.succeed();
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 100)
    public static void slotActionsKeepActualItemsAndRejectChangedOccupants(GameTestHelper h) {
        var pos = h.absolutePos(new BlockPos(1, 2, 1));
        h.getLevel().setBlockAndUpdate(pos, MonitorModule.CABINET.get().defaultBlockState());
        var be = (DeviceContainerEntity) h.getLevel().getBlockEntity(pos);
        var p = player(h, "DeviceSlots", pos);
        p.setItemInHand(
                net.minecraft.world.InteractionHand.MAIN_HAND,
                MonitorModule.CREATE_BOX.get().asItem().getDefaultInstance());
        EquipmentMenu.open(p, pos);
        var menu = (EquipmentMenu) ((ModularUIContainerMenu) p.containerMenu).uiHolder;
        menu.action("slot", 0, null, 1);
        h.assertTrue(
                p.getMainHandItem().isEmpty() && be.devices().entries().size() == 1,
                "Installation consumes the actual held item");
        var id = be.devices().entries().getFirst().id();
        menu.action("slot", 0, null, 2);
        h.assertTrue(
                be.devices().entries().getFirst().id().equals(id),
                "Delayed empty-slot action cannot remove a new occupant");
        for (int i = 0; i < p.getInventory().items.size(); i++)
            p.getInventory().setItem(i, new ItemStack(Items.STONE, 64));
        menu.action("slot", 0, id, 3);
        h.assertTrue(
                be.devices().entries().size() == 1, "Full inventory leaves installed item intact");
        p.getInventory().setItem(1, ItemStack.EMPTY);
        menu.action("slot", 0, id, 4);
        h.assertTrue(
                be.devices().entries().isEmpty()
                        && DeviceStack.identity(p.getInventory().getItem(1)).equals(id),
                "Uninstall returns the same physical device");
        boolean rejected = false;
        try {
            be.devices().insert(0, MonitorModule.CIR.toStack());
        } catch (IllegalArgumentException expected) {
            rejected = true;
        }
        h.assertTrue(rejected, "Equipment slot rejects an instrument item");
        p.closeContainer();
        System.out.println(
                "DEVICE_ITEMS PASS actual item exchange, stale occupant, full inventory and slot"
                        + " role");
        h.succeed();
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 100)
    public static void stationaryOperatorsShareOneInstrumentAndReleaseIndependently(
            GameTestHelper h) {
        var pos = h.absolutePos(new BlockPos(1, 2, 1));
        h.getLevel().setBlockAndUpdate(pos, CabModule.CAB.get().defaultBlockState());
        var be = (CabBlockEntity) h.getLevel().getBlockEntity(pos);
        be.devices().insert(0, MonitorModule.CIR.toStack());
        var first = player(h, "FirstObserver", pos);
        var second = player(h, "SecondObserver", pos);
        CabMenu.openMaintenance(first, pos, -1);
        CabMenu.openMaintenance(second, pos, -1);
        var a = (CabMenu) ((ModularUIContainerMenu) first.containerMenu).uiHolder;
        var b = (CabMenu) ((ModularUIContainerMenu) second.containerMenu).uiHolder;
        CabMenu.tick(new PlayerTickEvent.Post(first));
        CabMenu.tick(new PlayerTickEvent.Post(second));
        var initial = a.view.instruments().getFirst();
        a.action(initial.id(), "settings", 0, initial.epoch(), 1);
        b.action(initial.id(), "cancel", 0, initial.epoch(), 1);
        CabMenu.tick(new PlayerTickEvent.Post(second));
        h.assertTrue(
                CirInstrument.view(b.view.instruments().getFirst().data()).page()
                        == CirSession.Page.SETTINGS,
                "Second operator sees shared state and cannot overwrite it with a stale epoch");
        first.closeContainer();
        var current = b.view.instruments().getFirst();
        b.action(current.id(), "cancel", 0, current.epoch(), 2);
        CabMenu.tick(new PlayerTickEvent.Post(second));
        h.assertTrue(
                CirInstrument.view(b.view.instruments().getFirst().data()).page()
                        == CirSession.Page.MAIN,
                "Closing one observer leaves the shared instrument available");
        var seen = b.view.instruments().getFirst();
        var persisted = be.saveWithoutMetadata(h.getLevel().registryAccess());
        be.loadWithComponents(persisted, h.getLevel().registryAccess());
        var reloaded = (InstrumentRuntime) be.devices().stationaryRuntime(initial.id());
        h.assertTrue(reloaded.epoch() > seen.epoch(), "Reload must invalidate old menu actions");
        b.action(seen.id(), "settings", 0, seen.epoch(), 3);
        h.assertTrue(
                CirInstrument.view(reloaded.snapshot(second)).page() == CirSession.Page.MAIN,
                "A pre-reload menu action cannot change the restored CIR");
        second.closeContainer();
        System.out.println(
                "DEVICE_ITEMS PASS shared stationary runtime, stale multi-player action, observer"
                        + " close and reload");
        h.succeed();
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 100)
    public static void breakingContainersDropsTheSameDeviceItems(GameTestHelper h) {
        var blocks =
                List.of(CabModule.CAB.get(), MonitorModule.CABINET.get(), MonitorModule.HOST.get());
        for (int i = 0; i < blocks.size(); i++) {
            var pos = h.absolutePos(new BlockPos(1, 2 + i, 1));
            h.getLevel().setBlockAndUpdate(pos, blocks.get(i).defaultBlockState());
            var container = (DeviceContainerEntity) h.getLevel().getBlockEntity(pos);
            var item =
                    i == 0
                            ? MonitorModule.LKJ_DISPLAY.toStack()
                            : MonitorModule.HOST.get().asItem().getDefaultInstance();
            var id = DeviceStack.identity(item);
            var data = new CompoundTag();
            data.putByteArray("Payload", new byte[] {1, -1, 7});
            DeviceStack.state(item, data);
            container.devices().insert(0, item);
            h.getLevel().destroyBlock(pos, false);
            var drops =
                    h.getLevel()
                            .getEntitiesOfClass(
                                    net.minecraft.world.entity.item.ItemEntity.class,
                                    new net.minecraft.world.phys.AABB(pos).inflate(1));
            var same =
                    drops.stream()
                            .map(net.minecraft.world.entity.item.ItemEntity::getItem)
                            .filter(
                                    stack ->
                                            stack.getItem() instanceof DeviceReg.Carrier
                                                    && DeviceStack.identity(stack).equals(id))
                            .toList();
            h.assertTrue(
                    same.size() == 1
                            && Arrays.equals(
                                    new byte[] {1, -1, 7},
                                    DeviceStack.state(same.getFirst()).getByteArray("Payload")),
                    "Breaking each enclosure drops its installed item exactly once with identity"
                            + " and data");
        }
        System.out.println(
                "DEVICE_ITEMS PASS cab, cabinet and collector enclosure drops preserve identity and"
                        + " data");
        h.succeed();
    }
}
