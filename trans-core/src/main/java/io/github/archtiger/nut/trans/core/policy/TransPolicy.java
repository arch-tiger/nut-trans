package io.github.archtiger.nut.trans.core.policy;

/**
 * 翻译策略：执行方向。目前用于 FORWARD / REVERSE，后续可扩展数据源策略等。
 *
 * @author : LiXin
 * @date : 2026/12/11
 */
public enum TransPolicy {

    /** 码值字段 → 目标字段，批量预取调 resolver.resolveAll。 */
    FORWARD,

    /** 目标字段 → 码值字段，批量预取调 resolver.reverseResolveAll。 */
    REVERSE
}
