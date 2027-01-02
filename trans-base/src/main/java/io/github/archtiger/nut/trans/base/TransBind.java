package io.github.archtiger.nut.trans.base;


import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 字段级翻译绑定：翻译关系的注解式声明入口。
 * <p>
 * 注解永远标在被写入的字段上，{@link #from()} 始终指向被读取的字段。
 * 正向（reverse = false，默认）写入译文字段、from 指向码值字段；
 * 反向（reverse = true）写入码值字段、from 指向译文字段。
 * from 从标注字段的声明类沿继承链向上查找实例字段，第一个命中即锁定、不下沉到子类，找不到立即报错。
 *
 * @since : 2026/12/23
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface TransBind {

    /**
     * 读取字段名（from）：正向取码值字段、反向取译文字段；值读出后作为解析器入参，
     * 解析结果写入标注字段。
     * 从标注字段的声明类沿继承链向上查找实例字段，第一个命中即锁定、不下沉到子类，到 Object 仍未找到即声明非法。
     */
    String from();

    /**
     * 解析器定位 key：解析器类或实现 {@link Dict} 的枚举类；按该类从解析器缓存取实例，
     * 字典枚举按类建索引。
     */
    Class<? extends TransSource> resolver();

    /**
     * 是否反向翻译：false（默认）为正向（码值 → 译文），true 为反向（译文 → 码值）。
     */
    boolean reverse() default false;
}
