package io.github.archtiger.nut.trans;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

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
}
