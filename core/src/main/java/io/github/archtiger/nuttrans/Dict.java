package io.github.archtiger.nuttrans;

/**
 *
 * @author : LiXin
 * @description : 这里填写类的作用描述
 * @date : 2026/12/09 13:42
 */
public interface Dict<K, V> {
    K getKey();

    V getValue();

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
