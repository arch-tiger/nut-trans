package io.github.archtiger.nut.trans.base;

import io.github.archtiger.nut.trans.base.internal.DictResolver;

/**
 * 字典键值接口：枚举实现本接口即可作为字典数据源，键/值索引按枚举类缓存一份。
 * <p>
 * 实现类只需提供 {@link #getKey()} 与 {@link #getValue()}；解析由 {@code DictResolver}
 * 按枚举类建立索引，并可由 {@link TransResolver} 以枚举类为 key 定位。
 *
 * @author : LiXin
 * @date : 2026/12/09 13:42
 */
public non-sealed interface Dict<K, V> extends TransSource {
    K getKey();

    V getValue();

    /**
     * 根据 key 获取对应的枚举。
     */
    @SuppressWarnings("unchecked")
    static <K, V, T extends Enum<T> & Dict<K, V>> T getByKey(Class<T> clazz, K key) {
        return (T) DictResolver.of(clazz).getKeyToDict().get(key);
    }

    /**
     * 根据 value 获取对应的枚举。
     */
    @SuppressWarnings("unchecked")
    static <K, V, T extends Enum<T> & Dict<K, V>> T getByValue(Class<T> clazz, V value) {
        return (T) DictResolver.of(clazz).getValueToDict().get(value);
    }

}
