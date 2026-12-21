package io.github.archtiger.nut.trans.core.internal;

import java.util.ArrayList;
import java.util.List;

/**
 * 深度遍历的可钻类型配置：按运行时类精确登记与按包前缀登记，判定某类是否允许穿透实例字段。
 * <p>
 * 装配期单线程登记，登记后不移除；判定结果由 {@link NodeClassifier} 的 ClassValue 缓存，
 * 因此首次判定某类之后到来的登记对该类不生效。
 */
public final class TraversalConfig {

    private static final List<Class<?>> TYPES = new ArrayList<>();
    private static final List<String> PACKAGES = new ArrayList<>();

    private TraversalConfig() {
    }

    /**
     * 登记单个可钻类型；重复登记同一类型不重复保存。
     */
    public static void register(Class<?> type) {
        if (type == null) {
            throw new NullPointerException("type must not be null");
        }
        if (!TYPES.contains(type)) {
            TYPES.add(type);
        }
    }

    /**
     * 登记业务包前缀；前缀按 {@link String#startsWith(String)} 匹配，重复登记不重复保存。
     */
    public static void registerPackage(String prefix) {
        if (prefix == null || prefix.isEmpty()) {
            throw new IllegalArgumentException("package prefix must not be null or empty");
        }
        if (!PACKAGES.contains(prefix)) {
            PACKAGES.add(prefix);
        }
    }

    /**
     * 按运行时类判断是否可钻：精确登记命中，或类名命中任一包前缀。
     */
    public static boolean isDescendable(Class<?> type) {
        if (TYPES.contains(type)) {
            return true;
        }
        final String name = type.getName();
        for (String prefix : PACKAGES) {
            if (name.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }
}
