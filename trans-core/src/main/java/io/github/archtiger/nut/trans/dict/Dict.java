package io.github.archtiger.nut.trans.dict;

import io.github.archtiger.nut.trans.TransResolver;

import java.util.Collection;
import java.util.Map;

/**
 * @author : LiXin
 * @description : 字典项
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
     * 注册整个枚举类的字典索引；在枚举静态初始化块中、所有常量声明之后调用。
     * 构造器中枚举常量数组尚未就绪，不可调用。
     */
    static <K, V, E extends Enum<E> & Dict<K, V>> void register(Class<E> enumType) {
        TransResolver.computeIfAbsent(enumType, () -> DictResolver.of(enumType));
    }

    /**
     * 取枚举类注册的解析器；常量专属类体的 getClass() 是匿名子类，需归一到声明类。
     */
    private TransResolver<K, V> resolver() {
        final Class<Dict<K, V>> enumClass = DictResolver.resolveEnumClass(getClass());
        return TransResolver.of(enumClass);
    }
}
