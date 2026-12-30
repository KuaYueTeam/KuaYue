package cn.kycraft.kuayue.spi;

import java.util.Objects;

/**
 * A single provider owned by its declaring module for the lifetime of the mod.
 * Bind during common or client setup. Each endpoint declares its own type and name.
 * World data belongs in the objects supplied to the provider on each call.
 */
public final class ModuleService<T> {
    private final String name;
    private volatile T provider;

    /** Names this endpoint in startup and invocation errors. */
    public ModuleService(String name) {
        this.name = Objects.requireNonNull(name);
    }

    /** Publishes one provider. A duplicate registration leaves the first provider intact. */
    public synchronized void bind(T value) {
        Objects.requireNonNull(value, name);
        if (provider != null) throw new IllegalStateException("重复注册模块服务 " + name);
        provider = value;
    }

    /** Returns the provider or reports a missing module at the point of use. */
    public T require() {
        var service = provider;
        if (service == null) throw new IllegalStateException("缺少模块服务 " + name);
        return service;
    }
}
