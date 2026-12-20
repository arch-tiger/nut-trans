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
        Objects.requireNonNull(type, "type must not be null");
        final TransResolver<?, ?> resolver = CACHE.get(type).get();
        if (resolver != null) {
            return resolver;
        }
        final TransResolver<?, ?> registered = autoRegister(type);
        if (registered != null) {
            return registered;
        }
        throw new IllegalStateException("Resolver " + type.getName() + " not registered");
    }

    /**
     * 字典枚举无需显式注册：首次取用时按常量建索引并缓存；其余类型返回 null，由调用方抛未注册异常。
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static TransResolver<?, ?> autoRegister(Class<?> type) {
        if (!type.isEnum() || !Dict.class.isAssignableFrom(type)) {
            return null;
        }
        return register(type, () -> DictResolver.of((Class) type));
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
