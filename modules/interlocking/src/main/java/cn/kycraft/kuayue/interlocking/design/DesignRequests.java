package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.design.DesignApplication.Operation;
import cn.kycraft.kuayue.interlocking.design.DesignApplication.Snapshot;

import java.util.function.Consumer;

/** One outstanding request per editor. Only a direct reply can complete it. */
final class DesignRequests {
    record Pending(Operation operation, DesignEditSession owner, Consumer<Snapshot> onSuccess) {
        void complete(Snapshot result) {
            if (!result.error() && onSuccess != null) onSuccess.accept(result);
        }
    }

    record Selection(DesignEditSession owner, long revision) {
        void check(DesignEditSession active, long current) {
            if (revision != current) throw new IllegalArgumentException("工程已变化，请重新选择文件");
            if (owner != active) throw new IllegalArgumentException("当前文档已变更，请重新选择");
        }
    }

    record Delivery(DesignMenu.Frame frame, Pending request, boolean remote) {}

    private DesignMenu.Frame last;
    private Pending pending;
    private long revision;

    long revision() { return revision; }

    boolean waiting() { return pending != null; }

    void send(Operation op, DesignEditSession owner, Runnable transmit, Consumer<Snapshot> onSuccess) {
        if (waiting()) throw new IllegalArgumentException("正在读写工程");
        var request = new Pending(op, owner, onSuccess);
        transmit.run();
        pending = request;
    }

    // A library import or rename can also use STORE_TEMPLATE. Only explicit document saves
    // establish a save point, and only for the revision that was actually transmitted.
    void save(Operation op, DesignEditSession owner, Runnable transmit, Consumer<Snapshot> onSaved) {
        var revision = owner.revision();
        send(op, owner, transmit, result -> {
            boolean saved = op == Operation.SAVE ? result.saved() : result.stored();
            if (!saved || revision != owner.revision()) return;
            owner.modified(false);
            onSaved.accept(result);
        });
    }

    // The transport retains its failure flag until another transfer starts.
    private long failedVersion = -1;

    boolean failed(long viewVersion) {
        if (failedVersion == viewVersion) return false;
        failedVersion = viewVersion;
        if (!waiting()) return false;
        pending = null;
        return true;
    }

    Delivery receive(DesignMenu.Frame reply, DesignMenu.Frame mirror) {
        if (reply != null && reply != last) {
            last = reply;
            var request = pending;
            pending = null;
            revision = reply.revision();
            return new Delivery(reply, request, false);
        }
        if (waiting() || mirror == null || mirror.revision() <= revision) return null;
        revision = mirror.revision();
        return new Delivery(mirror, null, true);
    }
}
