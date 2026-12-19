package io.github.archtiger.nut.trans.core;

import io.github.archtiger.nut.trans.core.resolver.TransResolver;

import java.util.*;

/**
 * 翻译任务的执行上下文：命名空间键值缓存，并负责本次任务的批量解析。
 * <p>
 * 构造时按命名空间登记待解析键，每个命名空间对应一个 {@link TransResolver}，对其全部键批量解析一次后写入结果；
 * 返回后即密封：只读、只能按命名空间与键取值，不允许中途修改。一端生产（构造）、一端消费（回填），
 * 回填阶段不再触碰解析器。命名空间即解析器实例，按身份区分；键与值的具体含义由调用方决定。
 * 由 {@code TransKit} 每次调用时创建，并作为 try-with-resources 资源随任务结束关闭；非线程安全，任务内单线程使用。
 *
 * @author : LiXin
 * @date : 2026/12/19
 */
public final class TransContext implements AutoCloseable {

    private final String contextId;
    private final Map<Object, Set<Object>> pending = new IdentityHashMap<>();
    private final Map<Object, Map<Object, Object>> snapshots = new IdentityHashMap<>();

    private TransContext(String contextId) {
        this.contextId = Objects.requireNonNull(contextId, "contextId must not be null");
    }

    /**
     * 由收集阶段产出的码值创建上下文：装入待解析键后立即批量解析，返回时已持有本次任务的全部译文快照。
     * 命名空间按实例身份区分，键按 equals 区分；同一命名空间与键只保留一次，每个命名空间只解析一次。
     *
     * @throws NullPointerException data 为 null，或其中的 namespace、key 为 null
     */
    public static TransContext of(Map<Object, Set<Object>> data) {
        final TransContext context = new TransContext(UUID.randomUUID().toString());
        context.load(data);
        context.resolve();
        return context;
    }

    /**
     * 批量解析：每个命名空间对应一个解析器，按该命名空间下已登记的键调用一次 {@code resolveAll}，
     * 结果写入任务快照；任一次解析抛异常则构造失败，本次任务无任何字段被写入。
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private void resolve() {
        for (Object namespace : pending.keySet()) {
            final Set<Object> keys = keysOf(namespace);
            if (keys.isEmpty()) {
                continue;
            }
            final TransResolver resolver = (TransResolver) namespace;
            putAll(namespace, resolver.resolveAll(keys));
        }
    }

    public String contextId() {
        return contextId;
    }

    /**
     * 装载收集阶段产出的码值：把每个命名空间下的键并入待解析集合，同一命名空间与键只保留一次。
     * 命名空间按实例身份区分，键按 equals 区分；只由 {@link #of(Map)} 在构造时调用。
     *
     * @throws NullPointerException namespace 或 key 为 null
     */
    private void load(Map<Object, Set<Object>> data) {
        for (Map.Entry<Object, Set<Object>> entry : data.entrySet()) {
            final Object namespace = Objects.requireNonNull(entry.getKey(), "namespace must not be null");
            for (Object key : entry.getValue()) {
                Objects.requireNonNull(key, "key must not be null");
                pending.computeIfAbsent(namespace, ignored -> new java.util.LinkedHashSet<>()).add(key);
            }
        }
    }

    /**
     * 取某命名空间下已登记的键集合；未登记时返回空集合。只由 {@link #resolve()} 在构造时调用。
     */
    private Set<Object> keysOf(Object namespace) {
        final Set<Object> keys = pending.get(namespace);
        return keys == null ? Set.of() : keys;
    }

    /**
     * 把一个命名空间的批量解析结果写入任务快照；result 为 null 时按空结果处理。只由 {@link #resolve()} 在构造时调用。
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private void putAll(Object namespace, Map<?, ?> result) {
        Objects.requireNonNull(namespace, "namespace must not be null");
        snapshots.put(namespace, result == null ? Map.of() : new HashMap<>((Map) result));
    }

    /**
     * 按命名空间与键查任务快照；未命中返回 null。构造完成后上下文只读，本方法是唯一的取值入口。
     */
    @SuppressWarnings("unchecked")
    public <V> V get(Object namespace, Object key) {
        final Map<Object, Object> snapshot = snapshots.get(namespace);
        return snapshot == null ? null : (V) snapshot.get(key);
    }

    /**
     * 清空待解析键与任务快照，使大结果集尽早可回收。调用后上下文不可再用，之后的取值不再有保证；
     * 幂等，重复关闭无副作用，不抛异常。
     */
    @Override
    public void close() {
        pending.clear();
        snapshots.clear();
    }
}
