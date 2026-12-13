package io.github.archtiger.nut.trans;

import io.github.archtiger.nut.trans.policy.TransPosition;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 方法级翻译开关：由上层模块拦截后，对指定的翻译位置执行 {@link TransKit#apply(Translatable)}，
 * 深度搜索时执行 {@link TransKit#applyDeep(Object)}。
 * <p>
 * 注解只声明翻译位置与深度开关；方向与解析器仍由声明端（TransMeta / TransBinding）决定。
 * 深度搜索默认关闭，开启后按翻译结构遍历嵌套对象。
 *
 * @author : LiXin
 * @date : 2026/12/10 23:46
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface Trans {

    /**
     * 翻译位置：默认返回值。
     * PARAMETER 在方法执行前翻译，RETURN 在方法执行后翻译。
     */
    TransPosition value() default TransPosition.RETURN;

    /**
     * 是否深度搜索翻译：默认 false，只翻译位置上的对象本身；
     * true 时连带遍历嵌套的翻译对象。
     */
    boolean deep() default false;
}
