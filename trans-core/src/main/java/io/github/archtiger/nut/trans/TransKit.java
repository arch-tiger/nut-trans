package io.github.archtiger.nut.trans;

import io.github.archtiger.nut.trans.plan.TransPlan;

import java.util.Objects;

/**
 * 翻译门面：对实现 {@link Translatable} 的对象执行已注册的翻译。
 *
 * @author : LiXin
 * @date : 2026/12/11
 */
public final class TransKit {

    private static final ClassValue<TransPlan> PLANS = new ClassValue<>() {
        @Override
        protected TransPlan computeValue(Class<?> type) {
            return TransPlan.of(type);
        }
    };

    private TransKit() {
    }

    /**
     * 翻译对象：按类型命中缓存计划并执行。
     * 码值字段保持原值，译文写入各元数据指定的目标字段。
     *
     * @param instance 待翻译对象，非 null
     * @throws NullPointerException instance 为 null
     */
    public static void apply(Translatable instance) {
        Objects.requireNonNull(instance, "instance must not be null");
        PLANS.get(instance.getClass()).apply(instance);
    }
}
