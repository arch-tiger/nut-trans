package io.github.archtiger.nut.trans.core;

import io.github.archtiger.nut.trans.core.internal.walk.DescendableCache;

/**
 * 深度遍历的可钻类型登记入口：扩展 {@link TransKit#applyDeep(Object)} 穿透的字段范围。
 * <p>
 * 默认只穿透三类容器（数组 / {@code Map} / {@code Iterable}）与 {@code Translatable} 实现类；未登记的非 {@code Translatable} 包装层
 * 判为标量，其内部对象不会被发现。本类登记的类型与包前缀追加到默认范围，登记不移除；JDK 命名模块（{@code java.*} / {@code jdk.*}）
 * 的类型与包前缀不参与字段穿透（其字段全部声明在 JDK 模块且承载不了翻译声明），登记即抛配置异常。
 * 须在首次 {@code applyDeep} 之前单线程完成，节点元数据按运行时类缓存且不失效。
 */
public final class TransTraversal {

    private TransTraversal() {
    }

    /**
     * 登记单个可钻类型，按运行时类精确匹配。
     *
     * @param type 可钻类型，非 JDK 命名模块中的类型，非 null
     * @throws NullPointerException     type 为 null
     * @throws IllegalArgumentException type 来自 JDK 命名模块
     */
    public static void register(Class<?> type) {
        if (type == null) {
            throw new NullPointerException("type must not be null");
        }
        if (isJdkModule(type.getModule())) {
            throw new IllegalArgumentException(
                    "JDK type " + type.getName() + " cannot be registered as descendable");
        }
        DescendableCache.register(type);
    }

    /**
     * 登记可钻类型的包前缀，按类名 {@link String#startsWith(String)} 匹配。
     *
     * @param prefix 包前缀，非 null 非空，且不得匹配 JDK 命名模块中的任何类名
     * @throws IllegalArgumentException prefix 为 null / 空，或其前缀范围覆盖 JDK 命名模块中的类名
     */
    public static void registerPackage(String prefix) {
        if (prefix == null || prefix.isEmpty()) {
            throw new IllegalArgumentException("package prefix must not be null or empty");
        }
        if (matchesJdkPackage(prefix)) {
            throw new IllegalArgumentException(
                    "JDK package prefix " + prefix + " cannot be registered as descendable");
        }
        DescendableCache.registerPackage(prefix);
    }

    /**
     * 类是否来自 JDK 命名模块（java. / jdk.）。
     */
    private static boolean isJdkModule(Module module) {
        if (!module.isNamed()) {
            return false;
        }
        final String name = module.getName();
        return name.startsWith("java.") || name.startsWith("jdk.");
    }

    /**
     * 包前缀是否覆盖 JDK 命名模块中的任何类名：命中模块包本身、其子包或包内类名前缀均拒绝。
     */
    private static boolean matchesJdkPackage(String prefix) {
        for (Module module : ModuleLayer.boot().modules()) {
            if (!isJdkModule(module)) {
                continue;
            }
            for (String pkg : module.getPackages()) {
                if (pkg.startsWith(prefix) || prefix.startsWith(pkg + ".")) {
                    return true;
                }
            }
        }
        return false;
    }
}
