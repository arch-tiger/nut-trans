package io.github.archtiger.nut.trans.core.internal;

import io.github.archtiger.nut.trans.core.TransResolver;

import java.util.Collection;
import java.util.Map;

/**
 * 翻译任务的执行上下文：按解析器分组的正/反两张已解析结果表，装载后只读。
 * <p>
 * 表由 {@code TransKit} 批量解析后传入，{@link #of} 只持有引用、不解析不拷贝：正向为「码值 → 译文」，
 * 反向为「译文 → 码值」。返回后即密封，回填阶段只查表、不再触碰解析器。命名空间即解析器实例，按身份区分。
 * 由 {@code TransKit} 每次调用时创建，并作为 try-with-resources 资源随任务结束关闭；非线程安全，任务内单线程使用。
 * {@code internal} 包不导出，本类不属于对外 API。
 *
 * @author : LiXin
 * @date : 2026/12/19
 */
public final class TransContext implements AutoCloseable {

    private final Map<TransResolver<?, ?>, Map<Object, Object>> forward;
    private final Map<TransResolver<?, ?>, Map<Object, Object>> reverse;

    private TransContext(Map<TransResolver<?, ?>, Map<Object, Object>> forward,
                         Map<TransResolver<?, ?>, Map<Object, Object>> reverse) {
        this.forward = forward;
        this.reverse = reverse;
    }

    /**
     * 由已解析的正/反结果表创建上下文，本方法不再触发解析、也不拷贝入参：
     * forward 为「解析器 → 码值 → 译文」，reverse 为「解析器 → 译文 → 码值」。
     * 命名空间即解析器实例，按身份区分（入参需为身份语义的 Map）；表内键按 equals 区分。
     * <p>
     * 包内不导出：只由 {@code TransKit} 在任务内调用，不对外暴露装载入口。
     *
     * @param forward 正向解析结果表：解析器 → 码值 → 译文
     * @param reverse 反向解析结果表：解析器 → 译文 → 码值
     */
    public static TransContext of(Map<TransResolver<?, ?>, Map<Object, Object>> forward,
                                  Map<TransResolver<?, ?>, Map<Object, Object>> reverse) {
        return new TransContext(forward, reverse);
    }


    /**
     * 正向取值：码值 → 译文；未命中返回 null。构造完成后上下文只读。
     */
    public <V> V getValueByKey(TransResolver<?, ?> transResolver, Object code) {
        return lookup(forward, transResolver, code);
    }

    /**
     * 反向取值：译文 → 码值；未命中返回 null。构造完成后上下文只读。
     */
    public <K> K getKeyByValue(TransResolver<?, ?> transResolver, Object translation) {
        return lookup(reverse, transResolver, translation);
    }

    @SuppressWarnings("unchecked")
    private <R> R lookup(Map<TransResolver<?, ?>, Map<Object, Object>> table,
                         TransResolver<?, ?> transResolver, Object key) {
        final Map<Object, Object> slot = table.get(transResolver);
        return slot == null ? null : (R) slot.get(key);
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

    /**
     * 丢弃正/反两张结果表的引用，使大结果集尽早可回收。只清外层映射（解析器 → 结果表），
     * 不遍历、不修改解析器返回的表，因此解析器自身持有的数据不受影响。
     * 调用后上下文不可再用，之后的取值不再有保证；幂等，重复关闭无副作用，不抛异常。
     */
    @Override
    public void close() {
        forward.clear();
        reverse.clear();
    }
}
