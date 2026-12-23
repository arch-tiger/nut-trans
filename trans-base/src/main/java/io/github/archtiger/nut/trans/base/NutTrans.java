package io.github.archtiger.nut.trans.base;


import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 方法级翻译开关：由上层模块拦截后，对指定的翻译位置执行 {@code TransKit.applyDeep(Object)}。
 * <p>
 * 注解只声明翻译位置；方向与解析器仍由声明端（TransDeclaration / TransBinding）决定。
 * 指定位置的值按对象图深度翻译，根对象不必实现 {@code Translatable}。
 *
 * @author : LiXin
 * @date : 2026/12/10 23:46
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface NutTrans {

    /**
     * 翻译位置：默认返回值。
     * PARAMETER 在方法执行前翻译，RETURN 在方法执行后翻译。
     */
    TransPosition value() default TransPosition.RETURN;
}
