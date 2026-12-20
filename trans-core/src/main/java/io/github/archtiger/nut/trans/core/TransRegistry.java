package io.github.archtiger.nut.trans.core;


import java.util.Collections;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 翻译元数据注册表：按类型缓存 TransMeta，按码值字段名先到先得。
 * <p>
 * 两个来源共用一个注册表：装配期的手动注册，以及执行器首次构建时的注解扫描。
 * 同码值字段后到的声明被忽略，不覆盖也不报错；手动注册在先，因此冲突时生效的是手动声明。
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
     * 注册类型对应的翻译元数据；同一码值字段已存在时保留先注册的声明，本次注册被忽略。
     */
    public static <T extends Translatable> void register(Class<T> type, TransMeta<?, ?> transMeta) {
        CACHE.get(type).putIfAbsent(transMeta.originName(), transMeta);
    }

    public static Map<String, TransMeta<?, ?>> get(Class<? extends Translatable> type) {
        return Collections.unmodifiableMap(CACHE.get(type));
    }
}
