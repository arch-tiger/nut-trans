package io.github.archtiger.nut.trans.core;


import java.util.Collections;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 翻译元数据注册表：按类型缓存 TransMeta，按码值字段名先到先得。
 * <p>
 * 两个来源共用一个注册表：装配期的手动注册，以及执行器首次构建时的注解扫描。
 * 一个码值字段只允许声明一次：两个来源重叠即视为重复声明，直接抛异常，不做覆盖也不静默忽略。
 *
 * @author : LiXin
 * @date : 2026/12/11
 */
public final class TransRegistry {

    private static final ClassValue<Map<String, TransMeta<?, ?>>> CACHE = new ClassValue<>() {
        @Override
        protected Map<String, TransMeta<?, ?>> computeValue(Class<?> type) {
            return new ConcurrentHashMap<>();
        }
    };

    private TransRegistry() {
    }

    /**
     * 注册类型对应的翻译元数据；同一码值字段只允许注册一次。
     *
     * @throws IllegalStateException 该码值字段已有声明，手动注册与注解扫描重叠时同样抛出
     */
    public static <T extends Translatable> void register(Class<T> type, TransMeta<?, ?> transMeta) {
        final TransMeta<?, ?> duplicated = CACHE.get(type).putIfAbsent(transMeta.originName(), transMeta);
        if (duplicated != null) {
            throw new IllegalStateException("Duplicate origin field " + transMeta.originName()
                    + " in " + type.getName() + ": declared as " + duplicated.targetName()
                    + "/" + duplicated.policy() + " and " + transMeta.targetName() + "/" + transMeta.policy());
        }
    }

    public static Map<String, TransMeta<?, ?>> get(Class<? extends Translatable> type) {
        return Collections.unmodifiableMap(CACHE.get(type));
    }
}
