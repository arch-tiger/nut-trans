package io.github.archtiger.nut.trans.core.executor;

import io.github.archtiger.bytebean.core.FieldAccessors;
import io.github.archtiger.nut.trans.core.TransMeta;
import io.github.archtiger.nut.trans.core.Translatable;
import io.github.archtiger.nut.trans.core.policy.TransPolicy;
import io.github.archtiger.nut.trans.core.resolver.TransResolver;

import java.util.Objects;

/**
 * 翻译动作：单个字段对的解析与回写。
 * <p>
 * 索引由 {@link TransExecutor} 构建期解析为 int 以加速读写，resolver 与策略直接透传 {@link TransMeta}。
 * 执行期只按索引按策略读写，不反射、不查注册表，策略由声明端指定；仅包内可见。
 *
 * @author : LiXin
 * @date : 2026/12/11
 */
record TransAction(
        int originIndex,
        int targetIndex,
        TransMeta<?, ?> meta
) {

    TransAction {
        Objects.requireNonNull(meta, "meta must not be null");
    }

    /**
     * 对实例执行本动作，策略由 meta.policy() 指定。
     * FORWARD：读 origin → resolveOne → 写 target；origin 为 null 时跳过。
     * REVERSE：读 target → reverseResolveOne → 写 origin；target 为 null 时跳过；
     * resolver 未实现反向时抛 UnsupportedOperationException。
     */
    @SuppressWarnings("unchecked")
    void apply(FieldAccessors accessors, Translatable instance) {
        final TransResolver<Object, Object> resolver = (TransResolver<Object, Object>) meta.resolver();
        if (meta.policy() == TransPolicy.FORWARD) {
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
