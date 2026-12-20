package io.github.archtiger.nut.trans.core;

import io.github.archtiger.nut.trans.core.internal.TransContext;
import io.github.archtiger.nut.trans.core.internal.TransExecutor;
import io.github.archtiger.nut.trans.core.internal.TransObjectWalker;
import io.github.archtiger.nut.trans.base.TransBinding;
import io.github.archtiger.nut.trans.base.TransResolver;
import io.github.archtiger.nut.trans.base.Translatable;

import java.util.*;

/**
 * 翻译门面：暴露 {@link #apply(Translatable)}、{@link #applyAll(List)}、{@link #applyDeep(Object)} 三个入口，
 * 在一次任务内创建上下文并向下传递，自身不持有缓存、不执行字段读写。
 * <p>
 * 执行方向由声明端（TransMeta / TransBinding）指定。单对象入口包装为单元素列表后统一走批量路径；
 * 批量路径依次做三件事：按同类连续段聚键 → 创建上下文（按方向批量解析并锁定结果）→ 按段回填。
 * {@link #applyDeep(Object)} 先由 {@link TransObjectWalker} 收集对象图，再走同一条批量路径。
 * 批量入口命名为 {@link #applyAll(List)} 而非重载，
 * 因为同时实现 {@link Translatable} 与 {@code List<? extends Translatable>} 的类型会让两个重载无法区分。
 *
 * @author : LiXin
 * @date : 2026-12-11
 */
public final class TransKit {

    private TransKit() {
    }

    /**
     * 深度翻译：先收集对象图中全部 Translatable 对象（同一实例只收一次），再按收集顺序批量翻译；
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
        applyAll(TransObjectWalker.apply(root));
    }

    /**
     * 翻译当前对象，不解包容器，也不遍历嵌套字段；null 时零动作。
     * 包装为单元素列表后委托 {@link #applyAll(List)}，与批量路径共用同一执行流程。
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
     * 批量翻译列表中的对象，一次任务共享一个执行上下文；列表或元素为 null 时零动作。
     * 先聚合待解析键（正向码值、反向译文），按方向批量解析后创建上下文并锁定结果，最后回填；
     * 不解包元素内部字段，也不收集嵌套对象；元素按列表顺序处理，同一元素出现多次会重复收集与回填。
     *
     * @param instances 待翻译对象列表，null 时零动作
     * @throws IllegalStateException         字段不可读、不可写或声明非法
     * @throws UnsupportedOperationException REVERSE 策略下 resolver 未实现反向解析
     */
    public static void applyAll(Collection<? extends Translatable> instances) {
        if (instances == null || instances.isEmpty()) {
            return;
        }
        final Map<TransResolver<?, ?>, Set<Object>> codes = new IdentityHashMap<>(2);
        final Map<TransResolver<?, ?>, Set<Object>> values = new IdentityHashMap<>(2);
        collect(instances, codes, values);

        final TransContext context = createContext(codes, values);
        if (context == null) {
            return;
        }
        try (context) {
            backfill(instances, context);
        }
    }

    /**
     * 逐段聚键：把集合切成同类连续非空对象段，每段由执行器按动作主序并入两组聚合表。
     * 切段只取下标、不复制元素：随机访问列表直接切片，其余集合先转 {@code ArrayList} 一次；null 作段边界跳过。
     */
    private static void collect(Collection<? extends Translatable> instances,
                                Map<TransResolver<?, ?>, Set<Object>> forward,
                                Map<TransResolver<?, ?>, Set<Object>> reverse) {
        if (instances.size() == 1) {
            for (Translatable instance : instances) {
                if (instance != null) {
                    TransExecutor.collectKeys(instance, forward, reverse);
                }
            }
            return;
        }
        final List<? extends Translatable> list = asList(instances);
        final int size = list.size();
        int start = 0;
        while (start < size) {
            final Translatable first = list.get(start);
            if (first == null) {
                start++;
                continue;
            }
            final Class<? extends Translatable> type = first.getClass();
            int end = start + 1;
            while (end < size) {
                final Translatable next = list.get(end);
                if (next == null || next.getClass() != type) {
                    break;
                }
                end++;
            }
            TransExecutor.get(type).collectSegment(list, start, end, forward, reverse);
            start = end;
        }
    }

    /**
     * 逐段回填：上下文已解析完成，只按段查表写字段。
     */
    private static void backfill(Collection<? extends Translatable> instances, TransContext context) {
        if (instances.size() == 1) {
            for (Translatable instance : instances) {
                if (instance != null) {
                    TransExecutor.get(instance.getClass()).apply(instance, context);
                }
            }
            return;
        }
        final List<? extends Translatable> list = asList(instances);
        final int size = list.size();
        int start = 0;
        while (start < size) {
            final Translatable first = list.get(start);
            if (first == null) {
                start++;
                continue;
            }
            final Class<? extends Translatable> type = first.getClass();
            int end = start + 1;
            while (end < size) {
                final Translatable next = list.get(end);
                if (next == null || next.getClass() != type) {
                    break;
                }
                end++;
            }
            TransExecutor.get(type).applySegment(list, start, end, context);
            start = end;
        }
    }

    /**
     * 随机访问列表直接切片，其余集合复制成 {@code ArrayList} 以支持下标与区间。
     */
    private static List<? extends Translatable> asList(Collection<? extends Translatable> instances) {
        if (instances instanceof RandomAccess) {
            return (List<? extends Translatable>) instances;
        }
        return new ArrayList<>(instances);
    }

    /**
     * 为一次批量任务创建上下文：按方向对每个 resolver 各做一次批量解析，正/反结果建表后交给
     * {@link TransContext}；上下文返回后即只读。
     *
     * @return 上下文；全程没有收集到任何待解析键时返回 null，调用方直接结束（无键可解析，回填必然全部跳过）
     * @throws UnsupportedOperationException REVERSE 策略下 resolver 未实现反向解析
     */
    private static TransContext createContext(Map<TransResolver<?, ?>, Set<Object>> codes,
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
            if (table == reverse.get(resolver) && !table.isEmpty()) {
                throw new IllegalStateException("Resolver " + resolver.getClass().getName()
                        + " returns the same Map for resolveAll and reverseResolveAll");
            }
        });

        return TransContext.of(forward, reverse);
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
        return resolved == null ? Map.of() : resolved;
    }
}
