package cn.kycraft.kuayue.interlocking.signal;

import cn.kycraft.kuayue.interlocking.survey.LineApprovalGameTest;

import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;

@EventBusSubscriber(modid = "kuayue", bus = EventBusSubscriber.Bus.MOD)
public class RailGameTests {
    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) {
        if ("1".equals(System.getenv("KUAYUE_CONTACT_LINE_TESTS"))) {
            event.register(cn.kycraft.kuayue.overhead_line.wire.ContactLineGameTest.class);
            return;
        }
        if ("1".equals(System.getenv("KUAYUE_SIGNAGE_TESTS"))) {
            event.register(PanelSignageGameTest.class);
            return;
        }
        if ("1".equals(System.getenv("KUAYUE_COUPLING_TESTS"))) {
            event.register(cn.kycraft.kuayue.coupling.CouplingBlockerGameTest.class);
            event.register(cn.kycraft.kuayue.coupling.CouplingCriticalGameTest.class);
            event.register(cn.kycraft.kuayue.coupling.attachment.EndFittingGameTest.class);
            event.register(cn.kycraft.kuayue.coupling.CouplingMajorMinorGameTest.class);
            return;
        }
        if ("1".equals(System.getenv("KUAYUE_CDS_TESTS"))) {
            event.register(cn.kycraft.kuayue.driving.CarriageSystemGameTest.class);
            event.register(cn.kycraft.kuayue.coupling.CouplingBlockerGameTest.class);
            event.register(cn.kycraft.kuayue.coupling.CouplingCriticalGameTest.class);
            event.register(cn.kycraft.kuayue.coupling.attachment.EndFittingGameTest.class);
            event.register(cn.kycraft.kuayue.coupling.CouplingMajorMinorGameTest.class);
            event.register(CabPortGameTest.class);
        }
        if ("1".equals(System.getenv("KUAYUE_DEVICE_TESTS"))
                || "1".equals(System.getenv("KUAYUE_CDS_TESTS"))) {
            event.register(cn.kycraft.kuayue.driving.DeviceItemsGameTest.class);
            event.register(cn.kycraft.kuayue.driving.workspace.WorkspaceMenuGameTest.class);
            event.register(cn.kycraft.kuayue.driving.MultiHostCarriageGameTest.class);
            return;
        }
        if ("1".equals(System.getenv("KUAYUE_WORKSPACE_TESTS"))) {
            event.register(cn.kycraft.kuayue.driving.workspace.WorkspaceMenuGameTest.class);
            return;
        }
        boolean interlocking = "1".equals(System.getenv("KUAYUE_INTERLOCKING_TESTS"));
        if (interlocking || "1".equals(System.getenv("KUAYUE_TURNOUT_TESTS"))) {
            if (interlocking) {
                event.register(TerminalGameTest.class);
                event.register(LineApprovalGameTest.class);
            }
            event.register(cn.kycraft.kuayue.interlocking.design.QingheTurnoutGameTest.class);
            event.register(
                    cn.kycraft.kuayue.interlocking.signal.turnout.TurnoutGroupGameTest.class);
            return;
        }
        if ("1".equals(System.getenv("KUAYUE_SIGNAL_INSTALLATION_TESTS"))) {
            event.register(SignalInsulatorCoexistenceGameTest.class);
            event.register(cn.kycraft.kuayue.interlocking.design.CircuitContinuityGameTest.class);
            event.register(TrackCircuitTeardownCleanupGameTest.class);
            event.register(PassingSignalSurveyGameTest.class);
            return;
        }
        if ("1".equals(System.getenv("KUAYUE_LKJ_REVIEW_TESTS"))) {
            event.register(SignalInsulatorCoexistenceGameTest.class);
            event.register(cn.kycraft.kuayue.driving.MultiHostCarriageGameTest.class);
            try {
                for (String method : java.util.List.of("heldFileDraftPausesAndLogoutDiscardsOnlyTheDraft",
                        "heldFileCentreStrokePersistsIndependentRailMarks"))
                    event.register(cn.kycraft.kuayue.interlocking.survey.MaintainerGameRegression.class
                            .getDeclaredMethod(method, net.minecraft.gametest.framework.GameTestHelper.class));
            } catch (NoSuchMethodException e) {
                throw new IllegalStateException("Missing survey lifecycle GameTest", e);
            }
            return;
        }
        if ("1".equals(System.getenv("KUAYUE_LKJ_MULTIHOST_TESTS"))) {
            event.register(cn.kycraft.kuayue.driving.MultiHostCarriageGameTest.class);
            return;
        }
        if ("1".equals(System.getenv("KUAYUE_LKJ_SURVEY_TESTS"))) {
            event.register(PassingSignalSurveyGameTest.class);
            return;
        }
        if ("1".equals(System.getenv("KUAYUE_LKJ_PHYSICAL_COLLECTOR_TESTS"))) {
            event.register(PhysicalCollectorIntegrationGameTest.class);
            return;
        }
        if ("1".equals(System.getenv("KUAYUE_LKJ_NATIVE_TESTS"))) {
            event.register(NativeLkjGameTest.class);
            return;
        }
        if ("1".equals(System.getenv("KUAYUE_CHANGZHU_DEMO"))) {
            event.register(
                    "1".equals(System.getenv("KUAYUE_DATUO_SURVEY"))
                            ? DatuopuSurveyGameTest.class
                            : ChangZhuGameTest.class);
            return;
        }
        ModList mods = ModList.get();
        if ("1".equals(System.getenv("KUAYUE_WHEEL_SHUNT_TESTS"))) {
            if (!mods.isLoaded("loconautics") || !mods.isLoaded("simurail"))
                throw new IllegalStateException("Wheel shunt tests require Loconautics and Simurail");
            event.register(WheelShuntGameTest.class);
            event.register(LoconauticsAxleCounterGameTest.class);
            return;
        }
        if ("1".equals(System.getenv("KUAYUE_SURVEY_REOPEN"))) {
            event.register(StationSurveyGameTest.class);
            return;
        }
        event.register(cn.kycraft.kuayue.driving.MultiHostCarriageGameTest.class);
        event.register(CabPortGameTest.class);
        event.register(CreateAxleCounterGameTest.class);
        event.register(cn.kycraft.kuayue.interlocking.survey.MaintainerGameRegression.class);
        event.register(LineApprovalGameTest.class);
        event.register(StationPlanGameTest.class);
        event.register(TerminalGameTest.class);
        event.register(SignalInsulatorCoexistenceGameTest.class);
        event.register(cn.kycraft.kuayue.interlocking.design.CircuitContinuityGameTest.class);
        event.register(TrackCircuitTeardownCleanupGameTest.class);
        event.register(PassingSignalSurveyGameTest.class);
        event.register(cn.kycraft.kuayue.interlocking.survey.AtlasPagesGameTest.class);
        if (mods.isLoaded("loconautics")) {
            event.register(AxleCounterGameTest.class);
            event.register(LoconauticsAxleCounterGameTest.class);
            if (mods.isLoaded("simurail")) {
                event.register(WheelShuntGameTest.class);
            }
        }
    }
}
