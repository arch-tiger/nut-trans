package io.github.archtiger.nut.trans.base;

import io.github.archtiger.nut.trans.base.internal.DictResolver;
import io.github.archtiger.nut.trans.base.internal.TransResolverCache;
import io.github.archtiger.nut.trans.base.internal.type.ResolverTypeCache;
import io.github.archtiger.nut.trans.base.internal.utils.CallerOriginUtil;

import java.lang.reflect.Modifier;
import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * 翻译解析器：把码值解析成译文数据。
 * <p>
 * 实现类可直接实例化，或用 {@link #register(Class, Supplier)} 按需创建并复用。
 *
 * @author : LiXin
 * @since : 2026/12/11
 */
public non-sealed interface TransResolver<K, V> extends TransSource {

    /**
     * 批量解析；未命中的码值不出现在结果中。入参集合的迭代顺序不作保证，实现不得依赖顺序；
     * 入参集合仅在本次调用期间有效，实现不得保留其引用或修改其内容。
     * 框架对返回的 Map 只读不写，按引用持有至本次任务结束后丢弃；Map 的可变性与任务期线程安全由实现方负责。
     * 返回 Map 中 value 为 null 的条目，框架按未命中处理——{@link #resolveOne} 返回 null、回填不写入目标字段。
     */
    Map<K, V> resolveAll(Collection<K> codes);

    /**
     * 解析单个码值；无对应译文时返回 null。
     * <p>
     * 契约：{@link #resolveAll(Collection)} 不得返回 null——未命中应返回空 Map，返回 null 直接抛 NPE；
     * code 为 null 直接抛 NPE，不下传实现方。
     */
    default V resolveOne(K code) {
        Objects.requireNonNull(code, "code must not be null");
        final Map<K, V> all = resolveAll(Collections.singleton(code));
        Objects.requireNonNull(all, "resolveAll must not return null");
        return all.get(code);
    }

    /**
     * 批量反向解析；默认不支持反向，由实现类按需覆盖。入参集合的迭代顺序不作保证，实现不得依赖顺序。
     * 返回值所有权与任务期约束同 {@link #resolveAll(Collection)}。
     */
    default Map<V, K> reverseResolveAll(Collection<V> values) {
        throw new UnsupportedOperationException(
                getClass().getName() + " does not support reverse translation");
    }

    /**
     * 反向解析单个译文；无对应码值时返回 null。
     * <p>
     * 契约：{@link #reverseResolveAll(Collection)} 不得返回 null——未命中应返回空 Map，返回 null 直接抛 NPE；
     * value 为 null 直接抛 NPE，不下传实现方。
     */
    default K reverseResolveOne(V value) {
        Objects.requireNonNull(value, "value must not be null");
        final Map<V, K> all = reverseResolveAll(Collections.singleton(value));
        Objects.requireNonNull(all, "reverseResolveAll must not return null");
        return all.get(value);
    }

    /**
     * 本解析器 K（码值）的运行时真实类型。
     * <p>
     * 沿实现类的继承链上溯，找到 {@code TransResolver<K, V>} 这个参数化接口的位置，
     * 取其第一个类型实参；桥接形态（子类继承自参数化中间抽象类）也能正确解析。
     * 解不出时按 Object 处理。结果按实现类 ClassValue 缓存，反射只跑一次。
     */
    default Class<?> keyType() {
        return ResolverTypeCache.get(getClass()).get(0);
    }

    /**
     * 本解析器 V（译文）的运行时真实类型。语义同 {@link #keyType()}，取第二个类型实参。
     */
    default Class<?> valueType() {
        return ResolverTypeCache.get(getClass()).get(1);
    }

    /**
     * 获取解析器实例：字典声明类首次取用时按类建索引并注册，解析器实现类须先注册。
     * 常规用法是 {@code TransResolver.get(StatusDict.class)}；key 必须是合法字典声明类
     * 或已注册的 TransResolver 实现类，其余类型（带类体枚举常量的匿名子类、接口自身等）直接报错。
     * <p>
     * 解析器实现类未注册即配置错误，不返回 null，直接抛异常。
     *
     * @throws NullPointerException  key 为 null
     * @throws IllegalStateException key 既非合法字典声明类，也非已注册的具体 TransResolver 实现类
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    static <R extends TransResolver<?, ?>> R get(Class<? extends TransSource> key) {
        Objects.requireNonNull(key, "key must not be null");
        // 快路径：已注册（含字典懒建完成）按 key 直接命中返回，跳过 key 归类判定
        final TransResolver<?, ?> cached = TransResolverCache.get(key);
        if (cached != null) {
            return (R) cached;
        }
        if (Dict.isDict(key)) {
            return (R) DictResolver.of((Class) key);
        }
        if (isConcreteResolver(key)) {
            throw new IllegalStateException("Resolver " + key.getName() + " not registered");
        }
        throw new IllegalStateException(
                "Invalid resolver key " + key.getName() + ": must be a Dict enum or a TransResolver implementation");
    }

    /**
     * 注册解析器实例；同一 key 只允许注册一次，重复注册抛异常。
     * <p>
     * 仅接受 {@link TransResolver} 实现类作为 key。字典枚举声明类不允许经本入口登记——
     * 字典槽位唯一由 {@link DictResolver#of} 内部创建（{@link DictResolver} 为 internal 类，外部无法提供
     * 其工厂），从而保证 {@link Dict#getByKey}/{@link Dict#getByValue} 取到的解析器恒为 {@link DictResolver}，
     * 不会被自定义解析器抢占槽位后强转崩溃。字典枚举请用 {@link #get(Class)} 懒建。
     *
     * @throws NullPointerException  key、factory 为 null
     * @throws IllegalStateException key 是合法字典类型（应由 {@link #get(Class)} 懒建）、key 已注册（消息含
     *                               {@code already registered}，并附首次注册与本次重复调用点），
     *                               或非具体 TransResolver 实现类（非实现类、接口、抽象类）
     */
    @SuppressWarnings("unchecked")
    static <R extends TransResolver<?, ?>> R register(Class<? extends TransSource> key, Supplier<R> factory) {
        Objects.requireNonNull(key, "key must not be null");
        Objects.requireNonNull(factory, "factory must not be null");
        if (Dict.isDict(key)) {
            throw new IllegalStateException("Dict enum " + key.getName()
                    + " is bound internally by DictResolver; use TransResolver.get to resolve it");
        }
        if (isConcreteResolver(key)) {
            // 严格语义在门面：顺序到达的重复登记即配置错误；并发窗口的竞态由底层 get-or-create 吸收
            if (TransResolverCache.get(key) != null) {
                throw new IllegalStateException("Resolver " + key.getName() + " already registered (first registered at "
                        + TransResolverCache.originOf(key) + ", duplicate at " + callerOrigin() + ")");
            }
            return (R) TransResolverCache.register(key, factory);
        }
        throw new IllegalStateException(
                "Invalid resolver key " + key.getName() + ": must be a Dict enum or a TransResolver implementation");
    }

    /**
     * 取首个非门面与缓存的调用点，用于重复注册诊断。
     */
    private static String callerOrigin() {
        return CallerOriginUtil.of(Thread.class, TransResolver.class, TransResolverCache.class);
    }

    /**
     * 解析器登记 key 必须是具体的实现类：接口与抽象类不能作为实例槽位。
     */
    private static boolean isConcreteResolver(Class<?> key) {
        return TransResolver.class.isAssignableFrom(key)
                && !key.isInterface()
                && !Modifier.isAbstract(key.getModifiers());
    }

}
