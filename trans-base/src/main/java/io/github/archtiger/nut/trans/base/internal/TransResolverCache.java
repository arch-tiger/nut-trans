package io.github.archtiger.nut.trans.base.internal;


import io.github.archtiger.nut.trans.base.TransResolver;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.NonNull;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * 解析器实例缓存：按解析器类型（字典枚举声明类或具体 {@link TransResolver} 实现类）懒建槽位。
 * <p>
 * <b>禁止直接操作</b>——所有读写须经 {@link TransResolver} 静态门面或 {@code DictResolver.of} 进行。
 * 本类仅提供实现支撑，不对外暴露任何语义。
 * <p>
 * ClassValue 不允许缓存 null、也不允许替换槽位值，用 Holder 占位，注册时写入内部 volatile ref。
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
     * 并发安全的 get-or-create，向调用方保证三条不变量：
     * <ul>
     *   <li>注册最终生效——登记后槽位即持有实例，任何线程都能取到；</li>
     *   <li>全进程唯一实例——同一 key 恒为首个工厂产物，不存在第二份；</li>
     *   <li>工厂至多执行一次——并发首建时只有第一个进入槽位锁的线程执行工厂。</li>
     * </ul>
     * 可见性由 {@link Holder#ref} 的 volatile 保证：写入后快路径与锁内检查都能看到已注册实例。
     * 本类不做重复报错——并发窗口内重复调用复用首个实例（真重复与竞态不可区分，按复用处理）；
     * 「顺序重复登记视为配置错误」的严格语义由 {@link TransResolver} 门面在调用前自查承担。
     */
    public static TransResolver<?, ?> register(Class<?> type, Supplier<? extends TransResolver<?, ?>> factory) {
        final Holder holder = CACHE.get(type);
        if (holder.ref != null) {
            return holder.ref;
        }
        synchronized (holder) {
            if (holder.ref != null) {
                return holder.ref;
            }
            return holder.ref = Objects.requireNonNull(factory.get(), "factory returned null");
        }
    }
}
