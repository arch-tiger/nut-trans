package io.github.archtiger.nut.trans.core.internal.task;

import io.github.archtiger.nut.trans.base.TransResolver;
import io.github.archtiger.nut.trans.base.Translatable;
import io.github.archtiger.nut.trans.core.internal.plan.Action;
import io.github.archtiger.nut.trans.core.internal.plan.ActionCompiler;
import io.github.archtiger.nut.trans.core.internal.plan.Executor;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 一次翻译任务：按解析器分组待翻译对象，聚键、批量解析、生产上下文并驱动回填。
 * <p>
 * 任务内持有分组、聚合表与上下文，每批新建一次；缓存与执行计划归 {@link Executor}，
 * 对象发现归 {@link ObjectWalker}，本类只做编排。解析器分组、方向都由执行器构建期编码，
 * 本类按分组把聚键集合与结果表交给 {@link Action} 消费，自身只负责生产上下文与调度。
 * 聚合表在收集后、回填前解析，全程没有待解析键时不创建上下文、不回填。
 */
public final class TranslationTask {

    private final Collection<? extends Translatable> instances;
    private final Map<TransResolver<?, ?>, Set<Object>> codes = new IdentityHashMap<>(2);
    private final Map<TransResolver<?, ?>, Set<Object>> values = new IdentityHashMap<>(2);

    public TranslationTask(Collection<? extends Translatable> instances) {
        this.instances = instances;
    }

    /**
     * 执行本任务：分组 → 聚键 → 创建上下文 → 回填。
     */
    public void run() {
        final Map<TransResolver<?, ?>, List<TaskEntry>> groups = group();
        if (groups.isEmpty()) {
            return;
        }
        collect(groups);
        final Context context = createContext();
        if (context == null) {
            return;
        }
        backfill(groups, context);
    }

    /**
     * 按实例声明涉及的解析器分组，复用执行器构建好的动作表；
     * null 元素跳过，无声明的实例不进任何分组。
     */
    private Map<TransResolver<?, ?>, List<TaskEntry>> group() {
        final Map<TransResolver<?, ?>, List<TaskEntry>> groups = new IdentityHashMap<>(2);
        for (Translatable instance : instances) {
            if (instance == null) {
                continue;
            }
            final Executor executor = Executor.get(instance.getClass());
            for (TransResolver<?, ?> resolver : executor.resolvers()) {
                groups.computeIfAbsent(resolver, key -> new ArrayList<>(4))
                        .add(new TaskEntry(instance, executor.actionsOf(resolver)));
            }
        }
        return groups;
    }

    /**
     * 对每个解析器组取正/反聚合集合：正向动作读码值并入 codes，反向动作读译文并入 values。
     * 空集合留在表里，创建上下文时跳过。
     */
    private void collect(Map<TransResolver<?, ?>, List<TaskEntry>> groups) {
        groups.forEach((resolver, entries) -> {
            final Set<Object> codeKeys = codes.computeIfAbsent(resolver, key -> new HashSet<>(4));
            final Set<Object> valueKeys = values.computeIfAbsent(resolver, key -> new HashSet<>(4));
            for (TaskEntry entry : entries) {
                for (Action action : entry.actions().forward()) {
                    action.collectKeys(entry.instance(), codeKeys);
                }
                for (Action action : entry.actions().reverse()) {
                    action.collectKeys(entry.instance(), valueKeys);
                }
            }
        });
    }

    private void backfill(Map<TransResolver<?, ?>, List<TaskEntry>> groups, Context context) {
        groups.forEach((resolver, entries) -> {
            final Map<Object, Object> forwardTable = context.forwardTable(resolver);
            final Map<Object, Object> reverseTable = context.reverseTable(resolver);
            for (TaskEntry entry : entries) {
                for (Action action : entry.actions().forward()) {
                    action.apply(entry.instance(), forwardTable);
                }
                for (Action action : entry.actions().reverse()) {
                    action.apply(entry.instance(), reverseTable);
                }
            }
        });
    }

    /**
     * 生产上下文：按方向对每个非空键集合各做一次批量解析，结果建表后交给 {@link Context}；
     * 全程没有待解析键时返回 null。
     */
    private Context createContext() {
        final Map<TransResolver<?, ?>, Map<Object, Object>> forward = new IdentityHashMap<>(codes.size());
        final Map<TransResolver<?, ?>, Map<Object, Object>> reverse = new IdentityHashMap<>(values.size());
        codes.forEach((resolver, keys) -> {
            if (!keys.isEmpty()) {
                forward.put(resolver, resolve(resolver, keys, true));
            }
        });
        values.forEach((resolver, keys) -> {
            if (!keys.isEmpty()) {
                reverse.put(resolver, resolve(resolver, keys, false));
            }
        });
        if (forward.isEmpty() && reverse.isEmpty()) {
            return null;
        }
        forward.forEach((resolver, table) -> {
            final Map<Object, Object> revTable = reverse.get(resolver);
            // identity 检查只在两边都非空时才有意义：resolver 共用同一个 Map 实例才是 bug；
            // 两边都返回 null → 用 Collections.emptyMap() 替换后两边都是单例，但那只是没解析到结果，不是 bug。
            if (!table.isEmpty() && revTable != null && !revTable.isEmpty() && table == revTable) {
                throw new IllegalStateException("Resolver " + resolver.getClass().getName()
                        + " returns the same Map for resolveAll and reverseResolveAll");
            }
        });
        return Context.of(forward, reverse);
    }

    /**
     * 按方向对一个解析器的待解析键做一次批量解析：正向「码值 → 译文」，反向「译文 → 码值」；
     * 解析结果为 null 时视为空表。
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Map<Object, Object> resolve(TransResolver<?, ?> resolver,
                                               Set<Object> keys,
                                               boolean forwardDirection) {
        final Map resolved = forwardDirection
                ? ((TransResolver) resolver).resolveAll(keys)
                : ((TransResolver) resolver).reverseResolveAll(keys);
        return resolved == null ? Collections.emptyMap() : resolved;
    }

    private record TaskEntry(Translatable instance, ActionCompiler.ResolverActions actions) {
    }
}
