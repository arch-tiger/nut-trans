package io.github.archtiger.nut.trans.plan;

import io.github.archtiger.bytebean.core.FieldAccessors;
import io.github.archtiger.nut.trans.Translatable;
import io.github.archtiger.nut.trans.TransResolver;
import io.github.archtiger.nut.trans.policy.TransPolicy;

import java.util.Objects;

/**
 * 翻译动作：单个字段对的解析与回写。
 * <p>
 * 索引与策略由 {@link TransPlan} 构建期解析，执行期只按索引按策略读写，
 * 不反射、不查注册表。策略由声明端指定，执行端不关心。
 *
 * @author : LiXin
 * @date : 2026/12/11
 */
public record TransAction(
        int originIndex,
        int targetIndex,
        TransResolver<Object, Object> resolver,
        TransPolicy policy
) {

    public TransAction {
        Objects.requireNonNull(resolver, "resolver must not be null");
        Objects.requireNonNull(policy, "policy must not be null");
    }

    /**
     * 对实例执行本动作。
     * FORWARD：读 origin → resolveOne → 写 target；origin 为 null 时跳过。
     * REVERSE：读 target → reverseResolveOne → 写 origin；target 为 null 时跳过；
     *          resolver 未实现反向时抛 UnsupportedOperationException。
     */
    public void apply(FieldAccessors accessors, Translatable instance) {
        if (policy == TransPolicy.FORWARD) {
            final Object code = accessors.get(originIndex, instance);
            if (code == null) {
                return;
            }
            accessors.set(targetIndex, instance, resolver.resolveOne(code));
        } else {
            final Object value = accessors.get(targetIndex, instance);
            if (value == null) {
                return;
            }
            accessors.set(originIndex, instance, resolver.reverseResolveOne(value));
        }
    }
}
