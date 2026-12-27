package cn.kycraft.kuayue.interlocking.signal.line;

import cn.kycraft.kuayue.interlocking.signal.SignalModule;
import cn.kycraft.kuayue.interlocking.signal.axle.AxleCounterBlockEntity;
import cn.kycraft.kuayue.interlocking.signal.entry.StationEntryBlockEntity;
import cn.kycraft.kuayue.interlocking.signal.line.TerminalLines.*;
import cn.kycraft.kuayue.interlocking.survey.*;

import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.BlockHitResult;

import java.util.*;

/** Select an existing entry, optionally a head, then place a box or click an installed box. */
@net.neoforged.fml.common.EventBusSubscriber(modid = "kuayue")
public final class TerminalBox extends Block {
    @net.neoforged.bus.api.SubscribeEvent
    public static void allowMaintenance(
            net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND
                || !event.getEntity().isShiftKeyDown()
                || !(event.getLevel().getBlockState(event.getPos()).getBlock()
                        instanceof TerminalBox)) return;
        var s = event.getItemStack();
        if (s.isEmpty() || s.getItem() instanceof Module
                || com.simibubi.create.AllItems.WRENCH.isIn(s))
            event.setUseBlock(net.neoforged.neoforge.common.util.TriState.TRUE);
    }

    public TerminalBox(Properties p) {
        super(p.strength(2f).pushReaction(PushReaction.BLOCK));
    }

    private static CompoundTag data(ItemStack s) {
        return s.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
    }

    private static void tell(Player p, String s) {
        p.displayClientMessage(Component.literal(s), false);
    }

    private static String head(SurveyRails.Terminal row) {
        return row.head() == null
                ? "未接计轴"
                : row.head().id().toString().substring(0, 8)
                        + (row.intoPositive() ? " 正向入区间" : " 反向入区间");
    }

    private static void give(Player p, ItemStack s) {
        if (!p.addItem(s)) p.drop(s, false);
    }

    public static final class Module extends Item {
        public Module(Properties props) {
            super(props.stacksTo(1));
        }

        private static String label(ItemStack stack) {
            var name = stack.get(DataComponents.CUSTOM_NAME);
            return name == null ? "" : name.getString();
        }

        static ItemStack item(Card c) {
            var stack = new ItemStack(SignalModule.LINE_MODULE.getEntry());
            stack.set(DataComponents.CUSTOM_DATA, CustomData.of(c.save()));
            if (!c.label().isEmpty())
                stack.set(DataComponents.CUSTOM_NAME, Component.literal(c.label()));
            return stack;
        }

        @Override
        public void appendHoverText(
                ItemStack stack, TooltipContext ctx, List<Component> lines, TooltipFlag flag) {
            var card = Card.read(data(stack));
            lines.add(Component.literal(card == null ? "右键拆出一对通信模块" : card.name() + " · 右键查找互补模块"));
        }

        @Override
        public InteractionResultHolder<ItemStack> use(
                Level level, Player player, InteractionHand hand) {
            var stack = player.getItemInHand(hand);
            if (level instanceof ServerLevel server) {
                var card = Card.read(data(stack));
                if (card == null) {
                    UUID pair = UUID.randomUUID();
                    var label = label(stack);
                    player.setItemInHand(hand, item(new Card(pair, false, label)));
                    give(player, item(new Card(pair, true, label)));
                } else {
                    var rows = TerminalLines.get(server).slots(card);
                    if (rows.isEmpty()) tell(player, card.name() + " · 另一枚尚未安装");
                    for (var r : rows)
                        tell(
                                player,
                                r.card.name()
                                        + " · "
                                        + r.title()
                                        + " · "
                                        + TerminalLines.get(server).diagnose(r));
                }
            }
            return InteractionResultHolder.sidedSuccess(
                    player.getItemInHand(hand), level.isClientSide);
        }
    }

    public static final class Tool extends BlockItem {
        public Tool(Block b, Item.Properties p) {
            super(b, p.stacksTo(1));
        }

        @Override
        public void appendHoverText(
                ItemStack stack, TooltipContext ctx, List<Component> lines, TooltipFlag flag) {
            lines.add(Component.literal("选进站机 → 可选计轴头 → 放置或点已有箱"));
            lines.add(Component.literal("空手右击查看切排，潜行空手右击填写本排方向名称。"));
            lines.add(Component.literal("空手选排，潜行操作备用槽。计轴复零请在盘面确认。"));
        }

        @Override
        public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext ctx) {
            if (ctx.getHand() != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
            if (!(ctx.getLevel() instanceof ServerLevel level)) return InteractionResult.SUCCESS;
            Player player = ctx.getPlayer();
            var pos = ctx.getClickedPos();
            if (player == null || !player.mayBuild() || !level.mayInteract(player, pos))
                return InteractionResult.FAIL;
            var n = data(stack);
            var lines = TerminalLines.get(level);
            try {
                if (level.getBlockEntity(pos) instanceof StationEntryBlockEntity entry) {
                    if (entry.signal() == null) throw new IllegalArgumentException("进站机未完成安装");
                    var site = TerminalLines.find(entry.signal().id);
                    if (site == null) throw new IllegalArgumentException("请等待轨道拓扑就绪");
                    n.putUUID("Gate", entry.signal().id);
                    n.putString("Point", site.point().key());
                    n.putBoolean("Forward", site.forward());
                    n.remove("Head");
                    tell(player, entry.signal().number() + " · 已选进站机，沿防护反向接区间。可继续选计轴头");
                } else {
                    if (!n.hasUUID("Gate")) throw new IllegalArgumentException("请先点选已安装的进站信号机");
                    UUID gate = n.getUUID("Gate");
                    var selected = TerminalLines.find(gate);
                    if (selected == null
                            || !selected.point().key().equals(n.getString("Point"))
                            || selected.forward() != n.getBoolean("Forward"))
                        throw new IllegalArgumentException("进站机已变动，请重新选择");
                    if (level.getBlockEntity(pos) instanceof AxleCounterBlockEntity counter) {
                        if (counter.counter() == null) throw new IllegalArgumentException("计轴头未安装");
                        var id = counter.counter().id;
                        var site = TerminalLines.find(gate);
                        Boolean into = site == null ? null : TerminalLines.trace(site, id, true);
                        if (into == null) throw new IllegalArgumentException("请选同股外方的计轴头");
                        var head = TerminalLines.measure(site.graph(), id);
                        if (head == null) throw new IllegalArgumentException("计轴头已失效");
                        n.putUUID("Head", id);
                        n.putString("HeadPoint", head.point().key());
                        n.putBoolean("Into", into);
                        tell(
                                player,
                                "计轴头 "
                                        + id.toString().substring(0, 8)
                                        + (into ? " 正向入区间" : " 反向入区间"));
                    } else {
                        if (level.getBlockState(pos).getBlock()
                                instanceof
                                cn.kycraft.kuayue.interlocking.signal.ConfiguredSignalBlock<?>)
                            throw new IllegalArgumentException("只能选进站信号机");
                        var place = new BlockPlaceContext(ctx);
                        boolean append = level.getBlockState(pos).is(getBlock());
                        var box = append ? pos : place.getClickedPos();
                        var id = n.hasUUID("Head") ? n.getUUID("Head") : null;
                        var preview = lines.preview(level, box, gate, id);
                        if (id != null
                                && (!preview.head().point().key().equals(n.getString("HeadPoint"))
                                        || preview.intoPositive() != n.getBoolean("Into")))
                            throw new IllegalArgumentException("计轴头已变动，请重新选择");
                        if (!append && !super.place(place).consumesAction())
                            return InteractionResult.FAIL;
                        if (!level.getBlockState(box).is(getBlock())) return InteractionResult.FAIL;
                        var row = lines.install(level, box, gate, id);
                        tell(player, row.title() + " · " + head(row.terminal));
                        for (String key :
                                List.of("Head", "Gate", "HeadPoint", "Into", "Point", "Forward"))
                            n.remove(key);
                    }
                }
                stack.set(DataComponents.CUSTOM_DATA, CustomData.of(n));
                return InteractionResult.SUCCESS;
            } catch (IllegalArgumentException ex) {
                tell(player, ex.getMessage());
                return InteractionResult.FAIL;
            }
        }

        @Override
        public InteractionResult useOn(UseOnContext ctx) {
            return InteractionResult.FAIL;
        }
    }

    private record Selection(UUID row, long revision) {}
    private final Map<Player, Map<GlobalPos, Selection>> selected = new WeakHashMap<>();

    private static Selection selection(Row row) {
        return new Selection(row.id(), row.change());
    }

    private void action(ServerLevel server, BlockPos pos, Player p, ItemStack stack) {
        var db = TerminalLines.get(server);
        var rows = db.at(pos);
        if (rows.isEmpty()) {
            tell(p, "请手持端子箱选进站机后点此箱");
            return;
        }
        var box = GlobalPos.of(server.dimension(), pos.immutable());
        var choices = selected.computeIfAbsent(p, ignored -> new HashMap<>());
        var last = choices.get(box);
        var r = rows.stream().filter(a -> selection(a).equals(last)).findFirst().orElse(null);
        boolean spare = p.isShiftKeyDown();
        if (r == null) {
            if ((spare || !stack.isEmpty()) && (last != null || rows.size() > 1)) {
                tell(p, "请先空手右键重新选择端子排");
                return;
            }
            r = rows.getFirst();
        } else if (stack.isEmpty() && !spare) {
            r = rows.get((rows.indexOf(r) + 1) % rows.size());
        }
        var current = spare ? r.spare : r.card;
        if (!p.mayBuild() || !server.mayInteract(p, pos)) return;
        if (stack.isEmpty() && spare) {
            choices.put(box, selection(r));
            if (p instanceof net.minecraft.server.level.ServerPlayer player) TerminalLabels.open(player, r);
            return;
        }
        if (com.simibubi.create.AllItems.WRENCH.isIn(stack)) {
            if (current != null) {
                give(p, Module.item(current));
                if (spare) r.spare = null;
                else r.card = null;
                if (spare) db.setDirty();
                else db.changed(r);
            } else if (spare && r.card == null) {
                choices.put(box, selection(r));
                db.remove(r);
                tell(p, "已拆除端子排");
                return;
            }
        } else if (stack.getItem() instanceof Module) {
            var card = Card.read(data(stack));
            if (card == null) {
                tell(p, "先对空右键拆出模块");
                return;
            }
            if (current != null) {
                tell(p, "插槽已占用，持扳手取出");
                return;
            }
            card = new Card(card.pair(), card.b(), Module.label(stack));
            if (spare) r.spare = card;
            else r.card = card;
            stack.shrink(1);
            if (spare) db.setDirty();
            else db.changed(r);
        }
        choices.put(box, selection(r));
        tell(
                p,
                (rows.indexOf(r) + 1)
                        + "/"
                        + rows.size()
                        + " · "
                        + r.title()
                        + " · "
                        + head(r.terminal)
                        + " · 工作 "
                        + (r.card == null ? "空" : r.card.name())
                        + " · 备用 "
                        + (r.spare == null ? "空" : r.spare.name())
                        + " · "
                        + db.diagnose(r));
    }

    @Override
    protected ItemInteractionResult useItemOn(
            ItemStack stack,
            BlockState state,
            Level l,
            BlockPos pos,
            Player p,
            InteractionHand hand,
            BlockHitResult hit) {
        if (hand != InteractionHand.MAIN_HAND)
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (l instanceof ServerLevel server) action(server, pos, p, stack);
        return ItemInteractionResult.SUCCESS;
    }

    @Override
    protected void onRemove(
            BlockState state, Level level, BlockPos pos, BlockState next, boolean moving) {
        if (level instanceof ServerLevel server && !next.is(this)) {
            var db = TerminalLines.get(server);
            for (var r : db.at(pos)) {
                if (r.card != null) popResource(level, pos, Module.item(r.card));
                if (r.spare != null) popResource(level, pos, Module.item(r.spare));
                db.remove(r);
            }
        }
        super.onRemove(state, level, pos, next, moving);
    }
}
