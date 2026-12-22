package io.github.archtiger.nut.trans.core.internal.task;

import io.github.archtiger.nut.trans.base.TransResolver;

import java.util.Map;

/**
 * 翻译任务的执行上下文：按解析器分组的正/反两张已解析结果表，装载后只读。
 * <p>
 * 表由 {@link TranslationTask} 批量解析后传入，{@link #of} 只持有引用、不解析不拷贝：正向为「码值 → 译文」，
 * 反向为「译文 → 码值」。返回后即密封，回填阶段只查表、不再触碰解析器。命名空间即解析器实例，按身份区分。
 * 由 {@link TranslationTask} 每次调用时创建，随任务结束由 GC 回收；非线程安全，任务内单线程使用。
 * {@code internal} 包不导出，本类不属于对外 API。
 *
 * @author : LiXin
 * @date : 2026/12/19
 */
public final class Context {

    private final Map<TransResolver<?, ?>, Map<Object, Object>> forward;
    private final Map<TransResolver<?, ?>, Map<Object, Object>> reverse;

    private Context(Map<TransResolver<?, ?>, Map<Object, Object>> forward,
                    Map<TransResolver<?, ?>, Map<Object, Object>> reverse) {
        this.forward = forward;
        this.reverse = reverse;
    }

    /**
     * 由已解析的正/反结果表创建上下文，本方法不再触发解析、也不拷贝入参：
     * forward 为「解析器 → 码值 → 译文」，reverse 为「解析器 → 译文 → 码值」。
     * 命名空间即解析器实例，按身份区分（入参需为身份语义的 Map）；表内键按 equals 区分。
     * <p>
     * 模块内不导出：只由 {@link TranslationTask} 在任务内调用，不对外暴露装载入口。
     *
     * @param forward 正向解析结果表：解析器 → 码值 → 译文
     * @param reverse 反向解析结果表：解析器 → 译文 → 码值
     */
    public static Context of(Map<TransResolver<?, ?>, Map<Object, Object>> forward,
                             Map<TransResolver<?, ?>, Map<Object, Object>> reverse) {
        return new Context(forward, reverse);
    }

    /**
     * 取该解析器的正向结果表；没有对应解析器时返回 null。
     * 供回填阶段按动作取一次、在段内复用，省掉逐对象的外层查找。包内使用，调用方不得修改返回的表。
     */
    public Map<Object, Object> forwardTable(TransResolver<?, ?> transResolver) {
        return forward.get(transResolver);
    }

    /**
     * 取该解析器的反向结果表；没有对应解析器时返回 null。约束同 {@link #forwardTable}。
     */
    public Map<Object, Object> reverseTable(TransResolver<?, ?> transResolver) {
        return reverse.get(transResolver);
    }
}
