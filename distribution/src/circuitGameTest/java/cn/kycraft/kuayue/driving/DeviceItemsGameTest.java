package cn.kycraft.kuayue.driving;

import cn.kycraft.kuayue.interlocking.signal.SignalConfigurationMenu;
import cn.kycraft.kuayue.interlocking.signal.SignalModule;
import cn.kycraft.lattice.content.equipment.DeviceStack;
import cn.kycraft.lattice.registration.lattice.equipment.DeviceReg;

import com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu;
import static cn.kycraft.kuayue.GameTestPlayers.player;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.*;
import net.minecraft.server.level.*;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.*;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.*;

public final class DeviceItemsGameTest {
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
        h.assertTrue(EquipmentMenu.matches(loaded, 0, id), "Current board at slot zero");
        h.assertTrue(!EquipmentMenu.matches(loaded, -1, id)
                && !EquipmentMenu.matches(loaded, loaded.size(), null)
                && !EquipmentMenu.matches(loaded, 0, UUID.randomUUID()),
                "Out-of-date and invalid slot requests must be rejected before writing");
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
        CabMenu.openInstruments(p, pos, -1);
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
    public static void creativePlacementMovesTheWholeRackAndFixedUnit(GameTestHelper h) {
        var level = h.getLevel();
        var pos = h.absolutePos(new BlockPos(2, 3, 2));
        var p = player(h, "MoveRack", pos.south(2));
        p.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
        var hand = net.minecraft.world.InteractionHand.MAIN_HAND;
        var block = MonitorModule.CABINET.get();
        level.setBlockAndUpdate(pos.below(), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
        var rack = block.defaultBlockState().setValue(EquipmentBlock.FACING, net.minecraft.core.Direction.SOUTH);
        level.setBlockAndUpdate(pos, rack);
        var front = new net.minecraft.world.phys.BlockHitResult(pos.getCenter().add(0, .25, .5),
                net.minecraft.core.Direction.SOUTH, pos, false);
        var base = new net.minecraft.world.phys.BlockHitResult(pos.getBottomCenter(),
                net.minecraft.core.Direction.UP, pos.below(), false);
        var stack = MonitorModule.HOST.get().asItem().getDefaultInstance();
        var id = DeviceStack.identity(stack);
        p.setItemInHand(hand, stack);
        p.gameMode.useItemOn(p, level, stack, hand, front);
        var installed = ((DeviceContainerEntity) level.getBlockEntity(pos)).devices();
        h.assertTrue(p.getMainHandItem().isEmpty() && installed.locked(1)
                && installed.entries().getFirst().id().equals(id), "Creative quick installation consumes a real host");
        installed.setLocked(1, false);
        block.onSneakWrenched(rack, new net.minecraft.world.item.context.UseOnContext(p, hand, front));
        h.assertTrue(p.getMainHandItem().is(MonitorModule.CABINET_ITEM.get()), "Recovered cabinet missing");
        p.gameMode.useItemOn(p, level, p.getMainHandItem(), hand, base);
        installed = ((DeviceContainerEntity) level.getBlockEntity(pos)).devices();
        h.assertTrue(p.getMainHandItem().isEmpty() && installed.entries().getFirst().id().equals(id)
                && !installed.locked(1), "Replaced cabinet keeps one board and its catch, no extra copy in hand");
        EquipmentMenu.open(p, pos);
        var container = (EquipmentContainer) p.containerMenu;
        container.broadcastChanges();
        h.assertTrue(CabMenu.current(p) == null, "A cabinet must not accept controller commands");
        container.clicked(1, 0, ClickType.SWAP, p);
        p.closeContainer();
        level.removeBlock(pos, false);
        p.gameMode.useItemOn(p, level, p.getMainHandItem(), hand, base);
        EquipmentMenu.open(p, pos);
        container = (EquipmentContainer) p.containerMenu;
        container.broadcastChanges();
        container.session.action("unlock", 0, id, 1);
        container.clicked(0, 0, ClickType.PICKUP, p);
        h.assertTrue(container.form == EquipmentContainer.Form.FIXED && container.capacity == 1
                && container.getCarried().isEmpty() && p.getMainHandItem().isEmpty()
                && container.row(0).locked() && container.row(0).device().equals(id),
                "A fixed unit has a single sealed row and does not duplicate the host");
        h.assertTrue(CabMenu.current(p) == null, "A standalone host is not a controller");
        p.closeContainer();
        level.removeBlock(pos, false);
        p.setItemInHand(hand, MonitorModule.CONTROLLER.get().asItem().getDefaultInstance());
        p.gameMode.useItemOn(p, level, p.getMainHandItem(), hand, base);
        EquipmentMenu.open(p, pos);
        container = (EquipmentContainer) p.containerMenu;
        container.broadcastChanges();
        CabMenu.tick(new net.neoforged.neoforge.event.tick.PlayerTickEvent.Post(p));
        h.assertTrue(CabMenu.current(p) != null && p.containerMenu == container
                        && container.controllerView() == CabMenu.current(p).view
                        && !container.controllerView().circuit().connected(),
                "Offline controller settings and the fixed row share one menu and the same server view");
        var settings = CabMenu.current(p);
        level.removeBlock(pos, false);
        CabMenu.tick(new net.neoforged.neoforge.event.tick.PlayerTickEvent.Post(p));
        h.assertTrue(CabMenu.current(p) == null && !settings.isStillValid(p),
                "Breaking the controller invalidates both layers");
        p.closeContainer();
        h.succeed();
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 100)
    public static void cabinetLocksAreSharedAndCreativeTakesTheRealStack(GameTestHelper h) {
        var pos = h.absolutePos(new BlockPos(1, 2, 1));
        var level = h.getLevel();
        level.setBlockAndUpdate(pos, MonitorModule.CABINET.get().defaultBlockState());
        var rack = (DeviceContainerEntity) level.getBlockEntity(pos);
        var installer = player(h, "RackFitter", pos);
        var other = player(h, "RackOperator", pos);
        installer.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
        EquipmentMenu.open(installer, pos);
        EquipmentMenu.open(other, pos);
        var a = (EquipmentContainer) installer.containerMenu;
        var b = (EquipmentContainer) other.containerMenu;
        a.broadcastChanges();
        b.broadcastChanges();
        var host = MonitorModule.HOST.get().asItem().getDefaultInstance();
        var id = DeviceStack.identity(host);
        a.setCarried(host);
        // Vanilla creative middle-drag would otherwise paint the same UUID into two bag slots.
        a.clicked(-999, EquipmentContainer.getQuickcraftMask(0, 2), ClickType.QUICK_CRAFT, installer);
        for (int index : new int[] {a.capacity, a.capacity + 1})
            a.clicked(index, EquipmentContainer.getQuickcraftMask(1, 2), ClickType.QUICK_CRAFT, installer);
        a.clicked(-999, EquipmentContainer.getQuickcraftMask(2, 2), ClickType.QUICK_CRAFT, installer);
        h.assertTrue(!a.getCarried().isEmpty() && !a.getSlot(a.capacity).hasItem()
                        && !a.getSlot(a.capacity + 1).hasItem(),
                "Middle-drag must not duplicate the physical device in the player inventory");
        a.clicked(7, 0, ClickType.PICKUP, installer);
        h.assertTrue(!a.getCarried().isEmpty() && rack.devices().entries().isEmpty(),
                "Last slot cannot take two units and must not charge the fitter");
        a.clicked(2, 0, ClickType.PICKUP, installer);
        h.assertTrue(a.getCarried().isEmpty() && rack.devices().locked(2) && rack.devices().locked(3)
                        && a.row(3) == null && !a.getSlot(3).isActive(),
                "Creative consumes one host, both units share one item and catch");
        b.clicked(2, 0, ClickType.PICKUP, other);
        b.broadcastChanges();
        h.assertTrue(b.getCarried().isEmpty() && b.row(2).locked() && b.row(2).device().equals(id),
                "Second editor sees the same installed device");
        for (var type : List.of(ClickType.PICKUP, ClickType.QUICK_MOVE, ClickType.SWAP,
                ClickType.THROW, ClickType.CLONE)) a.clicked(2, 0, type, installer);
        h.assertTrue(a.getCarried().isEmpty() && installer.getMainHandItem().isEmpty()
                        && rack.devices().locked(2), "Locked item cannot be cloned, moved or thrown");
        b.session.action("unlock", 2, id, 1);
        a.broadcastChanges();
        var tag = new CompoundTag();
        rack.devices().write(tag, level.registryAccess());
        var restored = new DeviceInventory(EquipmentCabinetBlock.LAYOUT);
        restored.read(tag, level.registryAccess());
        h.assertTrue(!a.row(2).locked() && !restored.locked(2) && !restored.locked(3),
                "Lock state is part of the mount in every menu and in the save");
        a.clicked(3, 0, ClickType.PICKUP, installer);
        h.assertTrue(a.getCarried().isEmpty(), "No independent item in the extension");
        a.clicked(2, 0, ClickType.SWAP, installer);
        b.clicked(2, 0, ClickType.PICKUP, other);
        h.assertTrue(rack.devices().entries().isEmpty() && b.getCarried().isEmpty()
                        && DeviceStack.identity(installer.getMainHandItem()).equals(id),
                "A stale second click cannot also take the same host");
        a.clicked(4, 0, ClickType.SWAP, installer);
        b.session.action("unlock", 2, id, 2);
        h.assertTrue(installer.getMainHandItem().isEmpty() && rack.devices().locked(4)
                        && rack.devices().entries().getFirst().id().equals(id),
                "Moving a host consumes the hotbar entry, preserves identity and engages its new catch");
        int offhand = net.minecraft.world.entity.player.Inventory.SLOT_OFFHAND;
        a.clicked(4, offhand, ClickType.SWAP, installer);
        h.assertTrue(installer.getOffhandItem().isEmpty(), "The offhand cannot bypass the catch");
        a.session.action("unlock", 4, id, 1);
        a.clicked(4, offhand, ClickType.SWAP, installer);
        h.assertTrue(rack.devices().entries().isEmpty()
                        && DeviceStack.identity(installer.getOffhandItem()).equals(id),
                "The offhand takes the original device");
        a.clicked(0, offhand, ClickType.SWAP, installer);
        h.assertTrue(installer.getOffhandItem().isEmpty() && rack.devices().locked(0)
                        && rack.devices().entries().getFirst().id().equals(id),
                "Reinstalling from the offhand also consumes exactly one device");
        installer.closeContainer();
        other.closeContainer();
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
        var menu = (EquipmentContainer) p.containerMenu;
        menu.broadcastChanges();
        menu.clicked(menu.capacity + 27, 0, ClickType.QUICK_MOVE, p);
        h.assertTrue(
                p.getMainHandItem().isEmpty() && be.devices().entries().size() == 1,
                "Installation consumes the actual held item");
        var id = be.devices().entries().getFirst().id();
        menu.session.action("unlock", 0, UUID.randomUUID(), 2);
        menu.clicked(0, 0, ClickType.PICKUP, p);
        h.assertTrue(be.devices().locked(0) && menu.getCarried().isEmpty()
                && be.devices().entries().getFirst().id().equals(id),
                "Stale unlock cannot remove a new occupant");
        menu.session.action("unlock", 0, id, 3);
        h.assertTrue(!be.devices().locked(0), "Correct unlock only releases the catch");
        for (int i = 0; i < p.getInventory().items.size(); i++)
            p.getInventory().setItem(i, new ItemStack(Items.STONE, 64));
        menu.clicked(0, 0, ClickType.QUICK_MOVE, p);
        h.assertTrue(
                be.devices().entries().size() == 1, "Full inventory leaves installed item intact");
        p.getInventory().setItem(1, ItemStack.EMPTY);
        menu.clicked(0, 0, ClickType.QUICK_MOVE, p);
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
        CabMenu.openInstruments(first, pos, -1);
        CabMenu.openInstruments(second, pos, -1);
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

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 100)
    public static void replacingBlockInvalidatesAllOpenEditors(GameTestHelper h) {
        var level = h.getLevel();
        var pos = h.absolutePos(new BlockPos(1, 2, 1));
        var first = player(h, "CabEditor", pos);
        var second = player(h, "CabInstaller", pos);
        var cab = CabModule.CAB.get().defaultBlockState();
        level.setBlockAndUpdate(pos, cab);
        CabMenu.openInstruments(first, pos, -1);
        EquipmentMenu.open(second, pos);
        var menu = (CabMenu) ((ModularUIContainerMenu) first.containerMenu).uiHolder;
        var equipment = (EquipmentContainer) second.containerMenu;
        equipment.broadcastChanges();
        h.assertTrue(menu.isStillValid(first) && equipment.stillValid(second), "Menus open on original cab");
        level.removeBlock(pos, false);
        level.setBlockAndUpdate(pos, cab);
        h.assertTrue(!menu.isStillValid(first) && !equipment.stillValid(second), "Replacement is a new installation");
        second.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, MonitorModule.CIR.toStack());
        equipment.clicked(equipment.capacity + 27, 0, ClickType.QUICK_MOVE, second);
        var replacement = (CabBlockEntity) level.getBlockEntity(pos);
        h.assertTrue(replacement.devices().entries().isEmpty(), "Old packet cannot install on a new cab");
        first.closeContainer();
        second.closeContainer();
        level.removeBlock(pos, false);
        var signal = SignalModule.SHUNT_SIGNAL.getBlock().getEntry().defaultBlockState();
        level.setBlockAndUpdate(pos, signal);
        SignalConfigurationMenu.open(first, pos);
        var editor = (SignalConfigurationMenu) ((ModularUIContainerMenu) first.containerMenu).uiHolder;
        h.assertTrue(editor.isStillValid(first), "Signal editor opens");
        level.removeBlock(pos, false);
        level.setBlockAndUpdate(pos, signal);
        h.assertTrue(!editor.isStillValid(first), "Old signal editor cannot operate replacement signal");
        first.closeContainer();
        h.succeed();
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 100)
    public static void installedAndDisconnectedRadioHaveDifferentLifetimes(GameTestHelper h) {
        var level = h.getLevel();
        var pos = h.absolutePos(new BlockPos(1, 2, 1));
        var operator = player(h, "RadioUser", pos);
        level.setBlockAndUpdate(pos, CabModule.CAB.get().defaultBlockState());
        var cab = (CabBlockEntity) level.getBlockEntity(pos);
        cab.devices().insert(0, MonitorModule.CIR.toStack());
        var id = cab.devices().entries().getFirst().id();
        var radio = (CirInstrument) cab.devices().stationaryRuntime(id);
        for (var key : List.of("settings", "7", "9", "8")) radio.action(operator, key, 0);
        var saved = cab.saveWithoutMetadata(level.registryAccess());
        cab.loadWithComponents(saved, level.registryAccess());
        radio = (CirInstrument) cab.devices().stationaryRuntime(id);
        var restored = CirInstrument.view(radio.snapshot(operator));
        h.assertTrue(restored.radio().power() && restored.values().getFirst().equals("98"), "Live session survives reload");
        radio.action(operator, "confirm", 0);
        h.assertTrue(CirInstrument.view(radio.snapshot(operator)).page() == CirSession.Page.PASSWORD,
                "No bypass without a radio port");
        radio.action(operator, "7", 0);
        cab.devices().setLocked(0, false);
        cab.devices().exchange(operator, 0);
        var returned = operator.getInventory().items.stream().filter(i -> !i.isEmpty()).findFirst().orElseThrow();
        h.assertTrue(DeviceStack.identity(returned).equals(id), "Radio identity retained");
        var item = new CirInstrument(id, DeviceStack.state(returned));
        var off = CirInstrument.view(item.snapshot(operator));
        h.assertTrue(!off.radio().power() && off.values().getFirst().isEmpty()
                && off.page() == CirSession.Page.MAIN, "Detached radio never carries password input");
        item.action(operator, "master", 0);
        for (var key : List.of("settings", "7", "1", "master", "master")) item.action(operator, key, 0);
        h.assertTrue(CirInstrument.view(item.snapshot(operator)).values().getFirst().isEmpty(),
                "Power cycle clears the pending entry");
        item.close();
        h.succeed();
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 100)
    public static void rackItemDoesNotCarryLkjRuntimeToAnotherTrain(GameTestHelper h) {
        var access = h.getLevel().registryAccess();
        var inventory = new DeviceInventory(4, DeviceType.Role.EQUIPMENT);
        var board = MonitorModule.HOST.toStack();
        var state = new CompoundTag();
        state.putInt("SchemaVersion", 1);
        state.putString("DutySwitch", "HELPER");
        state.putUUID("AuthorizedDisplay", UUID.randomUUID());
        state.putBoolean("EverArmed", true);
        state.put("Runtime", new CompoundTag());
        state.put("Files", new CompoundTag());
        DeviceStack.state(board, state);
        inventory.insert(0, board);
        var saved = new CompoundTag();
        inventory.writeDisconnected(saved, access);
        var packed = new DeviceInventory(4, DeviceType.Role.EQUIPMENT);
        packed.read(saved, access);
        var unpowered = packed.entries().getFirst().data();
        h.assertTrue(!unpowered.contains("Runtime") && !unpowered.contains("AuthorizedDisplay")
                && !unpowered.contains("EverArmed"), "An item cannot transfer active protection to another train");
        h.assertTrue(unpowered.contains("Files") && "HELPER".equals(unpowered.getString("DutySwitch")),
                "File area and physical selectors remain on the board");
        h.assertTrue(inventory.entries().getFirst().data().contains("Runtime"), "Packing did not mutate live state");
        h.assertTrue(DeviceStack.state(inventory.remove(0)).equals(unpowered), "Board and rack removal agree");
        h.succeed();
    }
    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 100)
    public static void installedQueriesDoNotEngageRealControls(GameTestHelper h) {
        var pos = h.absolutePos(new BlockPos(1,2,1));
        var seat = pos.south();
        h.getLevel().setBlockAndUpdate(pos, CabModule.CAB.get().defaultBlockState());
        h.getLevel().setBlockAndUpdate(seat, CabModule.SEAT.get().defaultBlockState());
        var be = (CabBlockEntity)h.getLevel().getBlockEntity(pos);
        be.devices().insert(2, MonitorModule.LKJ_DISPLAY.toStack());
        var id = be.devices().entries().getFirst().id();
        var p = player(h,"QueryReview",seat);
        h.assertTrue(DriverSeatBlock.sit(h.getLevel(),seat,p,0),"seat");
        CabMenu.open(p,pos,-1);
        var menu=(CabMenu)((ModularUIContainerMenu)p.containerMenu).uiHolder;
        h.assertTrue(menu.state()==be.state && menu.isStillValid(p),"not the installed console");
        var expected = new LkjPanels.Page[]{LkjPanels.Page.CURRENT_NOTICE,LkjPanels.Page.CONDITIONS,LkjPanels.Page.NOTICES,LkjPanels.Page.STATUS,LkjPanels.Page.MAINTENANCE_QUERY,LkjPanels.Page.SETTINGS_QUERY,LkjPanels.Page.TESTS};
        int req=0;
        for (int n = 1; n <= expected.length; n++) {
            for(var key : List.of("query",String.valueOf(n),"cancel")) {
                var dev=(LkjInstrument)be.devices().stationaryRuntime(id);
                menu.action(id,key,0,dev.epoch(),++req);
                var s=be.state;
                h.assertTrue(!s.engaged && s.power==0 && s.brakeI==0 && s.brakeD==0 && s.direction==1,"handle on query "+n+" "+key);
                if(key.equals(String.valueOf(n))){
                    var live=(LkjInstrument)be.devices().stationaryRuntime(id);
                    var page=live.state().session.panels.view().page();
                    h.assertTrue(page==expected[n-1],"wrong query page "+n+" actual="+page);
                }
            }
        }
        menu.action(null, "handle0", 1, 0, ++req);
        h.assertTrue(be.state.engaged && be.state.power == 1, "unkeyed physical handle moves");
        p.getInventory().add(CabModule.KEY.toStack());
        menu.action(null, "driver_key", 1, 0, ++req);
        h.assertTrue(be.state.keyed() && !p.getInventory().contains(CabModule.KEY.toStack()), "key enters console");
        menu.action(null, "handle0", 2, 0, ++req);
        h.assertTrue(be.state.power == 2, "unmounted cab retains local handles");
        menu.action(null, "driver_key", 0, 0, ++req);
        h.assertTrue(!be.state.keyed() && p.getInventory().contains(CabModule.KEY.toStack()), "key returns to driver");
        menu.action(null, "driver_key", 1, 0, ++req);
        p.stopRiding();
        menu.action(null, "driver_key", 0, 0, ++req);
        menu.action(null, "handle0", 5, 0, ++req);
        h.assertTrue(be.state.keyed() && be.state.power == 2, "old menu after dismount");
        p.closeContainer();
        System.out.println("REVIEW3133 seats=1 LKJ query pages=" + expected.length
                + ", key transfer and dismounted controls passed");
        h.succeed();
    }
}
