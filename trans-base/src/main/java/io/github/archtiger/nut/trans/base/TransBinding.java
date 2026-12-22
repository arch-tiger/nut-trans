package io.github.archtiger.nut.trans.base;


import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 字段级翻译绑定：翻译关系的注解式声明入口。
 * <p>
 * 注解永远标在"被写入的那一方"——正向（forward = true）时标在译文字段上（target），
 * 反向（forward = false）时标在码值字段上（反向动作的写入目标）。
 * 注解指定的 {@link #from()} 是"读取来源"的字段名，执行端沿继承链向上查找，
 * 找不到立即报错。
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface TransBinding {

    /**
     * 读取来源字段名：正向时从该字段读码值、写入标注字段；反向时从标注字段读译文、写回该字段。
     * 查找沿继承链向上进行，到 Object 仍未找到即声明非法。
     */
    String from();

    /**
     * 解析器定位 key：解析器类或实现 {@link Dict} 的枚举类；按该类从解析器缓存取实例，
     * 字典枚举按类建索引。
     */
    Class<? extends TransSource> resolver();

    /**
     * 执行方向：true 为正向（码值 → 译文），false 为反向（译文 → 码值），默认 true。
     */
    boolean forward() default true;
}
