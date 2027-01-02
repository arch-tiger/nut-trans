package io.github.archtiger.nut.trans.base.internal;

import io.github.archtiger.nut.trans.base.Dict;
import io.github.archtiger.nut.trans.base.TransResolver;
import io.github.archtiger.nut.trans.base.internal.type.GenericTypes;
import org.jetbrains.annotations.ApiStatus;

import java.lang.reflect.Type;
import java.util.*;

/**
 * 字典解析器：把字典枚举建成键/值不可变索引，提供双向解析。
 * <p>
 * 本类位于 {@code internal} 子包，仅限 {@link Dict} 静态查询方法与 {@link TransResolver} 静态门面经
 * {@link #of(Class)} 取用；包外请一律走 {@code TransResolver} 入口或 {@link Dict} 静态查询方法。
 *
 * @author : LiXin
 * @since : 2026/12/12 17:40
 */
@ApiStatus.Internal
public final class DictResolver<K, V> implements TransResolver<K, V> {

    private final Map<Object, Dict<?, ?, ?>> keyToDict;
    private final Map<Object, Dict<?, ?, ?>> valueToDict;
    private final Class<?> keyType;
    private final Class<?> valueType;

    private DictResolver(Class<? extends Dict<?, ?, ?>> clazz) {
        // 内部不变量兜底：公开入口已按 Dict.isDict 判定，这里防绕过入口直接构造；
        // 异常消息属内部实现口径，一辈子一次，无成本。
        if (!Dict.isDict(clazz)) {
            throw new IllegalStateException("Dict implementation " + clazz.getName()
                    + " must be an enum declaration class");
        }
        final Object[] constants = clazz.getEnumConstants();
        // 枚举声明类直接参数化 Dict，findArguments 命中即取 K/V，桥接映射为空操作
        final Type[] typeArguments = GenericTypes.findArguments(clazz, Dict.class);
        this.keyType = GenericTypes.toClass(typeArguments[0]);
        this.valueType = typeArguments.length > 1 ? GenericTypes.toClass(typeArguments[1]) : Object.class;
        // 空枚举常量直接共享不可变单例，避免为无数据字典分配两份空 HashMap
        if (constants.length == 0) {
            this.keyToDict = Collections.emptyMap();
            this.valueToDict = Collections.emptyMap();
            return;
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
     * 取枚举类共享的解析器；索引按枚举类懒建并经 {@link TransResolverCache} 直接登记，一个类只建一份。
     * <p>
     * 入参由公开入口（{@link TransResolver#get} 与 {@link Dict} 静态查询）按 {@link Dict#isDict} 校验；
     * 本方法只负责取缓存或建索引。
     * <p>
     * 注意：绕过 {@link TransResolver#register} 门面直接登记缓存——门面已禁止字典枚举 key 经外部 factory 登记，
     * 字典槽位必须由此处内部创建，保证 {@link Dict#getByKey}/{@link Dict#getByValue} 取到的恒为 {@link DictResolver}。
     * <p>
     * key 为枚举声明类、实例为 {@link DictResolver}，两者类型不一致是合法形态：JDK 枚举无法实现带泛型实参的
     * {@link TransResolver}，字典槽位只能以枚举类为 key、由本类实例填充。
     */
    @SuppressWarnings("unchecked")
    public static <K, V, E extends Enum<E> & Dict<K, V, E>> DictResolver<K, V> of(Class<E> enumType) {
        // key 为枚举类、实例为 DictResolver：类型不一致见上述 Javadoc 说明；
        // 并发安全与复用由 TransResolverCache.register（get-or-create）承担
        return (DictResolver<K, V>) TransResolverCache.register(enumType, () -> new DictResolver<>(enumType));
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
        if (codes.isEmpty() || keyToDict.isEmpty()) {
            return Collections.emptyMap();
        }
        final Map<K, V> resolved = new HashMap<>(Math.min(codes.size(), keyToDict.size()));
        for (K code : codes) {
            final Dict<?, ?, ?> dict = keyToDict.get(code);
            if (dict != null) {
                resolved.put(code, (V) dict.getValue());
            }
        }
        return resolved.isEmpty() ? Collections.emptyMap() : resolved;
    }

    @SuppressWarnings("unchecked")
    @Override
    public V resolveOne(K code) {
        Objects.requireNonNull(code, "code must not be null");
        final Dict<?, ?, ?> dict = keyToDict.get(code);
        return dict == null ? null : (V) dict.getValue();
    }

    @SuppressWarnings("unchecked")
    @Override
    public Map<V, K> reverseResolveAll(Collection<V> values) {
        if (values.isEmpty() || valueToDict.isEmpty()) {
            return Collections.emptyMap();
        }
        final Map<V, K> resolved = new HashMap<>(Math.min(values.size(), valueToDict.size()));
        for (V value : values) {
            final Dict<?, ?, ?> dict = valueToDict.get(value);
            if (dict != null) {
                resolved.put(value, (K) dict.getKey());
            }
        }
        return resolved.isEmpty() ? Collections.emptyMap() : resolved;
    }

    @SuppressWarnings("unchecked")
    @Override
    public K reverseResolveOne(V value) {
        Objects.requireNonNull(value, "value must not be null");
        final Dict<?, ?, ?> dict = valueToDict.get(value);
        return dict == null ? null : (K) dict.getKey();
    }

}
