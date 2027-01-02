package io.github.archtiger.nut.trans.base;

/**
 * 翻译位置：{@link NutTrans} 标记的方法边界上，翻译哪些对象。
 * <p>
 * 一个对象上的字段对按各自声明的策略执行，翻译位置不筛选方向。
 *
 * @author : LiXin
 * @since : 2026/12/12
 */
public enum TransPosition {

    /** 方法返回值 */
    RETURN,

    /** 方法全部参数：null 或非 Translatable 的参数零动作 */
    PARAMETER,

    /** 方法参数与返回值都翻译：等价于 PARAMETER + RETURN 的组合 */
    BOTH
}
