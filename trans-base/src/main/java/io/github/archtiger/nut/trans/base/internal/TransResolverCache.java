package io.github.archtiger.nut.trans.base.internal;


import io.github.archtiger.nut.trans.base.TransResolver;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.NonNull;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * 解析器实例缓存：按解析器类型（含字典枚举声明类与具体 {@link TransResolver} 实现类）缓存实例，与类型同生共死。
 * <p>
 * <b>禁止直接操作</b>——所有读写须经 {@link TransResolver} 静态门面或 {@code DictResolver.of}（字典槽位内部创建）进行。
 * 本类仅提供实现支撑，不对外暴露任何语义。
 * <p>
 * ClassValue 不允许缓存 null、也不允许替换槽位值，
 * 用 Holder 做槽位占位——首次访问时由 computeValue 建空槽，
 * 注册时再把实例写入槽位内部的 volatile ref。
 *
 * @author : LiXin
 * @since : 2026/12/12
 */
@ApiStatus.Internal
public final class TransResolverCache {

    /**
     * 槽位占位对象：
     * - ClassValue 不能返回 null → 用 Holder 非 null 占位
     * - ClassValue 不允许替换槽位值 → 用内部 volatile ref 存实例
     * - 跨线程注册可见     → ref 必须 volatile
     */
    private static final class Holder {
        volatile TransResolver<?, ?> ref;
    }

    private static final ClassValue<Holder> CACHE = new ClassValue<>() {
        @Override
        protected Holder computeValue(@NonNull Class<?> type) {
            return new Holder();
        }
    };

    private TransResolverCache() {
    }

    /**
     * 取已注册的解析器实例；未注册时返回 null。
     */
    public static TransResolver<?, ?> get(Class<?> type) {
        return CACHE.get(type).ref;
    }

    /**
     * 获取解析器实例；未注册时调用工厂创建并缓存。
     * <p>
     * 已注册时不调用工厂；同一类型全进程只有一个解析器实例，工厂最多被调用一次。
     */
    public static TransResolver<?, ?> register(Class<?> type, Supplier<? extends TransResolver<?, ?>> factory) {
        final Holder holder = CACHE.get(type);
        // 快路径：volatile 读，已有实例直接复用
        final TransResolver<?, ?> existing = holder.ref;
        if (existing != null) {
            return existing;
        }
        // 慢路径：以槽位对象为锁做双检，确保工厂只被调用一次
        synchronized (holder) {
            TransResolver<?, ?> current = holder.ref;
            if (current != null) {
                return current;
            }
            TransResolver<?, ?> created = Objects.requireNonNull(factory.get(), "factory returned null");
            holder.ref = created;
            return created;
        }
    }
}
