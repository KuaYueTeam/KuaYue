package cn.kycraft.kuayue.interlocking.signal;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.interlocking.signal.line.*;
import cn.kycraft.lattice.registration.minecraft.block.BlockReg;
import cn.kycraft.lattice.create.registration.edge_point.TrackEdgePointReg;
import cn.kycraft.kuayue.interlocking.signal.passing.*;
import cn.kycraft.kuayue.interlocking.signal.shunt.*;
import cn.kycraft.kuayue.interlocking.signal.turnout.*;
import cn.kycraft.kuayue.interlocking.survey.*;
import cn.kycraft.lattice.registration.minecraft.item.ItemReg;
import cn.kycraft.kuayue.interlocking.signal.axle.AxleCounter;
import cn.kycraft.kuayue.interlocking.signal.axle.AxleCounterBlock;
import cn.kycraft.kuayue.interlocking.signal.axle.AxleCounterBlockEntity;
import cn.kycraft.kuayue.interlocking.signal.circuit.*;
import cn.kycraft.kuayue.interlocking.signal.entry.StationEntry;
import cn.kycraft.kuayue.interlocking.signal.entry.StationEntryBlock;
import cn.kycraft.kuayue.interlocking.signal.entry.StationEntryBlockEntity;
import cn.kycraft.kuayue.interlocking.signal.platform.StationExit;
import cn.kycraft.kuayue.interlocking.signal.platform.StationExitBlock;
import cn.kycraft.kuayue.interlocking.signal.platform.StationExitBlockEntity;
import io.micronaut.context.annotation.Context;
import jakarta.annotation.PostConstruct;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceRegistry;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceSystemType;
import cn.kycraft.lattice.create.content.train.signal.BoundarySegmentRegistry;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.CreativeModeTabs;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;


@Context()
public class SignalModule {
    public static final TrackEdgePointReg<InterstationTerminal> TERMINAL =
            new TrackEdgePointReg<>("interstation_terminal", InterstationTerminal::new)
                    .setParent(KuaYue.REGISTRY);
    public static final BlockReg<TerminalBox> TERMINAL_BOX =
            BlockReg.of("terminal_box", TerminalBox::new)
                    .withBlockItem("terminal_box", () -> TerminalBox.Tool::new)
                    .setParent(KuaYue.REGISTRY);
    public static final ItemReg<TerminalBox.Module> LINE_MODULE =
            ItemReg.of("line_module", TerminalBox.Module::new)
                    .tabToByKey(CreativeModeTabs.TOOLS_AND_UTILITIES::location)
                    .setParent(KuaYue.REGISTRY);
    public static final TrackEdgePointReg<DivisionPoint> DIVISION_POINT =
            new TrackEdgePointReg<>("signal_division", DivisionPoint::new).setParent(KuaYue.REGISTRY);
    public static final BlockReg<BoundarySign> BOUNDARY_SIGN =
            BlockReg.of("signal_boundary_sign", BoundarySign::new)
                    .withBlockItem("signal_boundary_sign", () -> BoundarySignItem::new)
                    .setParent(KuaYue.REGISTRY);
    public static SignalDeviceRegistry<StationEntryBlock, StationEntryBlockEntity, StationEntry> STATION_ENTRY =
            new SignalDeviceRegistry<>(
                    "station_entry",
                    StationEntryBlock::new,
                    StationEntryBlockEntity::new,
                    StationEntry::new
            ).setParent(KuaYue.REGISTRY);

    public static SignalDeviceRegistry<StationExitBlock, StationExitBlockEntity, StationExit> STATION_EXIT =
            new SignalDeviceRegistry<>(
                    "station_exit",
                    StationExitBlock::new,
                    StationExitBlockEntity::new,
                    StationExit::new
            ).setParent(KuaYue.REGISTRY);

    public static SignalDeviceRegistry<TrackInsulatorBlock, TrackInsulatorBlockEntity, TrackInsulator> INSULATOR =
            new SignalDeviceRegistry<>(
                    "track_insulator",
                    TrackInsulatorBlock::new,
                    TrackInsulatorBlockEntity::new,
                    TrackInsulator::new
            ).setParent(KuaYue.REGISTRY);

    public static final SignalDeviceRegistry<LogicalTurnoutBlock, LogicalTurnoutBlockEntity, LogicalTurnout> LOGICAL_TURNOUT =
            new SignalDeviceRegistry<>("logical_turnout", LogicalTurnoutBlock::new, LogicalTurnoutBlockEntity::new,
                    LogicalTurnout::new,TurnoutItem::new).setParent(KuaYue.REGISTRY);

    public static final SignalDeviceRegistry<PassingSignalBlock, PassingSignalBlockEntity, PassingSignal> PASSING_SIGNAL =
            new SignalDeviceRegistry<>("passing_signal", PassingSignalBlock::new, PassingSignalBlockEntity::new,
                    PassingSignal::new).setParent(KuaYue.REGISTRY);

    public static final SignalDeviceRegistry<ShuntSignalBlock, ShuntSignalBlockEntity, ShuntSignal> SHUNT_SIGNAL =
            new SignalDeviceRegistry<>("shunt_signal", ShuntSignalBlock::new, ShuntSignalBlockEntity::new,
                    ShuntSignal::new).setParent(KuaYue.REGISTRY);

    public static final SignalDeviceRegistry<AxleCounterBlock, AxleCounterBlockEntity, AxleCounter> AXLE_COUNTER =
            new SignalDeviceRegistry<>("axle_counter", AxleCounterBlock::new, AxleCounterBlockEntity::new,
                    AxleCounter::new).setParent(KuaYue.REGISTRY);

    public static final ItemReg<Item> CRANK =
            ItemReg.of("turnout_crank", properties -> new Item(properties.stacksTo(1))).tabToByKey(CreativeModeTabs.TOOLS_AND_UTILITIES::location).setParent(KuaYue.REGISTRY);

    public static final ItemReg<SurveyPaper> STATION_PLAN =
            ItemReg.of("station_plan", SurveyPaper::new).tabToByKey(CreativeModeTabs.TOOLS_AND_UTILITIES::location).setParent(KuaYue.REGISTRY);
    public static final ItemReg<SurveyPaper> RAILWAY_ATLAS =
            ItemReg.of("railway_atlas", SurveyPaper::new).tabToByKey(CreativeModeTabs.TOOLS_AND_UTILITIES::location).setParent(KuaYue.REGISTRY);

    public static final ItemReg<LineApproval> LINE_APPROVAL =
            ItemReg.of("line_approval", LineApproval::draft).tabToByKey(CreativeModeTabs.TOOLS_AND_UTILITIES::location).setParent(KuaYue.REGISTRY);
    public static final ItemReg<LineApproval> SEALED_LINE_APPROVAL =
            ItemReg.of("sealed_line_approval", LineApproval::new).setParent(KuaYue.REGISTRY);
    public static final ItemReg<LineApproval> BLANK_LINE_CARD =
            ItemReg.of("blank_line_card", LineApproval::new).tabToByKey(CreativeModeTabs.TOOLS_AND_UTILITIES::location).setParent(KuaYue.REGISTRY);
    public static final ItemReg<LineApproval> PENDING_LINE_CARD =
            ItemReg.of("pending_line_card", LineApproval::new).setParent(KuaYue.REGISTRY);
    public static final ItemReg<LineApproval> LINE_CARD =
            ItemReg.of("line_card", LineApproval::new).setParent(KuaYue.REGISTRY);
    public static final ItemReg<Item> SEAL =
            ItemReg.of("seal", properties -> new Item(properties.stacksTo(1))).tabToByKey(CreativeModeTabs.TOOLS_AND_UTILITIES::location).setParent(KuaYue.REGISTRY);

    public static ResourceLocation INSULATOR_SEGMENT_ID =  ResourceLocation.tryBuild(KuaYue.MODID, "track_circuit");

    @Inject() @Named("modEventBus")
    IEventBus eventBus;
    @Inject @Named("forgeEventBus")
    IEventBus forgeEventBus;
    @PostConstruct
    public void init() {
        cn.kycraft.kuayue.storage.Workstation.Programs.drawings(new cn.kycraft.kuayue.interlocking.survey.SurveyScan());
        eventBus.addListener(RegisterPayloadHandlersEvent.class, SurveyInput::register);
        eventBus.addListener(RegisterPayloadHandlersEvent.class, BoundaryEditor::register);
        eventBus.addListener(RegisterPayloadHandlersEvent.class, TerminalLabels::register);
        eventBus.addListener(RegisterPayloadHandlersEvent.class, PaperPacket::register);
        eventBus.addListener(RegisterPayloadHandlersEvent.class, TurnoutItem::register);
        eventBus.addListener(RegisterPayloadHandlersEvent.class, SignalConfigurationPackets::register);
        this.eventBus.addListener(this::onFMLCommonSetupEvent);
        this.eventBus.addListener(RegisterEvent.class, e->e.register(Registries.SOUND_EVENT, registry->
                registry.register(LogicalTurnoutBlockEntity.MOTOR.getLocation(),LogicalTurnoutBlockEntity.MOTOR)));
        this.eventBus.addListener(
                (BuildCreativeModeTabContentsEvent event) -> {
                    if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) {
                        event.accept(BOUNDARY_SIGN.getEntry());
                        event.accept(TERMINAL_BOX.getEntry());
                        event.accept(STATION_ENTRY.getBlock().getEntry());
                        event.accept(STATION_EXIT.getBlock().getEntry());
                        event.accept(PASSING_SIGNAL.getBlock().getEntry());
                        event.accept(SHUNT_SIGNAL.getBlock().getEntry());
                        event.accept(INSULATOR.getBlock().getEntry());
                        event.accept(AXLE_COUNTER.getBlock().getEntry());
                        event.accept(LOGICAL_TURNOUT.getBlock().getEntry());
                    }
                });
        this.eventBus.addListener(RegisterEvent.class, event -> event.register(Registries.RECIPE_SERIALIZER,
                ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "copy_survey_document"), () -> CopySurveyDocument.SERIALIZER));
        PaperMenu.register();
        SignalConfigurationMenu.register();
        forgeEventBus.addListener(SignalConfigurationMenu::tick);
        forgeEventBus.addListener(PaperMenu::sync);
        forgeEventBus.addListener(PaperMenu::close);
        forgeEventBus.addListener(LineApproval::updateAnvil);
        forgeEventBus.addListener(TrainSignalCollector::collectPhysicalContacts);
        forgeEventBus.addListener(EventPriority.HIGHEST, TrainSignalCollector::publishChanges);
        forgeEventBus.addListener((ServerTickEvent.Post e) -> LogicalTurnout.finishTravel());
        forgeEventBus.addListener((ServerStoppedEvent e) -> LogicalTurnout.clearPendingDerails());
    }

    public static final ResourceLocation BOGEY_CIRCUIT_CONNECTOR_ID =
            ResourceLocation.tryBuild(KuaYue.MODID, "bogey_circuit_connector");

    private static boolean bogeyCircuitConnectorRegistered = false;

    public static final TrainDeviceSystemType<BogeyCircuitConnectorDevice> BOGEY_CIRCUIT_CONNECTOR =
            new TrainDeviceSystemType<>(BogeyCircuitConnectorDevice::new);

    public synchronized void onFMLCommonSetupEvent(FMLCommonSetupEvent event) {
        BoundarySegmentRegistry.register(
                INSULATOR_SEGMENT_ID,
                INSULATOR.getEdgePoint().getEntry(),
                TrackCircuitSegment::new
        );

        if (!bogeyCircuitConnectorRegistered && TrainDeviceRegistry.get(BOGEY_CIRCUIT_CONNECTOR_ID) == null) {
            TrainDeviceRegistry.register(
                    BOGEY_CIRCUIT_CONNECTOR_ID,
                    BOGEY_CIRCUIT_CONNECTOR,
                    true
            );
            bogeyCircuitConnectorRegistered = true;
        }
    }

}
