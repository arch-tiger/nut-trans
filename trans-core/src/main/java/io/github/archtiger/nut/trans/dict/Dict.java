package io.github.archtiger.nut.trans.dict;

import io.github.archtiger.nut.trans.Translator;

import java.util.Collection;
import java.util.Map;

/**
 * @author : LiXin
 * @description : 字典项
 * @date : 2026/12/09 13:42
 */
public interface Dict<K, V> extends Translator<K, V> {
    K getKey();

    V getValue();

    @SuppressWarnings("unchecked")
    @Override
    default Map<K, V> translateAll(Collection<K> codes) {
        DictCache dictCache = DictCache.of(this.getClass());
        return (Map<K, V>) dictCache.keyToDict();
    }

    @SuppressWarnings("unchecked")
    @Override
    default Map<V, K> reverseTranslateAll(Collection<V> values) {
        return (Map<V, K>) DictCache.of(this.getClass()).valueToDict();
    }

    /**
     * 根据 key 获取对应的枚举。
     */
    @SuppressWarnings("unchecked")
    static <K, V, T extends Enum<T> & Dict<K, V>> T getByKey(Class<T> clazz, K key) {
        return (T) DictCache.of(clazz).getByKey(key);
    }

    /**
     * 根据 value 获取对应的枚举。
     */
    @SuppressWarnings("unchecked")
    static <K, V, T extends Enum<T> & Dict<K, V>> T getByValue(Class<T> clazz, V value) {
        return (T) DictCache.of(clazz).getByValue(value);
    }
}
