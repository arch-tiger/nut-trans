package io.github.archtiger.nut.trans.base;


import java.util.Objects;
import java.util.function.Supplier;

/**
 * 解析器实例缓存：按解析器类型缓存实例，与类型同生共死。
 * <p>
 * 内部使用 ClassValue，ClassLoader 卸载时 entry 自动失效，不阻止 Class 被 GC。
 * ClassValue 不允许缓存 null，用 Holder 做槽位占位，首次访问时由 computeValue 建空槽位，
 * 注册时再把实例写入槽位内部 ref。
 *
 * @author : LiXin
 * @date : 2026/12/12
 */
final class TransResolverCache {

    /**
     * ClassValue 的槽位占位对象：持有可变 ref 指向已注册的解析器；
     * ref 为 null 表示该类型尚未注册；volatile 保证跨线程可见性。
     */
    private static final class Holder {
        volatile TransResolver<?, ?> ref;
    }

    private static final ClassValue<Holder> CACHE = new ClassValue<>() {
        @Override
        protected Holder computeValue(Class<?> type) {
            return new Holder();
        }
    };

    private TransResolverCache() {
    }

    /**
     * 取已注册的解析器实例；未注册时返回 null。
     */
    static TransResolver<?, ?> get(Class<?> type) {
        Objects.requireNonNull(type, "type must not be null");
        return CACHE.get(type).ref;
    }

    /**
     * 获取解析器实例；未注册时调用工厂创建并缓存。
     * <p>
     * 已注册时不调用工厂；同一类型全进程只有一个解析器实例，工厂最多被调用一次。
     */
    static TransResolver<?, ?> register(Class<?> type, Supplier<? extends TransResolver<?, ?>> factory) {
        Objects.requireNonNull(type, "type must not be null");
        Objects.requireNonNull(factory, "factory must not be null");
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
