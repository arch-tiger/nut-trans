package io.github.archtiger.nut.trans.plan;

import io.github.archtiger.bytebean.core.FieldAccessors;
import io.github.archtiger.nut.trans.Translatable;
import io.github.archtiger.nut.trans.TransResolver;

import java.util.Objects;

/**
 * 翻译动作：单个字段的码值解析与回写。
 * <p>
 * 索引由 {@link TransPlan} 构建期解析，执行期只按索引读写，不反射、不查注册表。
 *
 * @author : LiXin
 * @date : 2026/12/11
 */
public record TransAction(
        int originIndex,
        int targetIndex,
        TransResolver<Object, Object> resolver
) {

    public TransAction {
        Objects.requireNonNull(resolver, "resolver must not be null");
    }

    /**
     * 对实例执行本动作：读码值 → 解析 → 写译文。
     * 码值为 null 时不调用解析器，也不写目标字段；解析器无译文时写 null。
     */
    public void apply(FieldAccessors accessors, Translatable instance) {
        final Object code = accessors.get(originIndex, instance);
        if (code == null) {
            return;
        }
        accessors.set(targetIndex, instance, resolver.resolveOne(code));
    }

    /**
     * 对实例执行反向动作：读译文 → 反查 → 写码值字段。
     * 译文为 null 时不调用反查器，也不写码值字段；反查器无码值时写 null。
     * 解析器未实现反向时抛出 UnsupportedOperationException。
     */
    public void applyReverse(FieldAccessors accessors, Translatable instance) {
        final Object value = accessors.get(targetIndex, instance);
        if (value == null) {
            return;
        }
        accessors.set(originIndex, instance, resolver.reverseResolveOne(value));
    }
}
