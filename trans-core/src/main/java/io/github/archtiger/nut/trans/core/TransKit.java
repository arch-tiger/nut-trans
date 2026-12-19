package io.github.archtiger.nut.trans.core;

import io.github.archtiger.nut.trans.core.executor.TransExecutor;
import io.github.archtiger.nut.trans.core.walker.TransObjectWalker;

import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

/**
 * 翻译门面：唯一的执行入口，只做判空、建上下文与编排，不持有缓存。
 * <p>
 * 执行方向由声明端（TransMeta / TransBinding）指定。单对象入口包装为单元素集合后统一走批量路径；
 * 批量路径分三步：执行器收集待解析键（正向码值、反向译文） → 上下文构造时按方向批量解析 → 执行器消费上下文回填字段。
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
        apply(TransObjectWalker.instance().apply(root));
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
     * 先收集全部待解析键（正向码值、反向译文），创建上下文时按方向批量解析并锁定结果，最后逐个回填；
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
        final Map<Object, Set<Object>> codes = new IdentityHashMap<>();
        final Map<Object, Set<Object>> values = new IdentityHashMap<>();
        TransExecutor.collect(instances, codes, values);
        try (TransContext context = TransContext.of(codes, values)) {
            for (Translatable instance : instances) {
                if (instance == null) {
                    continue;
                }
                TransExecutor.get(instance.getClass()).apply(instance, context);
            }
        }
    }

}
