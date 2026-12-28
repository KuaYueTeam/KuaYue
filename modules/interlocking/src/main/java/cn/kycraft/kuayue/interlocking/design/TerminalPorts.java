package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.ChannelKey.*;
import static cn.kycraft.kuayue.interlocking.design.StationDesign.*;

import cn.kycraft.kuayue.interlocking.design.InterlockingProject.Page;

import java.util.*;

/** Fixed pin assignments prevent an ordinary field contact from impersonating an outside line. */
final class TerminalPorts {
    enum Stage { DRAFT, CHECK, COMPILE }

    record Pin(String template, String member, Port port, Direction direction) {}

    static String mark(InterlockingProject.ExternalBinding binding) {
        return cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.key(CombinationTemplate.JSON.toJson(binding));
    }

    /** Local YX contacts only. No remote station, cable or live repeater is required to compile. */
    static List<Pin> directionPins(Profile profile) {
        if (!profile.directionCircuit()) return List.of();
        var pins = new ArrayList<Pin>();
        pins.add(new Pin("YX", "#fsj", Port.FSJ, Direction.TX));
        pins.add(new Pin("YX", "#kxj", Port.KXJ, Direction.RX));
        pins.add(new Pin("YX", "#send", Port.SEND, Direction.RX));
        pins.add(new Pin("YX", "#receive", Port.RECEIVE, Direction.RX));
        pins.add(new Pin("YX", "#supervision", Port.SUPERVISION, Direction.RX));
        if (profile.reverseDeparture())
            pins.add(new Pin("YX", "#allowChange", Port.ALLOW_CHANGE, Direction.TX));
        pins.add(new Pin("YX", "#totalAux", Port.TOTAL_AUX, Direction.TX));
        pins.add(new Pin("YX", "#receiveAux", Port.RECEIVE_AUX, Direction.TX));
        pins.add(new Pin("YX", "#sendAux", Port.SEND_AUX, Direction.TX));
        return pins;
    }

    private static boolean driven(InterlockingProject p, Page page) {
        return p.combinations.connected(page) != null;
    }

    private static List<Pin> expected(Profile profile) {
        var pins = new ArrayList<Pin>();
        if (profile.equipment() == BlockEquipment.D64) {
            for (boolean pos : List.of(true, false)) {
                var port = pos ? Port.POS : Port.NEG;
                var name = pos ? "#linePos" : "#lineNeg";
                pins.add(new Pin("64D_B1", name + "Out", port, Direction.TX));
                pins.add(new Pin("64D_B2", name + "In", port, Direction.RX));
            }
        } else {
            boolean send = profile.use() == Use.OUT;
            String type = send ? "64F_FB" : "64F_JB";
            pins.add(new Pin(type, "#lineOut", send ? Port.DEPART : Port.RESTORE, Direction.TX));
            pins.add(new Pin(type, "#lineIn", send ? Port.RESTORE : Port.DEPART, Direction.RX));
        }
        if (profile.axle())
            for (String s : List.of("#axleHealthy", "#axleClear", "#axleOccupied"))
                pins.add(new Pin("JZ", s, Port.AXLE, Direction.RX));
        return pins;
    }

    static void validate(InterlockingProject p, Stage stage) {
        var required = new LinkedHashMap<LocalPort, String>();
        var remaining = new HashMap<UUID, List<Pin>>();
        var profiles = new HashMap<UUID, Profile>();
        var dimensions = new HashMap<UUID, String>();
        var heads = new HashSet<UUID>();
        var generatedEnds = new HashMap<String, String>();
        for (var end : p.station.ends.values()) {
            String area = p.edits.blockCabinet ? "" : end.area();
            for (var code : List.of("YX", "LXZ", "64D_B1", "64D_B2", "64D_B3", "64F_FB", "64F_JB", "JZ"))
                generatedEnds.put(Station6502.boxId(area, end.gate(), code), end.gate());
            var profile = p.station.profile(end.gate());
            var t = p.station.terminal(end.gate());
            if (profile.equipment() != BlockEquipment.UNKNOWN && t != null) {
                if (profiles.putIfAbsent(t.id(), profile) != null)
                    throw new IllegalArgumentException("重复端子或计轴头");
                if (stage != Stage.DRAFT && !p.edits.blockCabinet && p.station.manages(end.area())
                        && p.edits.panels.containsKey(end.area()) && !p.plan.external.contains(end.gate())) {
                    for (var pin : directionPins(profile))
                        required.put(new LocalPort(t.id(), pin.port(), pin.direction()), p.name(end.gate()));
                }
                for (var sheet : p.sheets)
                    if (sheet.id().toString().equals(end.area()))
                        dimensions.put(
                                t.id(),
                                sheet.dimension().isBlank()
                                        ? "minecraft:overworld"
                                        : sheet.dimension());
            }
            if (!profile.outside()) continue;
            String issue = p.station.problem(end.gate());
            if (!issue.isEmpty()) throw new IllegalArgumentException(issue);
            if (remaining.putIfAbsent(t.id(), expected(profile)) != null
                    || profile.axle() && !heads.add(t.head().id()))
                throw new IllegalArgumentException("重复端子或计轴头");
        }
        var owners = new HashMap<String, UUID>();
        for (var entry : p.edits.externalBindings.entrySet()) {
            var binding = entry.getValue();
            var ch = binding.channel();
            var local = ch.local();
            var page = Page.parse(entry.getKey());
            String code = p.combinations.templateCode(page.owner());
            if (local == null) {
                if (p.edits.blockCabinet && binding.subscribe() && binding.requireLinked()
                        && !binding.publish() && ch.boundary().equals("cbi_64d:" + binding.terminalDevice())
                        && ch.slot().equals("field:" + page.member().substring(1))
                        && profiles.containsKey(UUID.fromString(binding.terminalDevice()))) continue;
                if (code.startsWith("64D_") || code.startsWith("64F_") || code.equals("JZ"))
                    throw new IllegalArgumentException("闭塞端子不能改接公共输入");
                continue;
            }
            // Two terminals of the same type can exchange places without changing
            // the station's set of pins. Check the gate of an unchanged standard wire.
            String original = p.edits.diagram.externalOrigins().get(entry.getKey());
            String gateId = generatedEnds.get(page.owner());
            if (gateId != null && (original == null || original.equals(mark(binding)))) {
                var terminal = p.station.terminal(gateId);
                if (terminal == null || !terminal.id().equals(local.terminalId()))
                    throw new IllegalArgumentException("站口端子与组合接线不符 " + p.name(page.owner())
                            + " " + page.member() + "，请核对 " + p.name(gateId) + " 的本站端子");
            }
            if (local.port().isLineSide()) {
                UUID id = local.terminalId();
                var profile = profiles.get(id);
                if (profile == null
                        || !ch.dimension().equals(dimensions.get(id))
                        || !p.combinations.inputs.containsKey(entry.getKey())
                        || !binding.requireLinked()
                        || binding.subscribe() != (local.direction() == Direction.RX)
                        || binding.publish() != (local.direction() == Direction.TX)
                        || !(directionPins(profile).contains(
                                        new Pin(code, page.member(), local.port(), local.direction()))
                                || binding.subscribe()
                                        && validLineSideRx(profile, code, page.member(), local.port())))
                    throw new IllegalArgumentException(
                            "站口端子与组合接线不符 " + p.name(page.owner()) + " " + page.member());
                String gate = required.remove(local);
                if (binding.publish() && stage != Stage.DRAFT && !driven(p, page))
                    throw new IllegalArgumentException(
                            Objects.toString(gate, "") + " " + p.name(page.owner()) + " "
                                    + local.port() + " 方向输出未接驱动");
                continue;
            }
            UUID id = local.terminalId();
            var pins = remaining.get(id);
            var assigned = owners.putIfAbsent(page.owner(), id);
            if (pins == null
                    || assigned != null && !assigned.equals(id)
                    || !ch.dimension().equals(dimensions.get(id))
                    || !p.combinations.inputs.containsKey(entry.getKey())
                    || !pins.remove(new Pin(code, page.member(), local.port(), local.direction()))
                    || binding.publish() != driven(p, page))
                throw new IllegalArgumentException(
                        "端子与本站组合接线不符 " + p.name(page.owner()) + " " + page.member());
        }
        if (!required.isEmpty()) {
            var missing = required.entrySet().iterator().next();
            throw new IllegalArgumentException(
                    missing.getValue() + " 缺少方向接点 " + missing.getKey().port());
        }
        if ((stage == Stage.COMPILE || !owners.isEmpty())
                && remaining.values().stream().anyMatch(pins -> !pins.isEmpty()))
            throw new IllegalArgumentException("缺少闭塞外线或计轴接点");
    }

    private static boolean validLineSideRx(
            Profile profile, String code, String member, Port port) {
        if ("YX".equals(code) && "#approach".equals(member) && port == Port.JG1) return true;
        if ("LXZ".equals(code) && "#arrived".equals(member) && port == Port.LQ1) return true;
        if ("YX".equals(code) && profile.equipment().automatic()) {
            return switch (member) {
                case "#depart" -> port == Port.LQ1;
                case "#second" -> port == Port.CLEAR2;
                case "#third" -> port == Port.CLEAR3;
                default -> false;
            };
        }
        return profile.outside()
                && (code.equals("64D_B1") || code.equals("64F_FB") || code.equals("64F_JB"))
                && "#approach".equals(member)
                && port == Port.JG1;
    }

    static void validate(RelayPlan.Definition d) {
        var ports = new HashSet<LocalPort>();
        var axles = new HashSet<UUID>();
        var direction = new HashSet<LocalPort>();
        for (var read : d.externalReads().values()) {
            var port = read.channel().local();
            if (port != null && port.port().isLineSide()) direction.add(port);
            if (port != null && !port.port().isLineSide() && !ports.add(port))
                throw new IllegalArgumentException("端子重复订阅");
        }
        for (var write : d.externalWrites()) {
            var port = write.channel().local();
            if (port != null && port.port().isLineSide()) direction.add(port);
            if (port != null && !port.port().isLineSide()) ports.add(port);
        }
        for (var axle : d.axleBindings()) {
            var port = axle.channel().local();
            if (port.direction() != Direction.RX
                    || !ports.add(port)
                    || !axles.add(axle.headId())
                    || !d.coils().containsKey(axle.resetCmdPage()))
                throw new IllegalArgumentException("计轴端子错误");
            for (var page : List.of(axle.healthyPage(), axle.clearPage(), axle.occupiedPage()))
                if (d.externalReads().containsKey(page)
                        || d.coils().containsKey(page)
                        || d.logic().containsKey(page)
                        || d.outputs().containsKey(page))
                    throw new IllegalArgumentException("计轴输入来源冲突");
        }
        var allowed = new HashSet<LocalPort>();
        // An interval-only machine can see the same gate but does not own its direction circuit.
        for (var id : d.terminals()) {
            var site = d.sites().get(id);
            if (site == null || site.profile() == null || !site.profile().directionCircuit()
                    || site.gate() == null || !site.gate().entry()) continue;
            var terminal = site.gate().terminal();
            if (terminal == null) throw new IllegalArgumentException("站口缺少方向端子");
            for (var pin : directionPins(site.profile()))
                if (!direction.contains(new LocalPort(terminal.id(), pin.port(), pin.direction())))
                    throw new IllegalArgumentException("站口缺少方向接点 " + pin.port());
        }
        for (var site : d.sites().values()) {
            if (site.profile() == null || !site.profile().outside()) continue;
            var gate = site.gate();
            if (gate == null
                    || !gate.entry()
                    || gate.terminal() == null
                    || !site.profile().problem().isEmpty())
                throw new IllegalArgumentException("站口配置无效");
            for (var pin : expected(site.profile()))
                allowed.add(new LocalPort(gate.terminal().id(), pin.port(), pin.direction()));
        }
        if (!ports.equals(allowed)) throw new IllegalArgumentException("编译外线端子与制式不符");
    }
}
