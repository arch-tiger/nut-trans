package io.github.archtiger.nut.trans.base.internal;

import io.github.archtiger.nut.trans.base.Dict;
import io.github.archtiger.nut.trans.base.TransResolver;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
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
    private final Class<?> keyType;
    private final Class<?> valueType;

    private DictResolver(Class<? extends Dict<?, ?, ?>> clazz) {
        final Object[] constants = clazz.getEnumConstants();
        if (constants == null) {
            throw new IllegalStateException("Dict implementation " + clazz.getName()
                    + " must be an enum declaration class");
        }
        final Map<Object, Dict<?, ?, ?>> dictByKey = new HashMap<>();
        final Map<Object, Dict<?, ?, ?>> dictByValue = new HashMap<>();
        for (Object constant : constants) {
            final Dict<?, ?, ?> dict = (Dict<?, ?, ?>) constant;
            final Object key = Objects.requireNonNull(dict.getKey());
            final Object value = Objects.requireNonNull(dict.getValue());
            if (dictByKey.putIfAbsent(key, dict) != null) {
                throw new IllegalStateException("Duplicate key " + key + " in " + clazz.getName());
            }
            if (dictByValue.putIfAbsent(value, dict) != null) {
                throw new IllegalStateException("Duplicate value " + value + " in " + clazz.getName());
            }
        }
        this.keyToDict = Collections.unmodifiableMap(dictByKey);
        this.valueToDict = Collections.unmodifiableMap(dictByValue);
        final Type[] typeArguments = dictInterfaceArguments(clazz);
        this.keyType = typeArguments[0] instanceof Class<?> k ? k : Object.class;
        this.valueType = typeArguments[1] instanceof Class<?> v ? v : Object.class;
    }

    /**
     * 沿枚举实现的 {@code Dict<K, V, E>} 接口取 K/V 实参；枚举声明类直接参数化 Dict，实参确定。
     */
    private static Type[] dictInterfaceArguments(Class<? extends Dict<?, ?, ?>> clazz) {
        for (Type type : clazz.getGenericInterfaces()) {
            if (type instanceof ParameterizedType parameterized
                    && parameterized.getRawType() == Dict.class) {
                return parameterized.getActualTypeArguments();
            }
        }
        return new Type[]{Object.class, Object.class};
    }

    @Override
    public Class<?> keyType() {
        return keyType;
    }

    @Override
    public Class<?> valueType() {
        return valueType;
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
        final Map<K, V> resolved = new HashMap<>(Math.min(codes.size(), keyToDict.size()));
        for (K code : codes) {
            final Dict<?, ?, ?> dict = keyToDict.get(code);
            if (dict != null) {
                resolved.put(code, (V) dict.getValue());
            }
        }
        return resolved;
    }

    @SuppressWarnings("unchecked")
    @Override
    public V resolveOne(K code) {
        final Dict<?, ?, ?> dict = keyToDict.get(code);
        return dict == null ? null : (V) dict.getValue();
    }

    @SuppressWarnings("unchecked")
    @Override
    public Map<V, K> reverseResolveAll(Collection<V> values) {
        final Map<V, K> resolved = new HashMap<>(Math.min(values.size(), valueToDict.size()));
        for (V value : values) {
            final Dict<?, ?, ?> dict = valueToDict.get(value);
            if (dict != null) {
                resolved.put(value, (K) dict.getKey());
            }
        }
        return resolved;
    }

    @SuppressWarnings("unchecked")
    @Override
    public K reverseResolveOne(V value) {
        final Dict<?, ?, ?> dict = valueToDict.get(value);
        return dict == null ? null : (K) dict.getKey();
    }

}
