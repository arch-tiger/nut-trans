package io.github.archtiger.nut.trans.base;

/**
 * 翻译来源标记：解析器与字典枚举的共同上界。
 * <p>
 * 仅用于把两类可定位解析器的类型收敛到单一注解上界，不声明行为。
 *
 * @since : 2026/12/21
 */
public sealed interface TransSource permits TransResolver, Dict {
}
