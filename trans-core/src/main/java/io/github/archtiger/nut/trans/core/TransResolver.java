package io.github.archtiger.nut.trans.core;

import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.function.Supplier;

/**
 * 翻译解析器：把码值解析成译文数据。
 * <p>
 * 或用 {@link #register(Class, Supplier)} 按需创建。
 *
 * @author : LiXin
 * @date : 2026/12/11
 */
public interface TransResolver<K, V> {

    /**
     * 获取已注册的解析器实例。
     *
     * @throws IllegalStateException 该类型未注册
     */
    @SuppressWarnings("unchecked")
    static <R extends TransResolver<?, ?>> R of(Class<R> type) {
        return (R) TransResolverCache.get(type);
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
