package io.github.archtiger.nut.trans.core;

import io.github.archtiger.nut.trans.core.executor.TransExecutor;
import io.github.archtiger.nut.trans.core.resolver.TransResolver;
import io.github.archtiger.nut.trans.core.walker.TransObjectWalker;

import java.util.Collection;
import java.util.Collections;
import java.util.Set;

/**
 * 翻译门面：唯一的执行入口，只做判空、建上下文与编排，不持有缓存。
 * <p>
 * 执行方向由声明端（TransMeta / TransBinding）指定。单对象入口包装为单元素集合后统一走批量路径；
 * 批量路径分三阶段：执行器收集码值 → 门面批量预取锁定结果 → 执行器消费上下文回填字段。
 * {@link #applyDeep(Object)} 先收集对象图再批量执行。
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
        apply(TransObjectWalker.INSTANCE.apply(root));
    }

    /**
     * 翻译当前对象，不解包容器，也不遍历嵌套字段；null 时零动作。
     * 包装为单元素集合后委托 {@link #apply(Collection)}，与批量路径共用同一执行流程。
     *
     * @param instance 待翻译对象，null 时零动作
     * @throws IllegalStateException         字段不可读、不可写或声明非法
     * @throws UnsupportedOperationException REVERSE 策略下 resolver 未实现反向解析
     */
    public static void apply(Translatable instance) {
        if (instance == null) {
            return;
        }
        apply(Collections.singletonList(instance));
    }

    /**
     * 批量翻译集合中的对象，一次任务共享一个执行上下文；集合或元素为 null 时零动作。
     * 先收集全部 FORWARD 码值，再按解析器批量预取并锁定结果，最后逐个回填；
     * 不解包元素内部字段，也不收集嵌套对象；元素按集合迭代顺序处理，同一元素出现多次会重复收集与回填。
     *
     * @param instances 待翻译对象集合，null 时零动作
     * @throws IllegalStateException         字段不可读、不可写或声明非法
     * @throws UnsupportedOperationException REVERSE 策略下 resolver 未实现反向解析
     */
    public static void apply(Collection<Translatable> instances) {
        if (instances == null || instances.isEmpty()) {
            return;
        }
        final TransContext context = TransContext.of();
        try {
            context.load(TransExecutor.collect(instances));
            prefetch(context);
            for (Translatable instance : instances) {
                if (instance == null) {
                    continue;
                }
                TransExecutor.get(instance.getClass()).apply(instance, context);
            }
        } finally {
            context.release();
        }
    }

    /**
     * 预取阶段：上下文每个命名空间对应一个解析器，按该命名空间下登记的全部码值批量解析一次，
     * 结果作为任务快照写回上下文；解析器抛异常时无任何字段被写入。
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void prefetch(TransContext context) {
        for (Object namespace : context.namespaces()) {
            final Set<Object> keys = context.keysOf(namespace);
            if (keys.isEmpty()) {
                continue;
            }
            final TransResolver resolver = (TransResolver) namespace;
            context.putAll(namespace, resolver.resolveAll(keys));
        }
    }

}
