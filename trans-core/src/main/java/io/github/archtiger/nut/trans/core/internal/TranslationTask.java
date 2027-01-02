package io.github.archtiger.nut.trans.core.internal;

import io.github.archtiger.nut.trans.base.TransResolver;
import io.github.archtiger.nut.trans.base.Translatable;
import io.github.archtiger.nut.trans.core.internal.plan.Action;
import io.github.archtiger.nut.trans.core.internal.plan.Executor;
import io.github.archtiger.nut.trans.core.internal.plan.ResolverActions;
import io.github.archtiger.nut.trans.core.internal.walk.ObjectWalker;
import org.jetbrains.annotations.ApiStatus;

import java.util.*;

/**
 * 一次翻译任务：按解析器分组待翻译对象，聚键、批量解析、回填。
 * <p>
 * 任务内持有分组、聚合键集合与结果表，每批新建一次；缓存与执行计划归 {@link Executor}，
 * 对象发现归 {@link ObjectWalker}，本类只做编排。解析器分组、方向都由执行器构建期编码，
 * 本类按分组把聚键集合与结果表交给 {@link Action} 消费，自身只负责批量解析与调度。
 * 回填阶段重读输入字段查表写回，不缓存输入键；构建期已禁止读写交叉，重读值与聚键值一致。
 * 所有解析都在回填之前完成，解析结果为空时不建表、对应方向不回填。
 *
 * @since : 2026/12/22
 */
@ApiStatus.Internal
public final class TranslationTask {

    private static final int MAX_INITIAL_CAPACITY = 256;

    private final Collection<? extends Translatable> instances;

    /**
     * 分组条目：某实例在某解析器名下的动作集。
     */
    private record TaskEntry(Translatable instance, ResolverActions actions) {
    }

    /**
     * 解析器分组：持有该组的实例条目、聚键集合与正/反结果表，随任务结束回收。
     */
    private static final class Group {
        final TransResolver<?, ?> resolver;
        final List<TaskEntry> entries;
        Set<Object> codeKeys;
        Set<Object> valueKeys;
        Map<Object, Object> forwardTable;
        Map<Object, Object> reverseTable;

        Group(TransResolver<?, ?> resolver, int initialCapacity) {
            this.resolver = resolver;
            this.entries = new ArrayList<>(initialCapacity);
        }

        Set<Object> lazyInitCodeKeys() {
            return codeKeys = new HashSet<>(Math.min(entries.size(), MAX_INITIAL_CAPACITY));
        }

        Set<Object> lazyInitValueKeys() {
            return valueKeys = new HashSet<>(Math.min(entries.size(), MAX_INITIAL_CAPACITY));
        }
    }

    public TranslationTask(Collection<? extends Translatable> instances) {
        this.instances = instances;
    }

    /**
     * 执行本任务：分组 → 聚键 → 批量解析 → 回填。
     */
    public void run() {
        Collection<Group> groups = groupByResolver();
        if (groups.isEmpty()) {
            return;
        }
        collectKeys(groups);
        batchResolve(groups);
        backfill(groups);
    }

    /**
     * 步骤1：按实例声明涉及的解析器分组，复用执行器构建好的动作表；
     * null 元素跳过，无声明的实例不进任何分组。
     */
    private Collection<Group> groupByResolver() {
        Map<TransResolver<?, ?>, Group> groups = new IdentityHashMap<>(2);
        int initialCapacity = Math.min(instances.size(), MAX_INITIAL_CAPACITY);
        for (Translatable instance : instances) {
            if (instance == null) {
                continue;
            }
            Executor executor = Executor.get(instance.getClass());
            for (TransResolver<?, ?> resolver : executor.resolvers()) {
                Group group = groups.computeIfAbsent(resolver, k -> new Group(resolver, initialCapacity));
                group.entries.add(new TaskEntry(instance, executor.actionsOf(resolver)));
            }
        }
        return groups.values();
    }

    /**
     * 步骤2：对每个解析器组取正/反聚合集合；
     * 懒创建键集合：某方向首次有键时才建 HashSet，纯单向解析器不为空方向分配集合。
     */
    private void collectKeys(Collection<Group> groups) {
        for (Group group : groups) {
            Set<Object> codeKeys = null;
            Set<Object> valueKeys = null;
            for (TaskEntry entry : group.entries) {
                for (Action action : entry.actions.forward()) {
                    Object key = action.readKey(entry.instance);
                    if (key != null) {
                        if (codeKeys == null) {
                            codeKeys = group.lazyInitCodeKeys();
                        }
                        codeKeys.add(key);
                    }
                }
                for (Action action : entry.actions.reverse()) {
                    Object key = action.readKey(entry.instance);
                    if (key != null) {
                        if (valueKeys == null) {
                            valueKeys = group.lazyInitValueKeys();
                        }
                        valueKeys.add(key);
                    }
                }
            }
        }
    }

    /**
     * 步骤3：按方向对每个非空键集合各做一次批量解析，结果非空才建表；
     * 键集合解析后即释放，全部解析早于任何回填。
     */
    private void batchResolve(Collection<Group> groups) {
        for (Group group : groups) {
            if (group.codeKeys != null) {
                group.forwardTable = resolveKeys(group.resolver, group.codeKeys, true);
                group.codeKeys = null;
            }
            if (group.valueKeys != null) {
                group.reverseTable = resolveKeys(group.resolver, group.valueKeys, false);
                group.valueKeys = null;
            }
        }
    }

    /**
     * 步骤4：按解析器组逐实例回填，只处理有非空结果表的方向。
     */
    private void backfill(Collection<Group> groups) {
        for (Group group : groups) {
            final Map<Object, Object> forwardTable = group.forwardTable;
            final Map<Object, Object> reverseTable = group.reverseTable;
            if (forwardTable == null && reverseTable == null) {
                continue;
            }
            for (TaskEntry entry : group.entries) {
                if (forwardTable != null) {
                    for (Action action : entry.actions.forward()) {
                        action.apply(entry.instance, forwardTable);
                    }
                }
                if (reverseTable != null) {
                    for (Action action : entry.actions.reverse()) {
                        action.apply(entry.instance, reverseTable);
                    }
                }
            }
        }
    }

    /**
     * 单个解析器的一次批量解析：正向「码值 → 译文」，反向「译文 → 码值」；
     * 返回 null 违反解析器契约，直接抛 NPE；空表返回 null，回填阶段跳过该方向。
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Map<Object, Object> resolveKeys(TransResolver<?, ?> resolver,
                                                   Set<Object> keys,
                                                   boolean forwardDirection) {
        Map resolved = forwardDirection
                ? ((TransResolver) resolver).resolveAll(keys)
                : ((TransResolver) resolver).reverseResolveAll(keys);
        Objects.requireNonNull(resolved,
                (forwardDirection ? "resolveAll" : "reverseResolveAll") + " must not return null");
        return resolved.isEmpty() ? null : resolved;
    }
}
