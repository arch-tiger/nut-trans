package io.github.archtiger.nuttrans;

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

    private final Map<Object, Dict<?, ?>> dictByKey;
    private final Map<Object, Dict<?, ?>> dictByValue;

    private DictCache(Class<?> clazz) {
        Object[] constants = clazz.getEnumConstants();
        Map<Object, Dict<?, ?>> byKey = new HashMap<>();
        Map<Object, Dict<?, ?>> byValue = new HashMap<>();
        for (Object constant : constants) {
            Dict<?, ?> dict = (Dict<?, ?>) constant;
            Object key = Objects.requireNonNull(dict.getKey());
            Object value = Objects.requireNonNull(dict.getValue());
            if (byKey.putIfAbsent(key, dict) != null) {
                throw new IllegalStateException("Duplicate key " + key + " in " + clazz.getName());
            }
            if (byValue.putIfAbsent(value, dict) != null) {
                throw new IllegalStateException("Duplicate value " + value + " in " + clazz.getName());
            }
        }
        this.dictByKey = Collections.unmodifiableMap(byKey);
        this.dictByValue = Collections.unmodifiableMap(byValue);
    }

    /**
     * 获取字典枚举的缓存实例。
     *
     * @param clazz 字典枚举类
     * @return 该枚举类对应的缓存
     */
    public static DictCache of(Class<?> clazz) {
        return CACHE.get(clazz);
    }

    /**
     * 按键查找字典项。
     */
    public Dict<?, ?> getByKey(Object key) {
        return dictByKey.get(key);
    }

    /**
     * 按值查找字典项。
     */
    public Dict<?, ?> getByValue(Object value) {
        return dictByValue.get(value);
    }

}
