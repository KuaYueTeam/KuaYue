package cn.kycraft.kuayue.interlocking.signal.semaphore;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.phys.Vec3;

/**
 * Display state of the control boxes mounted behind a semaphore base.
 *
 * <p>Three boxes are supported: the large controller ({@code semaphore_ctrl_box}), the small one
 * ({@code semaphore_ctrl_box2}) and the tall relay box ({@code semaphore_ctrl_box3}). Each entry
 * declares whether it renders and where it sits.</p>
 *
 * <p>Positions are offsets in blocks from the box attachment origin, which lies on the ground one
 * block behind the base origin (basis-local {@code (0, 0, 1)} — the semaphore faces -z, so the
 * base's back face is at z = +4 px and this origin is 12 px clear of it). The default positions
 * keep every box fully behind the base, without intersecting it.</p>
 */
public class CtrlboxDisplayModel {

    /** Vanilla NBT/JSON codec for one control-box state. */
    public static final Codec<CtrlBox> CTRL_BOX_CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.BOOL.fieldOf("rendered").forGetter(CtrlBox::isRendered),
            Vec3.CODEC.fieldOf("position").forGetter(CtrlBox::getPosition)
    ).apply(instance, CtrlBox::new));

    /** Vanilla NBT/JSON codec for the whole control-box state. */
    public static final Codec<CtrlboxDisplayModel> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            CTRL_BOX_CODEC.fieldOf("ctrl_box").forGetter(model -> model.ctrlBox),
            CTRL_BOX_CODEC.fieldOf("small_ctrl_box").forGetter(model -> model.smallCtrlBox),
            CTRL_BOX_CODEC.fieldOf("ctrl_box_3").forGetter(model -> model.ctrlBox3)
    ).apply(instance, CtrlboxDisplayModel::new));

    /** Network codec; the payload reuses the NBT form of {@link #CODEC}. */
    public static final StreamCodec<io.netty.buffer.ByteBuf, CtrlboxDisplayModel> STREAM_CODEC =
            ByteBufCodecs.fromCodec(CODEC);

    /** Whether and where one control box renders, relative to the attachment origin behind the base. */
    public static final class CtrlBox {
        private boolean rendered;
        public boolean isRendered() { return rendered; }
        private Vec3 position;
        public Vec3 getPosition() { return position; }

        public CtrlBox(boolean rendered, Vec3 position) {
            this.rendered = rendered;
            this.position = position;
        }

        public CtrlBox() {
            this(false, Vec3.ZERO);
        }

        public void setRendered(boolean rendered) {
            this.rendered = rendered;
        }

        public void setPosition(Vec3 position) {
            this.position = position;
        }
    }

    /** Large controller, on the left behind the base; the only box rendered by default. */
    private final CtrlBox ctrlBox;
    public CtrlBox getCtrlBox() { return ctrlBox; }
    /** Small controller, on the right behind the base; hidden by default. */
    private final CtrlBox smallCtrlBox;
    public CtrlBox getSmallCtrlBox() { return smallCtrlBox; }
    /** Tall relay box, centred further behind; hidden by default. */
    private final CtrlBox ctrlBox3;
    public CtrlBox getCtrlBox3() { return ctrlBox3; }

    public CtrlboxDisplayModel() {
        this(new CtrlBox(true, new Vec3(-7 / 16d, 0d, 0d)),
                new CtrlBox(false, new Vec3(7 / 16d, 0d, 0d)),
                new CtrlBox(false, new Vec3(0d, 0d, 12 / 16d)));
    }

    public CtrlboxDisplayModel(CtrlBox ctrlBox, CtrlBox smallCtrlBox, CtrlBox ctrlBox3) {
        this.ctrlBox = ctrlBox;
        this.smallCtrlBox = smallCtrlBox;
        this.ctrlBox3 = ctrlBox3;
    }
}
