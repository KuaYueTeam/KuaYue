package cn.kycraft.kuayue.driving.client;

import cn.kycraft.kuayue.driving.*;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

import java.util.*;
import java.util.function.*;

/** Client-only presentation contributions. The desktop knows no instrument-specific fields. */
public final class InstrumentViews {
    public interface View {
        String title();

        default int width() {
            return 256;
        }

        int height();

        void update(CabPackets.Instrument snapshot);

        void draw(GuiGraphics graphics);

        /** The in-world instrument face excludes game-only controls around the screen. */
        default void drawSurface(GuiGraphics graphics) {
            draw(graphics);
        }

        void click(float x, float y);

        void key(int key);

        default boolean enteringLetters(){return false;}
    }

    private static final Map<ResourceLocation, Function<BiConsumer<String, Integer>, View>> TYPES =
            new HashMap<>();

    public static void register(
            ResourceLocation type, Function<BiConsumer<String, Integer>, View> factory) {
        if (TYPES.putIfAbsent(type, factory) != null)
            throw new IllegalArgumentException("Duplicate instrument view " + type);
    }

    public static View create(ResourceLocation type, BiConsumer<String, Integer> send) {
        var factory = TYPES.get(type);
        return factory == null ? null : factory.apply(send);
    }

    static {
        register(BuiltinDevices.LKJ_DISPLAY.id(), Lkj::new);
        register(BuiltinDevices.CIR.id(), Radio::new);
    }

    private static String keyName(int code) {
        return switch (code) {
            case 257, 335 -> "confirm";
            case 259 -> "backspace";
            case 263 -> "left";
            case 262 -> "right";
            case 265 -> "up";
            case 264 -> "down";
            case 46, 330 -> ".";
            default -> code >= 48 && code <= 57 ? "" + (code - 48) : "";
        };
    }

    private static final class Lkj implements View {
        private final BiConsumer<String, Integer> send;
        private LkjDisplayData.View view = LkjDisplayData.View.empty();
        private final LkjCurveSync.Receiver receiver = new LkjCurveSync.Receiver();
        private final LkjCurveCalculators.Cache cache = new LkjCurveCalculators.Cache();
        private final List<java.util.UUID> hosts = new ArrayList<>();

        private boolean inserted;

        public int width() { return 268; }

        Lkj(BiConsumer<String, Integer> send) {
            this.send = send;
        }

        public String title() {
            return "LKJ2000";
        }

        public int height() {
            return CabLayout.HEIGHT + 16;
        }

        public void update(CabPackets.Instrument snapshot) {
            inserted = snapshot.data().getBoolean("Card");
            var bytes = snapshot.data().getByteArray("View");
            var buffer =
                    new net.minecraft.network.RegistryFriendlyByteBuf(
                            io.netty.buffer.Unpooled.wrappedBuffer(bytes),
                            net.minecraft.core.RegistryAccess.EMPTY);
            try {
                view = LkjDisplayData.read(buffer).resolve(receiver);
            } finally {
                buffer.release();
            }
            hosts.clear();
            for (var raw : snapshot.data().getList("Hosts", net.minecraft.nbt.Tag.TAG_COMPOUND))
                hosts.add(((net.minecraft.nbt.CompoundTag) raw).getUUID("Id"));
        }

        public void drawSurface(GuiGraphics g) {
            CabLayout.drawLkj(g, view, cache.view(view.curve()), inserted);
        }

        public void draw(GuiGraphics g) {
            drawSurface(g);
            DevicePaint.border(g, 259, 58, 7, 76, 0xff9da0a2);
            if (inserted) DevicePaint.fill(g,260,59,5,74,0xffd4d7db);
            if (!hosts.isEmpty())
                DevicePaint.text(
                        g,
                        "主机  "
                                + hosts.stream()
                                        .map(h -> h.toString().substring(0, 4))
                                        .collect(java.util.stream.Collectors.joining("   ")),
                        3,
                        CabLayout.HEIGHT + 3,
                        8,
                        0xffdddddd);
        }

        public void click(float x, float y) {
            if (y >= CabLayout.HEIGHT) {
                int index = (int) ((x - 32) / 40);
                if (x >= 32 && index >= 0 && index < hosts.size())
                    send.accept("lkj_bind:" + hosts.get(index), 0);
                return;
            }
            if (CabLayout.cardHit(x, y)) send.accept("lkj_card_slot",0);
            else if (x < 256) CabLayout.clickLkj(x, y, view, this::send);
        }

        private void send(String action, int value) {
            send.accept(action, value);
            sound("beep");
            if (action.equals("focus")
                    && view.page() == LkjSession.Page.SETTINGS
                    && value >= 0
                    && value < 19) {
                String voice =
                        switch (LkjSettings.Field.values()[value]) {
                            case DRIVER, ASSISTANT -> "driver_number";
                            case SECTION -> "sequence_id";
                            case STATION -> "station_number";
                            case TRAIN_NUMBER -> "train_number";
                            case WEIGHT -> "pull_weight";
                            default -> "";
                        };
                if (!voice.isEmpty()) sound("settings/" + voice);
            }
        }

        public void key(int code) {
            var name = keyName(code);
            if (!name.isEmpty()) send(name.equals("backspace") ? "left" : name, 0);
        }
    }

    private static final class Radio implements View {
        private String fault = "";
        private final BiConsumer<String, Integer> send;
        private CirSession.View view = CirSession.View.empty();

        Radio(BiConsumer<String, Integer> send) {
            this.send = send;
        }

        public String title() {
            return "CIR";
        }

        public int height() {
            return CirLayout.HEIGHT;
        }

        public void update(CabPackets.Instrument snapshot) {
            view = CirInstrument.view(snapshot.data());
            fault = snapshot.data().getString("EquipmentFault");
        }

        public void draw(GuiGraphics g) {
            CirLayout.draw(g, view, fault);
        }

        public void click(float x, float y) {
            CirLayout.click(
                    x,
                    y,
                    view,
                    (action, value) ->
                            send.accept(
                                    action.startsWith("cir_") ? action.substring(4) : action,
                                    value));
        }

        public boolean enteringLetters(){return view.page()==CirSession.Page.REGISTRATION;}

        public void key(int code) {
            var name = keyName(code);
            if (view.page()==CirSession.Page.REGISTRATION && code>=65 && code<=90)
                name=Character.toString((char)code);
            if (code>=320 && code<=329) name=Integer.toString(code-320);
            if (!name.isEmpty()) send.accept(name, 0);
        }
    }

    private static void sound(String path) {
        net.minecraft.client.Minecraft.getInstance()
                .getSoundManager()
                .play(
                        net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                                net.minecraft.sounds.SoundEvent.createVariableRangeEvent(
                                        ResourceLocation.parse("kuayue:lkj2000/" + path)),
                                1));
    }
}
