package io.github.archtiger.nut.trans;

import io.github.archtiger.nut.trans.policy.TransPosition;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 方法级翻译开关：由上层模块拦截后，对指定的翻译位置执行 {@link TransKit#apply(Translatable)}。
 * <p>
 * 注解不承载方向与解析器，二者仍由声明端（TransMeta / TransBinding）决定。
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
}
