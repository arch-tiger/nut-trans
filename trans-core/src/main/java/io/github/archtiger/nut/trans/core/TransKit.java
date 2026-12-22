package io.github.archtiger.nut.trans.core;

import io.github.archtiger.nut.trans.base.TransResolver;
import io.github.archtiger.nut.trans.base.Translatable;
import io.github.archtiger.nut.trans.core.internal.Context;
import io.github.archtiger.nut.trans.core.internal.Executor;
import io.github.archtiger.nut.trans.core.internal.ObjectWalker;

import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 翻译门面：暴露 {@link #apply(Translatable)}、{@link #applyAll(Collection)}、{@link #applyDeep(Object)} 三个入口，
 * 在一次任务内创建上下文并向下传递，自身不持有缓存、不执行字段读写。
 * <p>
 * 执行方向由声明端（TransDeclaration / TransBinding）指定。三个入口都先把待翻译对象按解析器分组，
 * 再走同一条链：按组聚键 → 创建上下文（按方向批量解析并锁定结果）→ 按组回填。
 * {@link #applyDeep(Object)} 先由 {@link ObjectWalker} 发现对象图，再由本类按声明分组；
 * 其余入口直接按实例的声明分组。单对象入口包装为单元素集合后走批量路径。
 * 批量入口命名为 {@link #applyAll(Collection)} 而非重载，
 * 因为同时实现 {@link Translatable} 与 {@code List<? extends Translatable>} 的类型会让两个重载无法区分。
 *
 * @author : LiXin
 * @date : 2026-12-11
 */
public final class TransKit {

    private TransKit() {
    }

    /**
     * 深度翻译：先遍历对象图收集可翻译对象，再按解析器分组并走统一执行链；
     * 根对象不必实现 {@link Translatable}，null 时零动作。
     *
     * @param root 遍历起点，可为包装对象，null 时零动作
     * @throws IllegalStateException         实例字段不可读或声明非法
     * @throws UnsupportedOperationException REVERSE 策略下 resolver 未实现反向解析
     */
    public static void applyDeep(Object root) {
        if (root == null) {
            return;
        }
        execute(group(ObjectWalker.apply(root)));
    }

    /**
     * 翻译当前对象，不解包容器，也不遍历嵌套字段；null 时零动作。
     * 包装为单元素集合后委托 {@link #applyAll(Collection)}，与批量路径共用同一执行流程。
     *
     * @param instance 待翻译对象，null 时零动作
     * @throws IllegalStateException         字段不可读、不可写或声明非法
     * @throws UnsupportedOperationException REVERSE 策略下 resolver 未实现反向解析
     */
    public static void apply(Translatable instance) {
        if (instance == null) {
            return;
        }
        applyAll(Collections.singletonList(instance));
    }

    /**
     * 批量翻译集合中的对象，一次任务共享一个执行上下文；集合或元素为 null 时零动作。
     * 先按实例声明把所有对象归到各解析器，再聚键、批量解析、回填；
     * 不解包元素内部字段，也不收集嵌套对象；同一元素重复出现会重复分组与回填。
     *
     * @param instances 待翻译对象列表，null 时零动作
     * @throws IllegalStateException         字段不可读、不可写或声明非法
     * @throws UnsupportedOperationException REVERSE 策略下 resolver 未实现反向解析
     */
    public static void applyAll(Collection<? extends Translatable> instances) {
        if (instances == null || instances.isEmpty()) {
            return;
        }
        final Map<TransResolver<?, ?>, List<Translatable>> groups = group(instances);
        execute(groups);
    }

    /**
     * 按每个实例声明涉及的解析器分组；null 元素跳过。无声明的实例不进任何分组。
     */
    private static Map<TransResolver<?, ?>, List<Translatable>> group(
            Collection<? extends Translatable> instances) {
        final Map<TransResolver<?, ?>, List<Translatable>> groups = new IdentityHashMap<>(2);
        for (Translatable instance : instances) {
            if (instance != null) {
                Executor.group(groups, instance);
            }
        }
        return groups;
    }

    /**
     * 统一执行链：先按解析器分组聚键，再批量解析建上下文，最后按组回填。
     * 全程没有待解析键时不创建上下文、不回填。
     */
    private static void execute(Map<TransResolver<?, ?>, List<Translatable>> groups) {
        if (groups.isEmpty()) {
            return;
        }
        final Map<TransResolver<?, ?>, Set<Object>> codes = new IdentityHashMap<>(groups.size());
        final Map<TransResolver<?, ?>, Set<Object>> values = new IdentityHashMap<>(groups.size());
        groups.forEach((resolver, instances) -> {
            for (Translatable instance : instances) {
                Executor.get(instance.getClass()).collect(instance, resolver, codes, values);
            }
        });

        final Context context = createContext(codes, values);
        if (context == null) {
            return;
        }
        try (context) {
            groups.forEach((resolver, instances) -> {
                for (Translatable instance : instances) {
                    Executor.get(instance.getClass()).apply(instance, resolver, context);
                }
            });
        }
    }

    /**
     * 为一次批量任务创建上下文：按方向对每个 resolver 各做一次批量解析，正/反结果建表后交给
     * {@link Context}；上下文返回后即只读。
     *
     * @return 上下文；全程没有收集到任何待解析键时返回 null，调用方直接结束（无键可解析，回填必然全部跳过）
     * @throws UnsupportedOperationException REVERSE 策略下 resolver 未实现反向解析
     */
    private static Context createContext(Map<TransResolver<?, ?>, Set<Object>> codes,
                                              Map<TransResolver<?, ?>, Set<Object>> values) {
        if (codes.isEmpty() && values.isEmpty()) {
            return null;
        }

        final Map<TransResolver<?, ?>, Map<Object, Object>> forward = new IdentityHashMap<>(codes.size());
        final Map<TransResolver<?, ?>, Map<Object, Object>> reverse = new IdentityHashMap<>(values.size());
        codes.forEach((resolver, keys)
                -> forward.put(resolver, resolve(resolver, keys, true)));
        values.forEach((resolver, keys)
                -> reverse.put(resolver, resolve(resolver, keys, false)));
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
     * 按方向对一个 resolver 的待解析键做一次批量解析：正向「码值 → 译文」，反向「译文 → 码值」；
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
}
