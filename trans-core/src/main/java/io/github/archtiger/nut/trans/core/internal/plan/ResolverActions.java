package io.github.archtiger.nut.trans.core.internal.plan;

import io.github.archtiger.nut.trans.core.internal.TranslationTask;
import org.jetbrains.annotations.ApiStatus;

/**
 * 一个解析器名下的动作，按方向分开；方向由声明在构建期编码，执行期不再判定。
 * <p>
 * 由 {@link ActionCompiler} 编译产出，供 {@link TranslationTask} 按解析器分组消费。
 * 数组不可变语义由构建方保证，消费方不得修改。
 *
 * @since : 2026/12/22
 */
@ApiStatus.Internal
public record ResolverActions(Action[] forward, Action[] reverse) {
}
