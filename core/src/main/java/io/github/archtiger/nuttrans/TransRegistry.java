package io.github.archtiger.nuttrans;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 翻译器注册表：按名查找翻译器。
 *
 * @author : LiXin
 * @date : 2026/12/11
 */
public class TransRegistry<T extends Translatable> {
    private static final Map<Class<?>, List<TransMeta<?>>> transMetaCache = new ConcurrentHashMap<>();

    /**
     * 注册类型对应的翻译元数据。
     */
    public static <T extends Translatable> void registry(Class<T> type, TransMeta<T> tTransMeta) {
        transMetaCache.computeIfAbsent(type, key -> new CopyOnWriteArrayList<>()).add(tTransMeta);
    }

    public List<TransMeta<?>> get(Class<?> type) {
        return transMetaCache.get(type);
    }
}
