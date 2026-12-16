package io.github.archtiger.nut.trans.core.policy;

import io.github.archtiger.nut.trans.core.Trans;

/**
 * 翻译位置：{@link Trans} 标记的方法边界上，翻译哪些对象。
 * <p>
 * 一个对象上的字段对按各自声明的策略执行，翻译位置不筛选方向。
 *
 * @author : LiXin
 * @date : 2026/12/12
 */
public enum TransPosition {

    /** 方法返回值 */
    RETURN,

    /** 方法全部参数：null 或非 Translatable 的参数零动作 */
    PARAMETER
}
