package io.github.archtiger.nut.trans.core.internal.walk;

import io.github.archtiger.bytebean.shaded.caffeine.cache.Caffeine;
import org.jetbrains.annotations.ApiStatus;

import java.util.Collections;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 深度遍历的可钻类型缓存：显式登记的类与命中基础包名的类记入弱键缓存，均未命中时不写入；
 * 并提供 JDK 命名模块判定供登记入口与遍历分类器共用。
 * <p>
 * 节点元数据由 {@link NodeClassifier} 按 ClassValue 缓存，首次判定某类之后到来的登记对该类不生效。
 *
 * @since : 2026/12/23
 */
@ApiStatus.Internal
public final class DescendableCache {

    private static final Set<Class<?>> TYPES = Collections.newSetFromMap(Caffeine.newBuilder()
            .weakKeys()
            .<Class<?>, Boolean>build()
            .asMap());

    private static final Set<String> PACKAGES = Collections.newSetFromMap(new ConcurrentHashMap<>());

    private DescendableCache() {
    }

    /**
     * 登记单个可钻类型；null 校验为内部不变量兜底，入口已拦截。
     */
    public static void register(Class<?> type) {
        Objects.requireNonNull(type, "type must not be null");
        TYPES.add(type);
    }

    /**
     * 登记业务基础包名，按包边界匹配该包及其子包；null / 空校验为内部不变量兜底，入口已拦截。
     */
    public static void registerPackage(String prefix) {
        if (prefix == null || prefix.isEmpty()) {
            throw new IllegalArgumentException("package prefix must not be null or empty");
        }
        PACKAGES.add(prefix);
    }

    /**
     * 查询类是否可钻；直接命中或包名命中时记入类型缓存，均未命中不写入。
     */
    public static boolean isRegistered(Class<?> type) {
        if (TYPES.contains(type)) {
            return true;
        }
        final String pkg = type.getPackageName();
        for (String prefix : PACKAGES) {
            if (pkg.equals(prefix) || pkg.startsWith(prefix + ".")) {
                TYPES.add(type);
                return true;
            }
        }
        return false;
    }

    /**
     * 模块是否属于 JDK 命名模块（java. / jdk.）。
     */
    public static boolean isJdkModule(Module module) {
        if (!module.isNamed()) {
            return false;
        }
        final String name = module.getName();
        return name.startsWith("java.") || name.startsWith("jdk.");
    }
}
