package io.github.archtiger.nut.trans;

import io.github.archtiger.nut.trans.spec.TransMeta;

import java.util.Collections;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 翻译元数据注册表：按类型缓存 TransMeta，按码值字段名拒绝重复注册。
 *
 * @author : LiXin
 * @date : 2026/12/11
 */
public final class TransRegistry {

    private static final ClassValue<Map<String, TransMeta<?, ?>>> transMetaCache = new ClassValue<>() {
        @Override
        protected Map<String, TransMeta<?, ?>> computeValue(Class<?> type) {
            return new ConcurrentHashMap<>();
        }
    };

    private TransRegistry() {
    }

    /**
     * 注册类型对应的翻译元数据；同一类型的同一码值字段重复注册即报错。
     *
     * @throws IllegalStateException 同一码值字段重复注册
     */
    public static <T extends Translatable> void register(Class<T> type, TransMeta<?, ?> transMeta) {
        final TransMeta<?, ?> duplicated = transMetaCache.get(type).putIfAbsent(transMeta.originName(), transMeta);
        if (duplicated != null) {
            throw new IllegalStateException(
                    "Duplicate origin field " + transMeta.originName() + " in " + type.getName());
        }
    }

    public static Map<String, TransMeta<?, ?>> get(Class<? extends Translatable> type) {
        return Collections.unmodifiableMap(transMetaCache.get(type));
    }
}
