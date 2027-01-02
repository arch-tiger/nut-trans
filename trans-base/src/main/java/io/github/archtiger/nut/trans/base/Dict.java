package io.github.archtiger.nut.trans.base;

import io.github.archtiger.nut.trans.base.internal.DictResolver;

import java.util.Objects;

/**
 * 字典键值接口：枚举实现本接口即可作为字典数据源，键/值索引按枚举类缓存一份。
 * <p>
 * 自类型上界 {@code E extends Enum<E> & Dict<K, V, E>} 把实现类约束为枚举声明类：
 * 实现时须以自身作为 {@code E}，如 {@code enum Status implements Dict<Integer, String, Status>}。
 * 普通类无法满足 {@code E extends Enum<E>} 的自类型约束，编译期即被拒绝。
 *
 * @author : LiXin
 * @since : 2026/12/09 13:42
 */
public non-sealed interface Dict<K, V, E extends Enum<E> & Dict<K, V, E>> extends TransSource {
    K getKey();

    V getValue();

    /**
     * 判断入参类型是否为合法字典类型：实现 Dict 的枚举声明类。
     * 带类体枚举常量的匿名子类、接口自身、普通类等非声明类返回 false。
     *
     * @throws NullPointerException type 为 null
     */
    static boolean isDict(Class<?> type) {
        Objects.requireNonNull(type, "type must not be null");
        return type.isEnum() && Dict.class.isAssignableFrom(type);
    }

    /**
     * 根据 key 获取对应的枚举；未命中返回 null。
     *
     * @throws NullPointerException clazz 为 null
     * @throws IllegalStateException clazz 非合法字典声明类
     */
    @SuppressWarnings("unchecked")
    static <K, V, E extends Enum<E> & Dict<K, V, E>> E getByKey(Class<E> clazz, K key) {
        return (E) dictResolver(clazz).getKeyToDict().get(key);
    }

    /**
     * 根据 value 获取对应的枚举；未命中返回 null。
     *
     * @throws NullPointerException clazz 为 null
     * @throws IllegalStateException clazz 非合法字典声明类
     */
    @SuppressWarnings("unchecked")
    static <K, V, E extends Enum<E> & Dict<K, V, E>> E getByValue(Class<E> clazz, V value) {
        return (E) dictResolver(clazz).getValueToDict().get(value);
    }

    private static <K, V, E extends Enum<E> & Dict<K, V, E>> DictResolver<K, V> dictResolver(Class<E> clazz) {
        Objects.requireNonNull(clazz, "clazz must not be null");
        if (!isDict(clazz)) {
            throw new IllegalStateException("Invalid dict class " + clazz.getName()
                    + ": must be a Dict enum declaration class");
        }
        return DictResolver.of(clazz);
    }

}
