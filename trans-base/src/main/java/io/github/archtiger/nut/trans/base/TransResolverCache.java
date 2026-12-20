package io.github.archtiger.nut.trans.base;


import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Supplier;

/**
 * 解析器实例缓存：按解析器类型缓存实例，注册只发生一次，获取无锁。
 *
 * @author : LiXin
 * @date : 2026/12/12
 */
final class TransResolverCache {

    private static final ConcurrentMap<Class<?>, TransResolver<?, ?>> CACHE = new ConcurrentHashMap<>();

    private TransResolverCache() {
    }

    /**
     * 取已注册的解析器实例；未注册时返回 null。
     */
    static TransResolver<?, ?> get(Class<?> type) {
        Objects.requireNonNull(type, "type must not be null");
        return CACHE.get(type);
    }

    /**
     * 获取解析器实例；未注册时调用工厂创建并缓存。
     * <p>
     * 已注册时不调用工厂；同一类型全进程只有一个解析器实例，工厂最多被调用一次。
     */
    static TransResolver<?, ?> register(Class<?> type, Supplier<? extends TransResolver<?, ?>> factory) {
        Objects.requireNonNull(type, "type must not be null");
        Objects.requireNonNull(factory, "factory must not be null");
        // 快路径：已有实例直接复用，不调用工厂
        TransResolver<?, ?> existing = CACHE.get(type);
        if (existing != null) {
            return existing;
        }
        // 慢路径：全局锁内双检，确保工厂只被调用一次
        synchronized (CACHE) {
            existing = CACHE.get(type);
            if (existing != null) {
                return existing;
            }
            TransResolver<?, ?> created = Objects.requireNonNull(factory.get(), "factory returned null");
            CACHE.put(type, created);
            return created;
        }
    }
}
