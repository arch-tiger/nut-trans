package io.github.archtiger.nut.trans.base;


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
     *
     * @return 该枚举类注册的解析器；已注册时直接返回缓存实例，不重复构建
     */
    static <K, V, E extends Enum<E> & Dict<K, V>> TransResolver<K, V> register(Class<E> enumType) {
        return TransResolver.register(enumType, () -> build(enumType));
    }

    /**
     * 取枚举类注册的解析器：先查缓存，未命中时经 {@link #register(Class)} 注册后再取，
     * 保证返回值一定在缓存中。注册工厂直接构建解析器，不会回到本方法。
     * 常量专属类体的 getClass() 是匿名子类，需归一到声明类。
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private TransResolver<K, V> resolver() {
        final Class enumClass = DictResolver.resolveEnumClass(getClass());
        final TransResolver<?, ?> cached = TransResolverCache.find(enumClass);
        return cached == null ? (TransResolver<K, V>) register(enumClass) : (TransResolver<K, V>) cached;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static <K, V> TransResolver<K, V> build(Class<?> enumClass) {
        return DictResolver.of((Class) enumClass);
    }
}
