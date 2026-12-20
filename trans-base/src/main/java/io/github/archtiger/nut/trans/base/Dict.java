package io.github.archtiger.nut.trans.base;


import java.util.Collection;
import java.util.Map;

/**
 * @author : LiXin
 * @description : 字典项；解析器在首次取用时自动注册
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
     * 取枚举类的解析器；首次取用时按常量建索引并缓存。
     * 常量专属类体的 getClass() 是匿名子类，需归一到声明类。
     */
    private TransResolver<K, V> resolver() {
        final Class<Dict<K, V>> enumClass = DictResolver.resolveEnumClass(getClass());
        return TransResolver.of(enumClass);
    }
}
