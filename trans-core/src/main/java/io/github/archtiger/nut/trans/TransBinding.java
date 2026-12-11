package io.github.archtiger.nut.trans;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 字段级翻译绑定：标注在码值字段上，声明译文写入的目标字段与翻译器。
 *
 * @author : LiXin
 * @date : 2026/12/12
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface TransBinding {

    /**
     * 译文写入的字段名。
     */
    String into();

    /**
     * 翻译器实现类，实例由调用方提供。
     */
    Class<? extends TransResolver<?, ?>> resolver();
}
