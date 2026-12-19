package io.github.archtiger.nut.trans.core;

import io.github.archtiger.nut.trans.core.resolver.TransResolver;

import java.util.*;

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
    private final Map<Object, Map<Object, Object>> forward = new IdentityHashMap<>();
    private final Map<Object, Map<Object, Object>> reverse = new IdentityHashMap<>();

    private TransContext(String contextId) {
        this.contextId = Objects.requireNonNull(contextId, "contextId must not be null");
    }

    /**
     * 由收集阶段产出的正/反键创建上下文：分组后立即批量解析，返回时已持有本次任务的全部解析结果。
     * 命名空间按实例身份区分，键按 equals 区分；同一命名空间与键只保留一次，每个命名空间只解析一次。
     *
     * @param codes  正向待解析键：解析器 → 码值集合
     * @param values 反向待解析键：解析器 → 译文集合
     * @throws NullPointerException 入参或其中的 namespace、key 为 null
     */
    public static TransContext of(Map<Object, Set<Object>> codes, Map<Object, Set<Object>> values) {
        final TransContext context = new TransContext(UUID.randomUUID().toString());
        context.collect(codes, context.forward);
        context.collect(values, context.reverse);
        context.resolve(context.forward, true);
        context.resolve(context.reverse, false);
        return context;
    }

    public String contextId() {
        return contextId;
    }

    /**
     * 把待解析键放进解析结果表：同一命名空间与键只保留一次并保留顺序，值先占位为 null。
     */
    private void collect(Map<Object, Set<Object>> data, Map<Object, Map<Object, Object>> target) {
        for (Map.Entry<Object, Set<Object>> entry : data.entrySet()) {
            final Object namespace = Objects.requireNonNull(entry.getKey(), "namespace must not be null");
            final Map<Object, Object> slot = target.computeIfAbsent(namespace, ignored -> new LinkedHashMap<>());
            for (Object key : entry.getValue()) {
                slot.put(Objects.requireNonNull(key, "key must not be null"), null);
            }
        }
    }

    /**
     * 批量解析：每个命名空间对应一个解析器，按其全部键调用一次解析方法，结果写回同一张表；
     * 任一次解析抛异常则构造失败，本次任务无任何字段被写入。
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private void resolve(Map<Object, Map<Object, Object>> table, boolean forwardDirection) {
        for (Map.Entry<Object, Map<Object, Object>> entry : table.entrySet()) {
            final TransResolver resolver = (TransResolver) entry.getKey();
            final Map<Object, Object> slot = entry.getValue();
            final Map<Object, Object> resolved = forwardDirection
                    ? resolver.resolveAll(slot.keySet())
                    : resolver.reverseResolveAll(slot.keySet());
            slot.putAll(resolved == null ? Map.of() : resolved);
        }
    }

    /**
     * 正向取值：码值 → 译文；未命中返回 null。构造完成后上下文只读。
     */
    public <V> V get(Object namespace, Object key) {
        return lookup(forward, namespace, key);
    }

    /**
     * 反向取值：译文 → 码值；未命中返回 null。构造完成后上下文只读。
     */
    public <K> K getReverse(Object namespace, Object value) {
        return lookup(reverse, namespace, value);
    }

    @SuppressWarnings("unchecked")
    private <R> R lookup(Map<Object, Map<Object, Object>> table, Object namespace, Object key) {
        final Map<Object, Object> slot = table.get(namespace);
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
