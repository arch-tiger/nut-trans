package io.github.archtiger.nut.trans.base;


import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * 解析器实例缓存：按解析器类型缓存实例，与类型同生共死。
 *
 * @author : LiXin
 * @date : 2026/12/12
 */
final class TransResolverCache {

    private static final ClassValue<AtomicReference<TransResolver<?, ?>>> CACHE = new ClassValue<>() {
        @Override
        protected AtomicReference<TransResolver<?, ?>> computeValue(Class<?> type) {
            return new AtomicReference<>();
        }
    };

    private TransResolverCache() {
    }

    static TransResolver<?, ?> get(Class<?> type) {
        final TransResolver<?, ?> resolver = find(type);
        if (resolver == null) {
            throw new IllegalStateException("Resolver " + type.getName() + " not registered");
        }
        return resolver;
    }

    /**
     * 取已注册的解析器实例；未注册时返回 null，不抛异常。
     */
    static TransResolver<?, ?> find(Class<?> type) {
        Objects.requireNonNull(type, "type must not be null");
        return CACHE.get(type).get();
    }

    /**
     * 获取解析器实例；未注册时调用工厂创建并缓存。
     * <p>
     * 已注册时不调用工厂；并发首次创建可能多建实例，最终只缓存一个。
     */
    static TransResolver<?, ?> register(Class<?> type, Supplier<? extends TransResolver<?, ?>> factory) {
        Objects.requireNonNull(type, "type must not be null");
        Objects.requireNonNull(factory, "factory must not be null");
        final AtomicReference<TransResolver<?, ?>> ref = CACHE.get(type);
        final TransResolver<?, ?> registered = ref.get();
        if (registered != null) {
            return registered;
        }
        final TransResolver<?, ?> created = Objects.requireNonNull(factory.get(), "factory returned null");
        return ref.compareAndSet(null, created) ? created : ref.get();
    }
}
