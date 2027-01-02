package io.github.archtiger.nut.trans.base.internal;


import io.github.archtiger.nut.trans.base.Dict;
import io.github.archtiger.nut.trans.base.TransResolver;
import io.github.archtiger.nut.trans.base.internal.utils.CallerOriginUtil;
import io.github.archtiger.nut.trans.base.internal.utils.CallerOriginUtil;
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
     * - origin 存首次注册调用点，写入先于 ref，供重复登记诊断
     */
    private static final class Holder {
        volatile TransResolver<?, ?> ref;
        volatile String origin;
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
     * 取首次注册时采集的调用点；未注册时返回 null。仅供 {@link TransResolver} 门面重复登记报错使用。
     * <p>
     * 可见性：origin 写入先于 {@code ref} 的 volatile 写，读到 ref 非 null 即可见 origin。
     */
    public static String originOf(Class<?> type) {
        return CACHE.get(type).origin;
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
            final TransResolver<?, ?> created = Objects.requireNonNull(factory.get(), "factory returned null");
            // 只在真正建实例时走一次 StackWalker；origin 先于 ref 写入，保证读到实例即读到来源
            holder.origin = CallerOriginUtil.of(Thread.class,
                    TransResolver.class, TransResolverCache.class, DictResolver.class, Dict.class);
            return holder.ref = created;
        }
    }
}
