package io.github.archtiger.nut.trans.base.internal;

import io.github.archtiger.nut.trans.base.Dict;
import io.github.archtiger.nut.trans.base.TransResolver;

import java.util.*;

/**
 * 字典解析器：把字典枚举建成键/值不可变索引，提供双向解析。
 * <p>
 * 本类位于 {@code internal} 子包，仅限 {@link Dict} 静态查询方法与 {@link TransResolver} 静态门面经
 * {@link #of(Class)} 取用；包外请一律走 {@code TransResolver} 入口或 {@link Dict} 静态查询方法。
 *
 * @author : LiXin
 * @date : 2026/12/12 17:40
 */
public final class DictResolver<K, V> implements TransResolver<K, V> {

    private final Map<Object, Dict<?, ?, ?>> keyToDict;
    private final Map<Object, Dict<?, ?, ?>> valueToDict;
    private final Map<Object, Object> keyToValue;
    private final Map<Object, Object> valueToKey;

    private DictResolver(Class<? extends Dict<?, ?, ?>> clazz) {
        final Object[] constants = clazz.getEnumConstants();
        if (constants == null) {
            throw new IllegalStateException("Dict implementation " + clazz.getName()
                    + " must be an enum declaration class");
        }
        final Map<Object, Dict<?, ?, ?>> byKey = new HashMap<>();
        final Map<Object, Dict<?, ?, ?>> byValue = new HashMap<>();
        final Map<Object, Object> byKeyValue = new HashMap<>();
        final Map<Object, Object> byValueKey = new HashMap<>();
        for (Object constant : constants) {
            final Dict<?, ?, ?> dict = (Dict<?, ?, ?>) constant;
            final Object key = Objects.requireNonNull(dict.getKey());
            final Object value = Objects.requireNonNull(dict.getValue());
            if (byKey.putIfAbsent(key, dict) != null) {
                throw new IllegalStateException("Duplicate key " + key + " in " + clazz.getName());
            }
            if (byValue.putIfAbsent(value, dict) != null) {
                throw new IllegalStateException("Duplicate value " + value + " in " + clazz.getName());
            }
            byKeyValue.put(key, value);
            byValueKey.put(value, key);
        }
        this.keyToDict = Collections.unmodifiableMap(byKey);
        this.valueToDict = Collections.unmodifiableMap(byValue);
        this.keyToValue = Collections.unmodifiableMap(byKeyValue);
        this.valueToKey = Collections.unmodifiableMap(byValueKey);
    }

    /**
     * 取枚举类共享的解析器；索引按枚举类懒建并经 {@link TransResolver} 门面注册，一个类只建一份。
     * <p>
     * 入参由类型上界保证为实现 {@link Dict} 的枚举声明类。
     */
    public static <K, V, E extends Enum<E> & Dict<K, V, E>> DictResolver<K, V> of(Class<E> enumType) {
        return TransResolver.register(enumType, () -> new DictResolver<>(enumType));
    }

    public Map<Object, Dict<?, ?, ?>> getKeyToDict() {
        return keyToDict;
    }

    public Map<Object, Dict<?, ?, ?>> getValueToDict() {
        return valueToDict;
    }

    @SuppressWarnings("unchecked")
    @Override
    public Map<K, V> resolveAll(Collection<K> codes) {
        final Map<K, V> resolved = new HashMap<>(Math.min(codes.size(), keyToValue.size()));
        for (K code : codes) {
            final V value = (V) keyToValue.get(code);
            if (value != null) {
                resolved.put(code, value);
            }
        }
        return resolved;
    }

    @SuppressWarnings("unchecked")
    @Override
    public V resolveOne(K code) {
        return (V) keyToValue.get(code);
    }

    @SuppressWarnings("unchecked")
    @Override
    public Map<V, K> reverseResolveAll(Collection<V> values) {
        final Map<V, K> resolved = new HashMap<>(Math.min(values.size(), valueToKey.size()));
        for (V value : values) {
            final K key = (K) valueToKey.get(value);
            if (key != null) {
                resolved.put(value, key);
            }
        }
        return resolved;
    }

    @SuppressWarnings("unchecked")
    @Override
    public K reverseResolveOne(V value) {
        return (K) valueToKey.get(value);
    }

}
