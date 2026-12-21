package io.github.archtiger.nut.trans.base;


import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 字段级翻译绑定：翻译关系的注解式声明入口。
 * <p>
 * 这是用户声明翻译意图的两种方式之一（另一种是手动构造 {@code TransMeta}）。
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
     * 解析器定位 key：解析器类或实现 {@link Dict} 的枚举类；按该类从解析器缓存取实例，
     * 字典枚举按类建索引。
     */
    Class<? extends TransSource> resolver();

    /**
     * 执行策略，默认 FORWARD。
     */
    TransPolicy policy() default TransPolicy.FORWARD;
}
