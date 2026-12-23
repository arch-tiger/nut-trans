package io.github.archtiger.nut.trans.base;

import io.github.archtiger.nut.trans.base.internal.DictResolver;
import io.github.archtiger.nut.trans.base.internal.type.ResolverTypeCache;
import io.github.archtiger.nut.trans.base.internal.TransResolverCache;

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
public non-sealed interface TransResolver<K, V> extends TransSource {

    /**
     * 获取解析器实例：字典类型首次取用时按类建索引并注册，其余类型须先注册。
     * 常规用法是 {@code TransResolver.get(StatusDict.class)}。
     *
     * @throws IllegalStateException 该类型未注册且非字典类型
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    static <R extends TransResolver<?, ?>> R get(Class<? extends TransSource> key) {
        Objects.requireNonNull(key, "key must not be null");
        final TransResolver<?, ?> resolver = TransResolverCache.get(key);
        if (resolver != null) {
            return (R) resolver;
        }
        if (Dict.class.isAssignableFrom(key)) {
            return (R) DictResolver.of((Class) key);
        }
        throw new IllegalStateException("Resolver " + key.getName() + " not registered");
    }

    /**
     * 获取已注册的解析器实例；未注册时用工厂创建并注册。
     * <p>
     * key 必须是解析器类或字典枚举；已注册时直接返回现有实例，不调用工厂。
     *
     * @throws NullPointerException key、factory 为 null，或工厂返回 null
     */
    @SuppressWarnings("unchecked")
    static <R extends TransResolver<?, ?>> R register(Class<? extends TransSource> key, Supplier<R> factory) {
        Objects.requireNonNull(key, "key must not be null");
        Objects.requireNonNull(factory, "factory must not be null");
        return (R) TransResolverCache.register(key, factory);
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

    /**
     * 本解析器 K（码值）的运行时真实类型。
     * <p>
     * 沿实现类的继承链上溯，找到 {@code TransResolver<K, V>} 这个参数化接口的位置，
     * 取其第一个类型实参；桥接形态（子类继承自参数化中间抽象类）也能正确解析。
     * 解不出时按 Object 处理。结果按实现类 ClassValue 缓存，反射只跑一次。
     */
    default Class<?> keyType() {
        return ResolverTypeCache.get(getClass())[0];
    }

    /**
     * 本解析器 V（译文）的运行时真实类型。语义同 {@link #keyType()}，取第二个类型实参。
     */
    default Class<?> valueType() {
        return ResolverTypeCache.get(getClass())[1];
    }

}
