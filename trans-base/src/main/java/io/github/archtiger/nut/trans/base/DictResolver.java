package io.github.archtiger.nut.trans.base;


import java.util.*;

/**
 * 字典解析器：把字典枚举建成键/值不可变索引，提供双向解析。
 * <p>
 * 包内可见，由 {@link Dict} 默认方法经 {@link #get(Class)} 取用；对外只暴露 {@link TransResolver} 接口。
 *
 * @author : LiXin
 * @date : 2026/12/12 17:40
 */
final class DictResolver<K, V> implements TransResolver<K, V> {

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
     * 取枚举类共享的解析器；索引按枚举类懒建并注册进 {@link TransResolverCache}，一个类只建一份。
     */
    @SuppressWarnings("unchecked")
    static <K, V> DictResolver<K, V> of(Class<?> enumType) {
        final Class<?> dictClass = resolveEnumClass(enumType);
        final TransResolver<?, ?> cached = TransResolverCache.get(dictClass);
        if (cached != null) {
            return (DictResolver<K, V>) cached;
        }
        return (DictResolver<K, V>) TransResolverCache.register(dictClass, () -> new DictResolver<>(dictClass));
    }

    /**
     * 带常量专属类体的枚举常量，其 getClass() 是匿名子类，注册键必须归一到声明它的枚举类。
     */
    @SuppressWarnings("unchecked")
    static <D extends Dict<?, ?>> Class<D> resolveEnumClass(Class<?> clazz) {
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
