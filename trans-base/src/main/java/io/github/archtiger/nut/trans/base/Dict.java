package io.github.archtiger.nut.trans.base;

import io.github.archtiger.nut.trans.base.internal.DictResolver;

/**
 * 字典键值接口：枚举实现本接口即可作为字典数据源，键/值索引按枚举类缓存一份。
 * <p>
 * 自类型上界 {@code E extends Enum<E> & Dict<K, V, E>} 把实现类约束为枚举声明类：
 * 实现时须以自身作为 {@code E}，如 {@code enum Status implements Dict<Integer, String, Status>}。
 * 普通类无法满足 {@code E extends Enum<E>} 的自类型约束，编译期即被拒绝。
 *
 * @author : LiXin
 * @date : 2026/12/09 13:42
 */
public non-sealed interface Dict<K, V, E extends Enum<E> & Dict<K, V, E>> extends TransSource {
    K getKey();

    V getValue();

    /**
     * 根据 key 获取对应的枚举。
     */
    @SuppressWarnings("unchecked")
    static <K, V, E extends Enum<E> & Dict<K, V, E>> E getByKey(Class<E> clazz, K key) {
        return (E) DictResolver.of(clazz).getKeyToDict().get(key);
    }

    /**
     * 根据 value 获取对应的枚举。
     */
    @SuppressWarnings("unchecked")
    static <K, V, E extends Enum<E> & Dict<K, V, E>> E getByValue(Class<E> clazz, V value) {
        return (E) DictResolver.of(clazz).getValueToDict().get(value);
    }

}
