package io.github.archtiger.nut.trans;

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

    static void register(Class<?> type, TransResolver<?, ?> resolver) {
        Objects.requireNonNull(type, "type must not be null");
        Objects.requireNonNull(resolver, "resolver must not be null");
        final AtomicReference<TransResolver<?, ?>> ref = CACHE.get(type);
        if (!ref.compareAndSet(null, resolver)) {
            throw new IllegalStateException("Duplicate resolver " + type.getName());
        }
    }

    static TransResolver<?, ?> get(Class<?> type) {
        Objects.requireNonNull(type, "type must not be null");
        final TransResolver<?, ?> resolver = CACHE.get(type).get();
        if (resolver == null) {
            throw new IllegalStateException("Resolver " + type.getName() + " not registered");
        }
        return resolver;
    }

    /**
     * 获取解析器实例；未注册时调用工厂创建并缓存。
     * <p>
     * 已注册时不调用工厂；并发首次创建可能多建实例，最终只缓存一个。
     */
    static TransResolver<?, ?> computeIfAbsent(Class<?> type, Supplier<? extends TransResolver<?, ?>> factory) {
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
