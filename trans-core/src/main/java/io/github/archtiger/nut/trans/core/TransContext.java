package io.github.archtiger.nut.trans.core;

import io.github.archtiger.nut.trans.core.resolver.TransResolver;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/**
 * 翻译任务的执行上下文：按解析器分组的正/反两张解析结果表，构造后只读。
 * <p>
 * 构造时把收集阶段产出的正/反键按解析器分组，每个解析器各调用一次
 * {@link TransResolver#resolveAll(Collection)} 与 {@link TransResolver#reverseResolveAll(Collection)}，
 * 结果留在同一张表里：正向为「码值 → 译文」，反向为「译文 → 码值」。返回后即密封，一端生产（构造）、
 * 一端消费（回填），回填阶段不再触碰解析器。命名空间即解析器实例，按身份区分。
 * 由 {@code TransKit} 每次调用时创建，并作为 try-with-resources 资源随任务结束关闭；非线程安全，任务内单线程使用。
 *
 * @author : LiXin
 * @date : 2026/12/19
 */
public final class TransContext implements AutoCloseable {

    private final String contextId;
    private final Map<TransResolver<?, ?>, Map<Object, Object>> forward;
    private final Map<TransResolver<?, ?>, Map<Object, Object>> reverse;

    private TransContext(String contextId,
                         Map<TransResolver<?, ?>, Map<Object, Object>> forward,
                         Map<TransResolver<?, ?>, Map<Object, Object>> reverse) {
        this.contextId = contextId;
        this.forward = forward;
        this.reverse = reverse;
    }

    /**
     * 由已解析的正/反结果表创建上下文，本方法不再触发解析、也不拷贝入参：
     * forward 为「解析器 → 码值 → 译文」，reverse 为「解析器 → 译文 → 码值」。
     * 命名空间即解析器实例，按身份区分（入参需为身份语义的 Map）；表内键按 equals 区分。
     *
     * @param forward 正向解析结果表：解析器 → 码值 → 译文
     * @param reverse 反向解析结果表：解析器 → 译文 → 码值
     */
    public static TransContext of(Map<TransResolver<?, ?>, Map<Object, Object>> forward,
                                  Map<TransResolver<?, ?>, Map<Object, Object>> reverse) {
        return new TransContext(
                UUID.randomUUID().toString(),
                forward,
                reverse
        );
    }

    public String contextId() {
        return contextId;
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
     * 清空正/反两张解析结果表，使大结果集尽早可回收。调用后上下文不可再用，之后的取值不再有保证；
     * 幂等，重复关闭无副作用，不抛异常。
     */
    @Override
    public void close() {
        forward.clear();
        reverse.clear();
    }
}
