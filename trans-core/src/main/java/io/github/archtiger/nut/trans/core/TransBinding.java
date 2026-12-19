package io.github.archtiger.nut.trans.core;

import io.github.archtiger.nut.trans.core.policy.TransPolicy;
import io.github.archtiger.nut.trans.core.resolver.TransResolver;
import io.github.archtiger.nut.trans.core.support.model.TransMeta;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 字段级翻译绑定：翻译关系的注解式声明入口。
 * <p>
 * 这是用户声明翻译意图的两种方式之一（另一种是手动构造 {@link TransMeta}）。
 * 执行策略在此注解中指定（默认 {@link TransPolicy#FORWARD}），执行端只按声明执行。
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface TransBinding {

    /**
     * 配对的目标字段名。FORWARD 时译文写入此字段，REVERSE 时从此字段读译文反查码值。
     */
    String into();

    /**
     * 翻译器实现类。FORWARD 批量预取调 resolveAll，REVERSE 批量预取调 reverseResolveAll。
     */
    Class<? extends TransResolver<?, ?>> resolver();

    /**
     * 执行策略，默认 FORWARD。
     */
    TransPolicy policy() default TransPolicy.FORWARD;
}
