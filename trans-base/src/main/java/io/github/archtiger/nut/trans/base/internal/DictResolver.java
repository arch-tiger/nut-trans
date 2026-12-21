package io.github.archtiger.nut.trans.base.internal;

import io.github.archtiger.nut.trans.base.Dict;
import io.github.archtiger.nut.trans.base.TransResolver;

import java.util.*;

/**
 * 字典解析器：把字典枚举建成键/值不可变索引，提供双向解析。
 * <p>
 * 本类位于 {@code internal} 子包，仅限 {@link Dict} 默认方法与 {@link TransResolver} 静态门面经
 * {@link #of(Class)} 取用；包外请一律走 {@code TransResolver} 入口。
 *
 * @author : LiXin
 * @date : 2026/12/12 17:40
 */
public final class DictResolver<K, V> implements TransResolver<K, V> {

    private final Map<Object, Dict<?, ?>> keyToDict;
    private final Map<Object, Dict<?, ?>> valueToDict;

    private DictResolver(Class<?> clazz) {
        final Object[] constants = clazz.getEnumConstants();
        final Map<Object, Dict<?, ?>> byKey = new HashMap<>();
        final Map<Object, Dict<?, ?>> byValue = new HashMap<>();
        for (Object constant : constants) {
            final Dict<?, ?> dict = (Dict<?, ?>) constant;
            final Object key = Objects.requireNonNull(dict.getKey());
            final Object value = Objects.requireNonNull(dict.getValue());
            if (byKey.putIfAbsent(key, dict) != null) {
                throw new IllegalStateException("Duplicate key " + key + " in " + clazz.getName());
            }
            if (byValue.putIfAbsent(value, dict) != null) {
                throw new IllegalStateException("Duplicate value " + value + " in " + clazz.getName());
            }
        }
        this.keyToDict = Collections.unmodifiableMap(byKey);
        this.valueToDict = Collections.unmodifiableMap(byValue);
    }

    /**
     * 取枚举类共享的解析器；索引按枚举类懒建并经 {@link TransResolver} 门面注册，一个类只建一份。
     * <p>
     * <b>不校验入参是否实现 {@link Dict}</b>——两个调用方各自前置保证：
     * <ul>
     *   <li>{@link Dict} 默认方法传 {@code getClass()}，调用方就是 Dict 枚举常量自身</li>
     *   <li>{@link TransResolver#get} 已做 {@code isEnum() && isAssignableFrom(Dict)} 才进入本路径</li>
     * </ul>
     */
    public static <K, V> DictResolver<K, V> of(Class<?> enumType) {
        final Class<?> dictClass = resolveEnumClass(enumType);
        return TransResolver.register(dictClass, () -> new DictResolver<>(dictClass));
    }

    /**
     * 带常量专属类体的枚举常量，其 getClass() 是匿名子类，注册键必须归一到声明它的枚举类。
     */
    @SuppressWarnings("unchecked")
    public static <D extends Dict<?, ?>> Class<D> resolveEnumClass(Class<?> clazz) {
        if (clazz.isEnum()) {
            return (Class<D>) clazz;
        }
        final Class<?> superclass = clazz.getSuperclass();
        if (superclass != null && superclass.isEnum()) {
            return (Class<D>) superclass;
        }
        throw new IllegalArgumentException(clazz.getName() + " is not an enum type");
    }

    @Override
    @SuppressWarnings("unchecked")
    public Map<K, V> resolveAll(Collection<K> codes) {
        final Map<K, V> resolved = new HashMap<>(codes.size());
        for (K code : codes) {
            final Dict<?, ?> dict = keyToDict.get(code);
            if (dict != null) {
                resolved.put(code, (V) dict.getValue());
            }
        }
        return resolved;
    }

    @Override
    @SuppressWarnings("unchecked")
    public Map<V, K> reverseResolveAll(Collection<V> values) {
        final Map<V, K> resolved = new HashMap<>(values.size());
        for (V value : values) {
            final Dict<?, ?> dict = valueToDict.get(value);
            if (dict != null) {
                resolved.put(value, (K) dict.getKey());
            }
        }
        return resolved;
    }

}
