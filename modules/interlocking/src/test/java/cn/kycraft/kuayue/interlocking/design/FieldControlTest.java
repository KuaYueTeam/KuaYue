package cn.kycraft.kuayue.interlocking.design;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.signal.ConfiguredSignal;
import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration;
import cn.kycraft.kuayue.interlocking.signal.circuit.TrackCircuitSegment;
import cn.kycraft.kuayue.interlocking.signal.turnout.LogicalTurnout;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.*;

/** Output ownership across commissioned relay and CBI machines. */
class FieldControlTest {
    private static FieldControl.Connection machine(FieldControl.Kind kind) {
        return new FieldControl.Connection(kind, UUID.randomUUID());
    }

    private static ConfiguredSignal signal(UUID id) {
        var signal = new ConfiguredSignal(SignalConfiguration.Preset.ENTRY) {};
        signal.setId(id);
        return signal;
    }

    private static FieldControl.Proposal driving(FieldControl.Connection machine,
                                                 String key, Object device) {
        var proposal = machine.propose(Map.of(key, device));
        proposal.drive(key);
        return proposal;
    }

    private static LogicalTurnout.Drive drive(LogicalTurnout group, int slot)
            throws ReflectiveOperationException {
        var ctor = LogicalTurnout.Drive.class.getDeclaredConstructor(
                LogicalTurnout.class, int.class, BlockPos.class);
        ctor.setAccessible(true);
        return ctor.newInstance(group, slot, new BlockPos(slot, 0, 0));
    }

    @Test
    void samePhysicalOutputConflictsAcrossCbiAndRelayRegardlessOfSurveyKey() {
        var field = new FieldControl();
        var relay = machine(FieldControl.Kind.RELAY);
        var cbi = machine(FieldControl.Kind.CBI);
        var lamp = signal(UUID.randomUUID());
        field.replace(null, driving(relay, "relay/entry", lamp));

        var other = driving(cbi, "cbi/other-survey-id", lamp);
        assertEquals(Optional.of("cbi/other-survey-id"), field.check(other));
        field.replace(null, other);
        assertTrue(cbi.canWrite("cbi/other-survey-id", lamp));
        assertTrue(relay.duplicate().isPresent());
        assertTrue(relay.canWrite("relay/entry", lamp));
        assertTrue(cbi.granted());
    }

    @Test
    void reusedSurveyKeyDoesNotMergeDistinctPhysicalDevices() {
        var field = new FieldControl();
        var a = machine(FieldControl.Kind.CBI);
        var b = machine(FieldControl.Kind.RELAY);
        var first = signal(UUID.randomUUID());
        var second = signal(UUID.randomUUID());
        field.replace(null, driving(a, "copied-key", first));
        field.replace(null, driving(b, "copied-key", second));
        assertTrue(a.canWrite("copied-key", first));
        assertTrue(b.canWrite("copied-key", second));
    }

    @Test
    void turnoutSlotsShareOneGroupOwnerButCannotBeAliasedOrSplit() throws Exception {
        var group = new LogicalTurnout();
        group.setId(UUID.randomUUID());
        var first = drive(group, 0);
        var second = drive(group, 1);
        var field = new FieldControl();
        var relay = machine(FieldControl.Kind.RELAY);
        var both = relay.propose(Map.of("P0", first, "P1", second));
        both.drive("P0");
        both.drive("P1");
        field.replace(null, both);
        assertTrue(relay.canWrite("P0", first));
        assertTrue(relay.canWrite("P1", second));

        var cbi = machine(FieldControl.Kind.CBI);
        assertEquals(Optional.of("other-slot"),
                field.check(driving(cbi, "other-slot", second)));

        var duplicate = relay.propose(Map.of("P0", first, "alias", first));
        duplicate.drive("P0");
        duplicate.drive("alias");
        assertEquals(Optional.of("alias"), field.check(duplicate));
    }

    @Test
    void resourceTypeSeparatesEqualUuidsAndReadOnlyContactsNeedNoGrant() {
        var id = UUID.randomUUID();
        var lamp = signal(id);
        var section = new TrackCircuitSegment(id);
        var field = new FieldControl();
        var relay = machine(FieldControl.Kind.RELAY);
        var cbi = machine(FieldControl.Kind.CBI);
        field.replace(null, driving(relay, "signal", lamp));
        field.replace(null, driving(cbi, "section", section));
        assertTrue(relay.canWrite("signal", lamp));
        assertTrue(cbi.canWrite("section", section));

        var observer = machine(FieldControl.Kind.RELAY);
        var readOnly = observer.propose(Map.of("track-contact", section));
        field.replace(null, readOnly);
        assertTrue(observer.granted());
        assertFalse(observer.canWrite("track-contact", section));
        assertTrue(cbi.canWrite("section", section));
    }

    @Test
    void segmentProtectionIsNotADuplicateCodeOutput() {
        var section = new TrackCircuitSegment(UUID.randomUUID());
        var field = new FieldControl();
        var relay = machine(FieldControl.Kind.RELAY);
        var locked = relay.propose(Map.of("lock", section));
        locked.protect("lock");
        field.replace(null, locked);
        assertTrue(relay.hasContact("lock"));
        assertFalse(relay.canWrite("lock", section));
        assertEquals(Map.of(), section.codes());
        var coder = machine(FieldControl.Kind.CBI);
        var command = driving(coder, "code", section);
        assertTrue(field.check(command).isEmpty());
        field.replace(null, command);
        assertTrue(relay.duplicate().isEmpty());
        assertTrue(coder.duplicate().isEmpty());
        assertTrue(coder.canWrite("code", section));
        var both = relay.propose(Map.of("lock", section));
        both.protect("lock");
        both.drive("lock");
        field.reconcile(List.of(both));
        assertEquals(Optional.of("lock"), relay.duplicate());
        assertEquals(Optional.of("code"), coder.duplicate());
        assertTrue(relay.canWrite("lock", section));
        assertTrue(coder.canWrite("code", section));
    }

    @Test
    void twoDirectionsStillContendForTheWholeCircuitCodeMap() {
        var section = new TrackCircuitSegment(UUID.randomUUID());
        var field = new FieldControl();
        var up = machine(FieldControl.Kind.RELAY);
        var down = machine(FieldControl.Kind.CBI);
        field.replace(null, driving(up, "上行码", section));
        section.codes(Map.of("上行", "U"));
        assertEquals(Optional.of("下行码"),
                field.check(driving(down, "下行码", section)));
        assertEquals(Map.of("上行", "U"), section.codes());
    }

    @Test
    void duplicateAliasesAndBlockInterfacesFailWithinOrAcrossMachines() {
        var field = new FieldControl();
        var section = new TrackCircuitSegment(UUID.randomUUID());
        var cbi = machine(FieldControl.Kind.CBI);
        var aliases = cbi.propose(Map.of("3G", section, "same-3G", section));
        aliases.drive("3G");
        aliases.drive("same-3G");
        assertEquals(Optional.of("same-3G"), field.check(aliases));

        var first = machine(FieldControl.Kind.CBI);
        var blockA = first.propose(Map.of());
        blockA.blockBus("64D/A", "same-physical-block-channel");
        field.replace(null, blockA);
        var blockB = machine(FieldControl.Kind.RELAY).propose(Map.of());
        blockB.blockBus("64D/B", "same-physical-block-channel");
        assertEquals(Optional.of("64D/B"), field.check(blockB));

        var terminalA = machine(FieldControl.Kind.RELAY).propose(Map.of());
        var terminalB = machine(FieldControl.Kind.CBI).propose(Map.of());
        var terminalId = UUID.randomUUID();
        terminalA.terminal("terminal/A", terminalId);
        terminalB.terminal("terminal/B", terminalId);
        field.replace(null, terminalA);
        assertEquals(Optional.of("terminal/B"), field.check(terminalB));
    }

    @Test
    void simultaneousConnectionsWarnAndRunInEitherRestorationOrder() {
        var section = new TrackCircuitSegment(UUID.randomUUID());
        for (boolean reversed : List.of(false, true)) {
            var field = new FieldControl();
            var relay = machine(FieldControl.Kind.RELAY);
            var cbi = machine(FieldControl.Kind.CBI);
            var relayProposal = relay.propose(Map.of("relay/section", section,
                    "relay/signal", signal(UUID.randomUUID())));
            relayProposal.drive("relay/section");
            relayProposal.drive("relay/signal");
            var cbiProposal = cbi.propose(Map.of("cbi/section", section,
                    "cbi/signal", signal(UUID.randomUUID())));
            cbiProposal.drive("cbi/section");
            cbiProposal.drive("cbi/signal");
            var order = reversed ? List.of(cbiProposal, relayProposal)
                    : List.of(relayProposal, cbiProposal);
            field.connect(order);
            assertTrue(relay.duplicate().isPresent());
            assertTrue(cbi.duplicate().isPresent());
            assertTrue(relay.granted());
            assertTrue(cbi.granted());

            field.reconcile(order);
            assertTrue(relay.duplicate().isPresent());
            assertTrue(cbi.duplicate().isPresent());
            assertTrue(relay.granted());
            assertTrue(cbi.granted());
        }
    }

    @Test
    void cabinetCommandsAndFeedbackHaveOppositeOwnership() {
        String dim = "minecraft:overworld";
        String address = "cbi_64d:" + UUID.randomUUID();
        var network = new FieldControl();
        var cbi = machine(FieldControl.Kind.CBI).propose(Map.of());
        cbi.blockBus("gate", address);
        network.replace(null, cbi);
        for (String drive : List.of("bsa", "fua", "sga", "jsbj", "fsbj")) {
            var contact = FieldControl.blockDrive(ChannelKey.device(dim, address, drive));
            assertEquals(address, contact);
            var relay = machine(FieldControl.Kind.RELAY).propose(Map.of());
            relay.blockBus("cabinet", contact);
            assertTrue(network.check(relay).isPresent());
        }
        assertNull(FieldControl.blockDrive(ChannelKey.device(dim, address, "ktxz")));
        assertNull(FieldControl.blockDrive(ChannelKey.device(dim, address, "fsbj_fb")));
    }

    @Test
    void topologySwapRevokesOldDrivesBeforeNewGrants() {
        var field = new FieldControl();
        var relay = machine(FieldControl.Kind.RELAY);
        var cbi = machine(FieldControl.Kind.CBI);
        var a = signal(UUID.randomUUID());
        var b = signal(UUID.randomUUID());
        field.replace(null, driving(relay, "relay/A", a));
        field.replace(null, driving(cbi, "cbi/B", b));
        a.levels(Map.of("U", 100));
        b.levels(Map.of("U", 100));

        field.reconcile(List.of(driving(relay, "relay/B", b),
                driving(cbi, "cbi/A", a)));
        assertEquals(Map.of(), a.levels());
        assertEquals(Map.of(), b.levels());
        assertFalse(relay.canWrite("relay/A", a));
        assertFalse(cbi.canWrite("cbi/B", b));
        assertTrue(relay.canWrite("relay/B", b));
        assertTrue(cbi.canWrite("cbi/A", a));
    }

    @Test
    void staleConnectionCloseCannotClearReplacementOutput() {
        var field = new FieldControl();
        UUID machineId = UUID.randomUUID();
        var old = new FieldControl.Connection(FieldControl.Kind.CBI, machineId);
        var replacement = new FieldControl.Connection(FieldControl.Kind.CBI, machineId);
        var lamp = signal(UUID.randomUUID());
        field.replace(null, driving(old, "X", lamp));
        lamp.levels(Map.of("U", 100));
        field.replace(old, driving(replacement, "X", lamp));
        assertEquals(Map.of(), lamp.levels());
        lamp.levels(Map.of("U", 100));
        old.close();
        assertEquals(Map.of("U", 100), lamp.levels());
        assertTrue(replacement.canWrite("X", lamp));
    }
}
