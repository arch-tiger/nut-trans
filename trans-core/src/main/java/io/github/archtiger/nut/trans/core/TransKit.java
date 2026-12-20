package io.github.archtiger.nut.trans.core;

import io.github.archtiger.nut.trans.core.internal.TransContext;
import io.github.archtiger.nut.trans.core.internal.TransExecutor;
import io.github.archtiger.nut.trans.core.internal.TransObjectWalker;

import java.util.*;
import java.util.function.Consumer;

/**
 * 翻译门面：唯一的执行入口，只做判空、建上下文与编排，不持有缓存。
 * <p>
 * 执行方向由声明端（TransMeta / TransBinding）指定。单对象入口包装为单元素集合后统一走批量路径；
 * 批量路径分三步：执行器逐对象收集待解析键并按 resolver 合并 → 按方向批量解析建表 → 执行器消费上下文回填字段。
 * {@link #applyDeep(Object)} 在遍历对象图的同一次递归里把发现的对象交给收集器聚键，收集结束即可进入解析与回填。
 * 批量入口命名为 {@link #applyAll(Collection)} 而非重载，
 * 因为同时实现 {@link Translatable} 与 {@code Collection<? extends Translatable>} 的类型会让两个重载无法区分。
 *
 * @author : LiXin
 * @date : 2026-12-11
 */
public final class TransKit {

    private TransKit() {
    }

    /**
     * 深度翻译：先收集对象图中全部 Translatable 对象（同一实例只收一次），收集时逐个登记待解析键，
     * 再按收集顺序批量翻译；根对象不必实现 {@link Translatable}，null 时零动作。
     *
     * @param root 遍历起点，可为包装对象，null 时零动作
     * @throws IllegalStateException         实例字段不可读或声明非法
     * @throws UnsupportedOperationException REVERSE 策略下 resolver 未实现反向解析
     */
    public static void applyDeep(Object root) {
        if (root == null) {
            return;
        }
        final KeyCollector collector = new KeyCollector();
        final List<Translatable> found = TransObjectWalker.instance().apply(root, collector);
        run(found, collector.codes, collector.values);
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
     * 先收集全部待解析键（正向码值、反向译文），按方向批量解析后创建上下文并锁定结果，最后逐个回填；
     * 不解包元素内部字段，也不收集嵌套对象；元素按集合迭代顺序处理，同一元素出现多次会重复收集与回填。
     *
     * @param instances 待翻译对象集合，null 时零动作
     * @throws IllegalStateException         字段不可读、不可写或声明非法
     * @throws UnsupportedOperationException REVERSE 策略下 resolver 未实现反向解析
     */
    public static void applyAll(Collection<? extends Translatable> instances) {
        if (instances == null || instances.isEmpty()) {
            return;
        }
        final Map<TransResolver<?, ?>, Set<Object>> codes = new IdentityHashMap<>(2);
        final Map<TransResolver<?, ?>, Set<Object>> values = new IdentityHashMap<>(2);
        Class<?> lastType = null;
        TransExecutor lastExecutor = null;
        for (Translatable instance : instances) {
            if (instance == null) {
                continue;
            }
            final Class<? extends Translatable> type = instance.getClass();
            // 连续同类对象复用执行器，避免逐个查 ClassValue
            if (type != lastType) {
                lastType = type;
                lastExecutor = TransExecutor.get(type);
            }
            lastExecutor.collectKeys(instance, codes, values);
        }
        run(instances, codes, values);
    }

    /**
     * 收集完待解析键后的收口：解析建上下文，再按收集顺序逐对象回填。
     *
     * @param instances 待回填对象，按迭代顺序执行
     */
    private static void run(Collection<? extends Translatable> instances,
                            Map<TransResolver<?, ?>, Set<Object>> codes,
                            Map<TransResolver<?, ?>, Set<Object>> values) {
        final TransContext context = createContext(codes, values);
        if (context == null) {
            return;
        }
        try (context) {
            Class<?> lastType = null;
            TransExecutor lastExecutor = null;
            for (Translatable instance : instances) {
                if (instance == null) {
                    continue;
                }
                final Class<? extends Translatable> type = instance.getClass();
                if (type != lastType) {
                    lastType = type;
                    lastExecutor = TransExecutor.get(type);
                }
                lastExecutor.apply(instance, context);
            }
        }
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

    /**
     * 一次任务的正/反聚合表：逐对象把待解析键并入，连续同类复用执行器。
     * 遍历期直接回调本类，省掉对收集列表的二次遍历。
     */
    private static final class KeyCollector implements Consumer<Translatable> {

        private final Map<TransResolver<?, ?>, Set<Object>> codes = new IdentityHashMap<>(2);
        private final Map<TransResolver<?, ?>, Set<Object>> values = new IdentityHashMap<>(2);
        private Class<?> lastType;
        private TransExecutor lastExecutor;

        @Override
        public void accept(Translatable translatable) {
            final Class<? extends Translatable> type = translatable.getClass();
            if (type != lastType) {
                lastType = type;
                lastExecutor = TransExecutor.get(type);
            }
            lastExecutor.collectKeys(translatable, codes, values);
        }
    }
}
