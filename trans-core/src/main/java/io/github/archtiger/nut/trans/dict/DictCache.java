package io.github.archtiger.nut.trans.dict;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 字典缓存：按枚举类缓存 Dict 的键/值索引，提供按键、按值的反向查找。
 *
 * @author : LiXin
 * @description : 字典枚举的缓存
 * @date : 2026/12/09 22:02
 */
class DictCache {

    private static final ClassValue<DictCache> CACHE = new ClassValue<>() {
        @Override
        protected DictCache computeValue(Class<?> type) {
            return new DictCache(type);
        }
    };

    private final Map<Object, Dict<?, ?>> keyToDict;
    private final Map<Object, Dict<?, ?>> valueToDict;

    private DictCache(Class<?> clazz) {
        if (!clazz.isEnum()) {
            throw new IllegalArgumentException(clazz.getName() + " is not an enum type");
        }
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
     * 获取字典枚举的缓存实例。
     *
     * @param clazz 字典枚举类
     * @return 该枚举类对应的缓存
     */
    public static DictCache of(Class<?> clazz) {
        Objects.requireNonNull(clazz, "clazz is null");
        return CACHE.get(resolveEnumClass(clazz));
    }

    /**
     * 带常量专属类体的枚举常量，其 getClass() 是匿名子类，缓存键必须归一到声明它的枚举类。
     */
    private static Class<?> resolveEnumClass(Class<?> clazz) {
        if (clazz.isEnum()) {
            return clazz;
        }
        final Class<?> superclass = clazz.getSuperclass();
        if (superclass != null && superclass.isEnum()) {
            return superclass;
        }
        throw new IllegalArgumentException(clazz.getName() + " is not an enum type");
    }

    /**
     * 键到字典项的不可变映射；值是字典枚举常量本身，不是它的译文。
     */
    public Map<Object, Dict<?, ?>> keyToDict() {
        return keyToDict;
    }

    /**
     * 值到字典项的不可变映射；值是字典枚举常量本身，不是它的译文。
     */
    public Map<Object, Dict<?, ?>> valueToDict() {
        return valueToDict;
    }

    /**
     * 按键查找字典项。
     */
    public Dict<?, ?> getByKey(Object key) {
        return keyToDict.get(key);
    }

    /**
     * 按值查找字典项。
     */
    public Dict<?, ?> getByValue(Object value) {
        return valueToDict.get(value);
    }

}
