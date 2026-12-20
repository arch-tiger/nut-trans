package io.github.archtiger.nut.trans.base;


import java.util.*;

/**
 * 字典解析器：把字典枚举建成键/值不可变索引，提供双向解析。
 * <p>
 * 包内可见，由 {@link Dict} 默认方法经 {@link #shared(Class)} 取用；对外只暴露 {@link TransResolver} 接口。
 *
 * @author : LiXin
 * @date : 2026/12/12 17:40
 */
final class DictResolver<K, V> implements TransResolver<K, V> {

    private static final ClassValue<DictResolver<?, ?>> CACHE = new ClassValue<>() {
        @Override
        @SuppressWarnings({"unchecked", "rawtypes"})
        protected DictResolver<?, ?> computeValue(Class<?> type) {
            return of((Class) type);
        }
    };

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
     * 为字典枚举创建解析器，键/值类型由枚举声明推出，同时校验键/值重复。
     *
     * @param enumType 字典枚举类
     * @return 该枚举类对应的解析器
     */
    static <K, V, E extends Enum<E> & Dict<K, V>> DictResolver<K, V> of(Class<E> enumType) {
        return new DictResolver<>(resolveEnumClass(enumType));
    }

    /**
     * 取枚举类共享的解析器；索引按类创建一次。
     */
    @SuppressWarnings("unchecked")
    static <K, V> DictResolver<K, V> shared(Class<?> enumType) {
        return (DictResolver<K, V>) CACHE.get(enumType);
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
