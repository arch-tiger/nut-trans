package io.github.archtiger.nut.trans;

import io.github.archtiger.nut.trans.spec.TransMeta;

import java.util.Collections;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 翻译元数据注册表：按类型缓存 TransMeta，按码值字段名拒绝重复注册。
 * <p>
 * 首次构建翻译结构或计划后关闭注册；继续注册抛 IllegalStateException。
 *
 * @author : LiXin
 * @date : 2026/12/11
 */
public final class TransRegistry {

    private static final Object LOCK = new Object();

    private static final ClassValue<Map<String, TransMeta<?, ?>>> transMetaCache = new ClassValue<>() {
        @Override
        protected Map<String, TransMeta<?, ?>> computeValue(Class<?> type) {
            return new ConcurrentHashMap<>();
        }
    };

    /**
     * 注册关闭标记；首次构建结构或计划后置位。
     */
    private static boolean frozen;

    private TransRegistry() {
    }

    /**
     * 注册类型对应的翻译元数据；同一类型的同一码值字段重复注册即报错。
     *
     * @throws IllegalStateException 注册已关闭，或同一码值字段重复注册
     */
    public static <T extends Translatable> void register(Class<T> type, TransMeta<?, ?> transMeta) {
        synchronized (LOCK) {
            if (frozen) {
                throw new IllegalStateException(
                        "TransRegistry is frozen; register after first resolve or apply");
            }
            final TransMeta<?, ?> duplicated = transMetaCache.get(type).putIfAbsent(transMeta.originName(), transMeta);
            if (duplicated != null) {
                throw new IllegalStateException(
                        "Duplicate origin field " + transMeta.originName() + " in " + type.getName());
            }
        }
    }

    /**
     * 关闭注册：首次构建翻译结构或计划前调用。
     */
    public static void freeze() {
        synchronized (LOCK) {
            frozen = true;
        }
    }

    public static Map<String, TransMeta<?, ?>> get(Class<? extends Translatable> type) {
        return Collections.unmodifiableMap(transMetaCache.get(type));
    }
}
