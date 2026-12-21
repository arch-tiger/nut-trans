package io.github.archtiger.nut.trans.base;

import io.github.archtiger.nut.trans.base.internal.DictResolver;

import java.util.Collection;
import java.util.Map;

/**
 * 字典键值接口：枚举实现本接口即可作为翻译解析器，键/值索引按枚举类缓存一份。
 * <p>
 * 默认方法委托 {@link DictResolver} 完成双向解析，实现类只需提供 {@link #getKey()}
 * 与 {@link #getValue()}。常量专属类体的匿名子类会在索引构建时归一到声明类。
 *
 * @author : LiXin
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
        return DictResolver.of(getClass());
    }
}
