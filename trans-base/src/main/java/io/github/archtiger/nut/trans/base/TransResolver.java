package io.github.archtiger.nut.trans.base;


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
 * @date : 2026/12/11
 */
public interface TransResolver<K, V> {

    /**
     * 获取解析器实例；枚举解析器未注册时以其首个常量注册。
     *
     * @throws IllegalStateException 该类型未注册，且不是枚举解析器
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    static <R extends TransResolver<?, ?>> R of(Class<R> type) {
        Objects.requireNonNull(type, "type must not be null");
        if (type.isEnum() && TransResolver.class.isAssignableFrom(type)) {
            return (R) TransResolverCache.register(type, () -> enumResolver(type));
        }
        return (R) TransResolverCache.get(type);
    }

    /**
     * 枚举解析器以其首个常量代表；枚举无常量时无法自解析。
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static TransResolver<?, ?> enumResolver(Class<?> type) {
        final Object[] constants = type.getEnumConstants();
        if (constants == null || constants.length == 0) {
            throw new IllegalStateException("Enum " + type.getName() + " has no constant to act as resolver");
        }
        return (TransResolver<?, ?>) constants[0];
    }

    /**
     * 获取已注册的解析器实例；未注册时用工厂创建并注册。
     * <p>
     * 已注册时直接返回现有实例，不调用工厂。
     *
     * @throws NullPointerException type、factory 为 null，或工厂返回 null
     */
    @SuppressWarnings("unchecked")
    static <R extends TransResolver<?, ?>> R register(Class<?> type, Supplier<R> factory) {
        return (R) TransResolverCache.register(type, factory);
    }

    /**
     * 批量解析；未命中的码值不出现在结果中。入参集合的迭代顺序不作保证，实现不得依赖顺序。
     * 返回值由框架按引用持有至本次任务结束：框架只丢弃引用、不修改其内容，也不要求返回副本；
     * 实现须保证该 Map 在任务期间不被自身或其他线程改动，若复用内部缓存，应返回不可变视图或副本；
     * 正向与反向两次调用须返回不同的 Map 实例，不得共用同一对象。
     */
    Map<K, V> resolveAll(Collection<K> codes);

    /**
     * 解析单个码值；无对应译文时返回 null。
     */
    default V resolveOne(K code) {
        return resolveAll(Collections.singleton(code)).get(code);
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
     */
    default K reverseResolveOne(V value) {
        return reverseResolveAll(Collections.singleton(value)).get(value);
    }

}
