package io.github.archtiger.nut.trans.core.internal.walk;

import io.github.archtiger.bytebean.shaded.caffeine.cache.Caffeine;

import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 深度遍历的可钻类型缓存：显式登记的类与命中包前缀的类记入弱键缓存，未命中不写入。
 * <p>
 * 节点元数据由 {@link NodeClassifier} 按 ClassValue 缓存，首次判定某类之后到来的登记对该类不生效。
 */
public final class DescendableCache {

    private static final Set<Class<?>> TYPES = Collections.newSetFromMap(Caffeine.newBuilder()
            .weakKeys()
            .<Class<?>, Boolean>build()
            .asMap());

    private static final Set<String> PACKAGES = Collections.newSetFromMap(new ConcurrentHashMap<>());

    private DescendableCache() {
    }

    /**
     * 登记单个可钻类型。
     */
    public static void register(Class<?> type) {
        if (type == null) {
            throw new NullPointerException("type must not be null");
        }
        TYPES.add(type);
    }

    /**
     * 登记业务包前缀，按类名前缀匹配。
     */
    public static void registerPackage(String prefix) {
        if (prefix == null || prefix.isEmpty()) {
            throw new IllegalArgumentException("package prefix must not be null or empty");
        }
        PACKAGES.add(prefix);
    }

    /**
     * 查询类是否可钻；未命中不写入缓存。
     */
    public static boolean isRegistered(Class<?> type) {
        if (TYPES.contains(type)) {
            return true;
        }
        final String name = type.getName();
        for (String prefix : PACKAGES) {
            if (name.startsWith(prefix)) {
                TYPES.add(type);
                return true;
            }
        }
        return false;
    }
}
