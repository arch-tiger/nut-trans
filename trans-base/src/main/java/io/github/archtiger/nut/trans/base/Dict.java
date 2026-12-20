package io.github.archtiger.nut.trans.base;


import java.util.Collection;
import java.util.Map;

/**
 * @author : LiXin
 * @description : 字典项；枚举实例即解析器，键/值索引按枚举类缓存
 * @date : 2026/12/09 13:42
 */
public interface Dict<K, V> extends TransResolver<K, V> {
    K getKey();

    V getValue();

    @Override
    default Map<K, V> resolveAll(Collection<K> codes) {
        return resolver().resolveAll(codes);
    }

    @Override
    default Map<V, K> reverseResolveAll(Collection<V> values) {
        return resolver().reverseResolveAll(values);
    }

    /**
     * 取枚举类的解析器；索引按枚举类缓存一份。
     * 常量专属类体的 getClass() 是匿名子类，需归一到声明类。
     */
    private TransResolver<K, V> resolver() {
        final Class<Dict<K, V>> enumClass = DictResolver.resolveEnumClass(getClass());
        return DictResolver.shared(enumClass);
    }
}
