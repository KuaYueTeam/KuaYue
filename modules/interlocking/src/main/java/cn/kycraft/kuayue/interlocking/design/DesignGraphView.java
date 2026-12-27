package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;

import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.texture.TextTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.styletemplate.Sprites;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.Graph;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.port.PortDirection;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.port.PortModelOptions;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.GraphView;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.ModelElement;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.node.NodeElement;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.Capabilities;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.Model;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.*;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.definition.IPortDefinitionContext;

import dev.vfyjxf.taffy.style.FlexDirection;

import net.minecraft.network.chat.Component;

import org.joml.Vector2f;

import java.util.*;

/** Native LDLib graph and selection. The server only receives the portable railway draft. */
final class DesignGraphView extends GraphView {
    private final DesignLayout ui;
    private int fitIn;
    private int focusNode;
    private boolean nodeDragging;
    private boolean nativeTick;
    private Map<Integer, LogicPlacement.Point> placement = Map.of();

    private LogicPlacement.Point origin(Node n) {
        return placement.getOrDefault(n.id, new LogicPlacement.Point(n.x, n.y));
    }

    void align() {
        if (!editable()) return;
        sync();
        var arranged = LogicPlacement.arrange(ui.graph);
        ui.graphEdit(() -> ui.graph.nodes.forEach(n -> arranged.get(n.id).move(n)));
        focusNode = ui.node == null ? 0 : ui.node.id;
        fitIn = 2;
    }
    private final com.lowdragmc.lowdraglib2.gui.ui.elements.Selector<String> focus =
            new com.lowdragmc.lowdraglib2.gui.ui.elements.Selector<>();
    private final Map<String, Node> targets = new LinkedHashMap<>();

    private static final class RailwayGraph extends Graph {
        @Override
        protected CustomGraphModelImpl createGraphModel() {
            return new CustomGraphModelImpl(this) {
                @Override
                public boolean isCompatiblePort(PortModel a, PortModel b) {
                    if (!super.isCompatiblePort(a, b)) return false;
                    var from = a.getDirection() == PortDirection.OUTPUT ? a : b;
                    var to = from == a ? b : a;
                    // A combinational connection may not close a cycle.
                    var pending = new ArrayDeque<PortNodeModel>();
                    var seen = new HashSet<PortNodeModel>();
                    pending.add(to.getNodeModel());
                    while (!pending.isEmpty()) {
                        var n = pending.removeFirst();
                        if (n == from.getNodeModel()) return false;
                        if (!seen.add(n)) continue;
                        for (var w : getWireModels())
                            if (w != null
                                    && w.getFromPort() != null
                                    && w.getFromPort().getNodeModel() == n
                                    && w.getToPort() != null)
                                pending.add(w.getToPort().getNodeModel());
                    }
                    return true;
                }
            };
        }

        @Override
        public List<Class<? extends com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node>>
                getSupportNodes() {
            // Legal nodes depend on the current owner and the type of page.
            return List.of();
        }
    }

    private static final class RailwayNode
            extends com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node {
        final Node draft;
        final String title;
        final List<String> available;

        private Component portName(String key) {
            return available.contains(key)
                    ? Component.literal(key)
                    : Component.literal("缺少 " + key).withColor(0xff7474);
        }

        RailwayNode(DesignLayout ui, Node draft) {
            this.draft = draft;
            available =
                    draft.op == Op.READ
                            ? ui.project.visiblePorts(
                                    ui.project.combinations.scope(ui.page),
                                    draft.target,
                                    draft.range)
                            : List.of();
            this.title =
                    draft.op == Op.READ
                            ? StateReader.of(ui.project, draft).title()
                            : draft.op.sink()
                                    ? ui.project.definition(ui.page).name()
                                    : draft.op.title;
        }

        @Override
        public Component getDisplayName() {
            return Component.literal(title);
        }

        @Override
        public void onDefinePorts(IPortDefinitionContext context) {
            var n = draft;
            for (int i = 0; i < n.sources.size(); i++)
                ((NodeModel) getNodeModel())
                        .addInputPort(
                                n.socket(i),
                                TypeHandles.BOOL,
                                null,
                                null,
                                PortModelOptions.NO_EMBEDDED_CONSTANT,
                                null,
                                null)
                        .setTitle(Component.literal(n.label(i)));
            if (!n.op.sink()) {
                context.addOutputPort("out", TypeHandles.BOOL)
                        .withDisplayName(
                                n.op == Op.READ ? portName(n.port) : Component.literal("结果"));
                n.extra.forEach(
                        (id, state) ->
                                context.addOutputPort("state" + id, TypeHandles.BOOL)
                                        .withDisplayName(portName(state)));
            }
        }
    }

    @Override
    public ModelElement createAndAddModelElement(Model model) {
        boolean fresh = getModelElement(model) == null;
        var element = super.createAndAddModelElement(model);
        if (fresh
                && element instanceof NodeElement node
                && model instanceof NodeModel nativeNode
                && draft(model) != null
                && !ui.project.plan.external.contains(ui.page.owner())) {
            var op = draft(model).op;
            var title = node.getNodeTittle();
            if (title != null && !op.sink()) title.style(st -> st.backgroundTexture(toolColor(op)));
            var record = draft(model);
            var context = new NodeFields.Context(ui.project, ui.graph, ui.page, this, ui.root,
                    ui.browser::field, edit -> {
                        if (ui.flow != this || ui.graph.get(record.id) != record) return;
                        ui.attempt(() -> { ui.selectNode(record); ui.graphEdit(edit); });
                    });
            new NodeFields(context, record).mount(node, nativeNode);
            if (ui.readOnly() || !ui.project.combinations.canEdit(ui.page)) node.setActive(false);
        }
        return element;
    }

    DesignGraphView(DesignLayout ui) {
        this.ui = ui;
        // The document owns undo. The independent LDLib model history cannot restore
        // relay edits or the user fields attached to these nodes.
        header.select(".__node-graph-view_header-undo__").forEach(el -> el.setDisplay(false));
        header.select(".__node-graph-view_header-redo__").forEach(el -> el.setDisplay(false));
        header.getChildren().getFirst().addChild(focus.layout(l -> l.width(98).height(14)));
        focus.setOnValueChanged(
                value -> {
                    if (value.equals("全部条件")) {
                        fitGraphChildren(12);
                        return;
                    }
                    var output = targets.get(value);
                    if (output != null) focus(output);
                });
        getLayout().flex(1).widthPercent(100);

        graphView.addEventListener(
                UIEvents.MOUSE_DOWN,
                e -> {
                    if (e.button == 0) nodeDragging = true;
                },
                true);
        graphView.addEventListener(
                UIEvents.MOUSE_UP,
                e -> {
                    if (e.button == 0) nodeDragging = false;
                },
                true);
        graphView.addEventListener(UIEvents.MOUSE_LEAVE, e -> nodeDragging = false, true);
        graphView.addEventListener(
                UIEvents.DRAG_PERFORM,
                e -> {
                    if (e.dragHandler.draggingObject instanceof Tool tool && editable()) {
                        var local = graphView.contentRoot.getLocalMouse(e.x, e.y);
                        insert(
                                tool,
                                Math.round(local.x - graphView.contentRoot.getPositionX()),
                                Math.round(local.y - graphView.contentRoot.getPositionY()));
                        e.stopPropagation();
                    }
                },
                true);
    }

    @Override
    protected void initPanels() {} // no general-purpose variable blackboard

    private record Tool(Op op, StateReader reader) {
        String title() {
            return reader == null ? op.title : reader.title();
        }
    }

    final UIElement palette =
            new UIElement()
                    .layout(l -> l.widthPercent(100).paddingAll(3).gapAll(1).flexShrink(0))
                    .style(st -> st.backgroundTexture(Sprites.RECT_SOLID));
    private final List<Tool> tools = new ArrayList<>();

    private boolean editable() {
        return ui.flow == this
                && !ui.busy()
                && ui.graph != null
                && !ui.project.plan.external.contains(ui.page.owner())
                && !ui.readOnly()
                && ui.project.combinations.canEdit(ui.page);
    }

    private UIElement toolRow(String name) {
        var row =
                new UIElement()
                        .layout(l -> l.flexDirection(FlexDirection.ROW).gapAll(2).height(15));
        row.addChild(
                new Label()
                        .setText(Component.literal(name))
                        .layout(l -> l.width(26).paddingTop(3)));
        palette.addChild(row);
        return row;
    }

    private static ColorRectTexture toolColor(Op op) {
        return new ColorRectTexture(op == Op.READ ? 0xff38576a : 0xff504b66);
    }

    private static UIElement sockets(int count, boolean enabled) {
        var side =
                new UIElement()
                        .layout(l -> l.width(3).paddingTop(count == 2 ? 3 : 6).gapAll(3))
                        .setAllowHitTest(false);
        for (int i = 0; i < count; i++)
            side.addChild(
                    TreeIcons.icon(new ColorRectTexture(enabled ? 0xffc8d4dd : 0xff646a72), 3));
        return side;
    }

    private void addTool(UIElement row, Tool tool, boolean enabled) {
        var tint = enabled ? toolColor(tool.op) : new ColorRectTexture(0xff30383f);
        var strip =
                new UIElement()
                        .layout(
                                l ->
                                        l.flexDirection(FlexDirection.ROW)
                                                .flex(1)
                                                .height(15)
                                                .minWidth(0))
                        .style(
                                st ->
                                        st.backgroundTexture(tint)
                                                .tooltips(
                                                        Component.literal(
                                                                enabled
                                                                        ? tool.title()
                                                                        : tool.title()
                                                                                + " · 暂无对象")));
        String name = tool.reader == null ? tool.op.title : tool.reader.label();
        var label =
                new Label()
                        .setText(Component.literal(name).withColor(enabled ? 0xeeeeee : 0x858d95))
                        .textStyle(
                                t ->
                                        t.textAlignHorizontal(Horizontal.CENTER)
                                                .textWrap(TextWrap.HOVER_ROLL))
                        .layout(l -> l.flex(1).minWidth(0).paddingTop(3).height(15))
                        .setOverflowVisible(false)
                        .setAllowHitTest(false);
        strip.addChildren(sockets(tool.op.inputs, enabled), label, sockets(1, enabled));
        row.addChild(strip);
        if (!enabled) return;
        tools.add(tool);
        strip.addEventListener(
                UIEvents.MOUSE_ENTER,
                e -> strip.style(s -> s.backgroundTexture(new ColorRectTexture(0xff57718a))),
                true);
        strip.addEventListener(
                UIEvents.MOUSE_LEAVE, e -> strip.style(s -> s.backgroundTexture(tint)), true);
        // LDLib sends CLICK only when the press and release hit the same element.
        strip.addEventListener(
                UIEvents.MOUSE_DOWN,
                e -> {
                    if (e.button == 0 && editable())
                        strip.startDrag(tool, new TextTexture(tool.title()));
                });
        strip.addEventListener(
                UIEvents.CLICK,
                e -> {
                    if (e.button == 0 && editable()) insertInView(tool);
                });
    }

    private void insertInView(Tool tool) {
        float width = graphView.getContentWidth() / graphView.getScale();
        float height = graphView.getContentHeight() / graphView.getScale();
        float left = graphView.getOffsetX(), top = graphView.getOffsetY();
        int w = tool.reader == null ? 130 : 140;
        int h = tool.reader == null ? 68 : tool.reader.device() ? 260 : 74;
        float centerX = left + (width - w) / 2, centerY = top + (height - h) / 2;
        float best = Float.POSITIVE_INFINITY;
        float x = centerX, y = centerY;
        // Only the shortcut needs placement. Explicit drops always follow the pointer.
        float step = Math.max(20, Math.max(width, height) / 32);
        for (float cy = top + 6; cy + h < top + height; cy += step)
            for (float cx = left + 6; cx + w < left + width; cx += step) {
                float cost = Math.abs(centerX - cx) + Math.abs(centerY - cy);
                if (cost >= best) continue;
                for (var model : getGraph().graphModel.getNodeModels()) {
                    if (model == null || !(getModelElement(model) instanceof NodeElement el))
                        continue;
                    var pos = model.getPosition();
                    float overlapX =
                            Math.min(pos.x + el.getSizeWidth() + 8, cx + w + 8)
                                    - Math.max(pos.x, cx);
                    float overlapY =
                            Math.min(pos.y + el.getSizeHeight() + 8, cy + h + 8)
                                    - Math.max(pos.y, cy);
                    if (overlapX > 0 && overlapY > 0) cost += overlapX * overlapY;
                    if (cost >= best) break;
                }
                if (cost < best) {
                    best = cost;
                    x = cx;
                    y = cy;
                }
            }
        insert(tool, Math.round(x), Math.round(y));
    }

    private void prepareTools() {
        palette.clearAllChildren();
        tools.clear();
        boolean writable =
                !ui.project.plan.external.contains(ui.page.owner())
                        && !ui.readOnly()
                        && ui.project.combinations.canEdit(ui.page);
        palette.setDisplay(true);
        var readers = StateReader.values();
        UIElement row = toolRow("读取");
        for (int i = 0; i < readers.length; i++) {
            if (i == (readers.length + 1) / 2) row = toolRow("");
            var type = readers[i];
            addTool(
                    row,
                    new Tool(Op.READ, type),
                    writable && !type.sources(ui.project, ui.page.owner()).isEmpty());
        }
        row = toolRow("逻辑");
        for (var op : Op.values())
            if (op != Op.READ && !op.sink()) addTool(row, new Tool(op, null), writable);
    }

    @Override
    protected TreeBuilder.Menu createMenu(float x, float y) {
        var menu = TreeBuilder.Menu.start();
        if (!editable()) return menu;
        var local = graphView.contentRoot.getLocalMouse(x, y);
        int px = Math.round(local.x - graphView.contentRoot.getPositionX());
        int py = Math.round(local.y - graphView.contentRoot.getPositionY());
        for (boolean read : List.of(true, false))
            menu.branch(
                    read ? "读取状态" : "逻辑",
                    m -> {
                        for (var tool : tools)
                            if ((tool.reader != null) == read)
                                m.leaf(tool.title(), () -> insert(tool, px, py));
                    });
        if (!getSelected().isEmpty()) menu.crossLine().leaf("删除所选", this::deleteSelectedElements);
        return menu;
    }

    private void insert(Tool tool, int x, int y) {
        if (!editable() || !tools.contains(tool)) return;
        var reader = tool.reader;
        var op = tool.op;
        sync();
        ui.attempt(
                () -> {
                    Node[] added = {null};
                    ui.mutateGraph(() -> added[0] =
                            reader != null
                                    ? reader.add(ui.project, ui.page.owner(), ui.graph, x, y)
                                    : ui.graph.add(op, "", "", x, y));
                    var n = added[0];
                    var model =
                            getGraph()
                                    .graphModel
                                    .createNodeModel(new RailwayNode(ui, n), new Vector2f(x, y));
                    clearAllSelected();
                    addSelected(model);
                    ui.selectNode(n);
                });
    }

    boolean viewportReady() {
        return sized() && (fitIn == 0 || focusNode != 0);
    }

    private boolean sized() {
        return getGraph() != null && graphView.getContentWidth() > 1 && graphView.getContentHeight() > 1;
    }

    void viewport(net.minecraft.nbt.CompoundTag view, boolean restore) {
        float scale = graphView.getScale();
        float width = graphView.getContentWidth(), height = graphView.getContentHeight();
        String page = ui.page.id().toString();
        if (!restore) {
            view.putString("logic.page", page);
            view.putFloat("logic.scale", scale);
            view.putFloat("logic.centerX", graphView.getOffsetX() + width / (2 * scale));
            view.putFloat("logic.centerY", graphView.getOffsetY() + height / (2 * scale));
            return;
        }
        // An explicit reference jump has priority over a camera echo from the same page.
        if (!page.equals(view.getString("logic.page")) || focusNode != 0) return;
        fitIn = 0;
        scale = Math.clamp(view.getFloat("logic.scale"), .1f, 16f);
        float x = Math.clamp(view.getFloat("logic.centerX"), -1000000f, 1000000f);
        float y = Math.clamp(view.getFloat("logic.centerY"), -1000000f, 1000000f);
        float dx = width / (2 * scale), dy = height / (2 * scale);
        super.fitGraph(x - dx, y - dy, x + dx, y + dy, 0);
    }

    void bind(boolean fit) {
        if (ui.graph == null) {
            clearGraph();
            return;
        }
        prepareTools();
        var draft = ui.graph;
        placement = LogicPlacement.display(draft);
        var graph = new RailwayGraph();
        Map<Integer, NodeModel> models = new HashMap<>();
        for (var node : draft.nodes) {
            var model =
                    graph.graphModel.createNodeModel(
                            new RailwayNode(ui, node), new Vector2f(origin(node).x(), origin(node).y()));
            if (node.op.sink()) {
                model.setCapability(Capabilities.DELETABLE, false);
                model.setCapability(Capabilities.COPIABLE, false);
            }
            models.put(node.id, model);
            for (int pin : node.extra.keySet()) models.put(pin, model);
        }
        for (var node : draft.nodes) {
            var target = models.get(node.id);
            for (int i = 0; i < node.sources.size(); i++) {
                int src = node.sources.get(i);
                var source = models.get(Math.abs(src));
                if (source != null)
                    graph.graphModel.createWire(
                            target.getInputsById().get(node.socket(i)),
                            source.getOutputsById()
                                    .get(src == draft(source).id ? "out" : "state" + src));
            }
        }
        loadGraph(graph);
        if (ui.node != null && models.containsKey(ui.node.id)) addSelected(models.get(ui.node.id));
        targets.clear();
        targets.put("输出位置", draft.output());
        focus.setDisplay(!targets.isEmpty());
        if (!targets.isEmpty()) {
            var labels = new ArrayList<>(targets.keySet());
            labels.add("全部条件");
            focus.setCandidates(labels)
                    .setSelected(
                            !fit && labels.contains(focus.getValue())
                                    ? focus.getValue()
                                    : labels.getFirst(),
                            false);
        }
        if (fit) fitIn = 3;
    }

    // LDLib schedules a full fit after each model reload. Leave the camera alone on
    // edits. On a new page our own delayed fit follows the referenced node or output.
    @Override
    public void fitGraphChildren() {
        if (!nativeTick) super.fitGraphChildren();
    }

    @Override
    public void fitGraph(float minX, float minY, float maxX, float maxY, float padding) {
        // Center short diagrams at normal text size without limiting manual zoom.
        float extra = Math.max(0f, (graphView.getContentWidth() - (maxX - minX)) / 2f - padding);
        super.fitGraph(minX - extra, minY, maxX + extra, maxY, padding);
    }

    private void focus(Node output) {
        var pending = new ArrayDeque<Node>();
        pending.add(output);
        var seen = new HashSet<Node>();
        float x = origin(output).x(), y = origin(output).y(), right = x + 100, bottom = y + 38;
        while (!pending.isEmpty()) {
            var n = pending.removeFirst();
            if (!seen.add(n)) continue;
            var at = origin(n);
            x = Math.min(x, at.x());
            y = Math.min(y, at.y());
            right = Math.max(right, at.x() + LogicPlacement.width(n));
            bottom = Math.max(bottom, at.y() + LogicPlacement.height(n));
            for (int input : n.sources) {
                var source = ui.graph.get(input);
                if (source != null) pending.add(source);
            }
        }
        // Keep large diagrams legible. “全部条件” still fits the complete graph on demand.
        float viewport = graphView.getContentHeight() * 1.18f;
        if ((output.op != Op.CODE || seen.size() > 12)
                && (bottom - y > viewport * 1.22f
                        || right - x > graphView.getContentWidth() * 1.4f)) {
            float center = origin(output).y() + Math.min(LogicPlacement.height(output), viewport * .8f) * .5f;
            y = center - viewport * .5f;
            bottom = center + viewport * .5f;
            x = right - graphView.getContentWidth() * 1.18f;
        }
        fitGraph(x, y, right, bottom, 10);
    }

    private static Node draft(Object obj) {
        return obj instanceof CustomNodeModelImpl m && m.getNode() instanceof RailwayNode r
                ? r.draft
                : null;
    }

    void locate(Node node) {
        if (getGraph() == null) return;
        for (var m : getGraph().graphModel.getNodeModels())
            if (draft(m) == node) {
                clearAllSelected();
                addSelected(m);
                ui.selectNode(node);
                // The destination tab can still have its hidden layout until LDLib's next pass.
                focusNode = node.id;
                fitIn = 3;
                return;
            }
    }

    @Override
    public void screenTick() {
        nativeTick = true;
        try {
            super.screenTick();
        } finally {
            nativeTick = false;
        }
        if (ui.flow != this || getGraph() == null || ui.graph == null) return;
        if (fitIn > 0 && sized() && --fitIn == 0) {
            var target = ui.graph.get(focusNode);
            focusNode = 0;
            if (target != null) {
                float width = graphView.getContentWidth();
                float height = graphView.getContentHeight();
                float x = origin(target).x() + LogicPlacement.width(target) * .5f - width * .45f;
                float y = origin(target).y() + Math.min(LogicPlacement.height(target), height * .8f) * .5f - height * .5f;
                fitGraph(x, y, x + width, y + height, 0);
                ui.graphCameraChanged.run();
            } else if (focus.isDisplayed() && !targets.isEmpty())
                focus(targets.values().iterator().next());
            else fitGraphChildren(12);
        }
        if (ui.busy() || isWireDragging()) return;
        sync();
        Node chosen = getSelected().size() == 1 ? draft(getSelected().iterator().next()) : null;
        if (chosen != ui.node) ui.selectNode(chosen);
    }

    void sync() {
        if (ui.flow != this
                || getGraph() == null
                || ui.graph == null
                || ui.busy()
                || ui.readOnly()
                || !ui.project.combinations.canEdit(ui.page)
                || ui.project.plan.external.contains(ui.page.owner())) return;
        var model = getGraph().graphModel;
        Map<Node, List<Integer>> sources = new LinkedHashMap<>();
        // LDLib preserves the indices of removed nodes and wires with null entries.
        boolean changed = false;
        for (var nativeNode : model.getNodeModels()) {
            var n = draft(nativeNode);
            if (n == null) continue;
            sources.put(n, new ArrayList<>(Collections.nCopies(n.sources.size(), 0)));
            var pos = nativeNode.getPosition();
            var displayed = origin(n);
            if (displayed.x() != Math.round(pos.x) || displayed.y() != Math.round(pos.y)) changed = true;
        }
        for (var wire : model.getWireModels()) {
            if (wire == null) continue;
            var from = wire.getFromPort();
            var to = wire.getToPort();
            if (from == null || to == null) continue;
            var a = draft(from.getNodeModel());
            var b = draft(to.getNodeModel());
            if (a == null || b == null || !sources.containsKey(b)) continue;
            int index = b.socket(to.getPortId());
            if (index < 0) continue;
            String pin = from.getPortId();
            int output = pin.startsWith("state") ? Integer.parseInt(pin.substring(5)) : a.id;
            sources.get(b).set(index, output);
        }
        if (!sources.containsKey(ui.graph.output())
                || !new java.util.HashSet<>(ui.graph.nodes).containsAll(sources.keySet())) {
            bind(false);
            return;
        }
        boolean rewired =
                sources.size() != ui.graph.nodes.size()
                        || sources.entrySet().stream()
                                .anyMatch(e -> !e.getValue().equals(e.getKey().sources));
        if (!changed && !rewired) return;
        if (!rewired && nodeDragging) return;
        boolean[] ports = {false};
        ui.mutateGraph(() -> {
            ui.graph.nodes.removeIf(n -> !sources.containsKey(n));
            for (var nativeNode : model.getNodeModels()) {
                var n = draft(nativeNode);
                if (n == null) continue;
                n.x = Math.round(nativeNode.getPosition().x);
                n.y = Math.round(nativeNode.getPosition().y);
            }
            if (rewired) {
                var connections = new LinkedHashMap<Integer, List<Integer>>();
                sources.forEach((node, values) -> connections.put(node.id, values));
                DesignOperations.rewire(ui.project, ui.page, connections);
            }
            // A missing field stays wired until the player moves its last connection.
            ports[0] = rewired && ui.project.combinations.refresh(ui.graph);
        });
        placement = Map.of();
        if (rewired) ui.dirtyInspector = true;
        if (ports[0]) bind(false);
        ui.selectNode(null);
    }
}
