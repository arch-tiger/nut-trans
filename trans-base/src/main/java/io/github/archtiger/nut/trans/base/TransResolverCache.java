package io.github.archtiger.nut.trans.base;


import java.util.Objects;
import java.util.function.Supplier;

/**
 * 解析器实例缓存：按解析器类型缓存实例，与类型同生共死。
 *
 * @author : LiXin
 * @date : 2026/12/12
 */
final class TransResolverCache {

    /**
     * ClassValue 的值必须非 null（否则 JDK 会缓存 null 且不再调 computeValue），
     * 所以用 Holder 做槽位占位，内部 ref 为 null 表示该类型尚未注册。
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
        // 取该类型独占的槽位；首次访问由 ClassValue 自动建一个空槽，与类加载器同生命周期
        final Holder holder = CACHE.get(type);
        // 快路径：volatile 读，已有实例直接复用，保证同一类型全进程只有一个解析器
        final TransResolver<?, ?> registered = holder.ref;
        if (registered != null) {
            return registered;
        }
        // 慢路径：以槽位对象为锁做双检，确保工厂只被调用一次
        synchronized (holder) {
            TransResolver<?, ?> current = holder.ref;
            if (current != null) {
                return current;
            }
            // 槽位为空才创建新实例；工厂若返回 null 说明构建失败，抛 NPE 阻断把空值写进缓存
            TransResolver<?, ?> created = Objects.requireNonNull(factory.get(), "factory returned null");
            holder.ref = created;
            return created;
        }
    }
}
