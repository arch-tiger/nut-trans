package io.github.archtiger.nut.trans.core;

import io.github.archtiger.nut.trans.core.internal.walk.DescendableCache;

/**
 * 深度遍历的可钻类型登记入口：扩展 {@link TransKit#applyDeep(Object)} 穿透的字段范围。
 * <p>
 * 默认只穿透三类容器（数组 / {@code Map} / {@code Iterable}）与 {@code Translatable} 实现类；未登记的非 {@code Translatable} 包装层
 * 判为标量，其内部对象不会被发现。本类登记的类型与包前缀追加到默认范围，登记不移除。
 * 须在首次 {@code applyDeep} 之前单线程完成，节点元数据按运行时类缓存且不失效。
 */
public final class TransTraversal {

    private TransTraversal() {
    }

    /**
     * 登记单个可钻类型，按运行时类精确匹配。
     *
     * @param type 可钻类型，非 null
     */
    public static void register(Class<?> type) {
        DescendableCache.register(type);
    }

    /**
     * 登记可钻类型的包前缀，按类名 {@link String#startsWith(String)} 匹配。
     *
     * @param prefix 包前缀，非 null 非空
     */
    public static void registerPackage(String prefix) {
        DescendableCache.registerPackage(prefix);
    }
}
