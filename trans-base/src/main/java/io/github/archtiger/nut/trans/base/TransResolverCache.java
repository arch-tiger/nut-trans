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

    /**
     * 取已注册的解析器实例；未注册时返回 null。
     */
    static TransResolver<?, ?> get(Class<?> type) {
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
        // 取该类型独占的槽位；首次访问由 ClassValue 自动建一个空槽，与类加载器同生命周期
        final AtomicReference<TransResolver<?, ?>> ref = CACHE.get(type);
        // 快路径：已有实例直接复用，不调用工厂，保证同一类型全进程只有一个解析器
        final TransResolver<?, ?> registered = ref.get();
        if (registered != null) {
            return registered;
        }
        // 槽位为空才创建新实例；工厂若返回 null 说明构建失败，抛 NPE 阻断把空值写进缓存
        final TransResolver<?, ?> created = Objects.requireNonNull(factory.get(), "factory returned null");
        // CAS 占槽：成功则本次实例生效；并发下多个线程可能各建一个实例，输家重读槽位返回赢家，最终只缓存一个
        return ref.compareAndSet(null, created) ? created : ref.get();
    }
}
