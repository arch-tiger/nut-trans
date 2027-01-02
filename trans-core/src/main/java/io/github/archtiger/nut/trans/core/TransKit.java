package io.github.archtiger.nut.trans.core;

import io.github.archtiger.nut.trans.base.Translatable;
import io.github.archtiger.nut.trans.core.internal.TranslationTask;
import io.github.archtiger.nut.trans.core.internal.walk.ObjectWalker;

import java.util.Collection;
import java.util.Collections;

/**
 * 翻译门面：暴露 {@link #apply(Translatable)}、{@link #applyAll(Collection)}、{@link #applyDeep(Object)} 三个入口，
 * 判空后交给一次 {@link TranslationTask} 执行，自身不持有缓存与任务状态。
 * <p>
 * 执行方向由声明端（TransDeclaration / TransBind）指定。{@link #applyDeep(Object)} 先由
 * {@link ObjectWalker} 发现对象图，再与其余入口共用同一任务流程：按解析器分组 → 聚键 →
 * 批量解析建上下文 → 回填。单对象入口包装为单元素集合后走批量路径。
 * 批量入口命名为 {@link #applyAll(Collection)} 而非重载，
 * 因为同时实现 {@link Translatable} 与 {@code List<? extends Translatable>} 的类型会让两个重载无法区分。
 *
 * @author : LiXin
 * @since : 2026-12-11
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
     * @throws UnsupportedOperationException 反向（reverse = true）下 resolver 未实现反向解析
     */
    public static void applyDeep(Object root) {
        if (root == null) {
            return;
        }
        new TranslationTask(ObjectWalker.apply(root)).run();
    }

    /**
     * 翻译当前对象，不解包容器，也不遍历嵌套字段；null 时零动作。
     * 包装为单元素集合后委托 {@link #applyAll(Collection)}，与批量路径共用同一执行流程。
     *
     * @param instance 待翻译对象，null 时零动作
     * @throws IllegalStateException         字段不可读、不可写或声明非法
     * @throws UnsupportedOperationException 反向（reverse = true）下 resolver 未实现反向解析
     */
    public static void apply(Translatable instance) {
        if (instance == null) {
            return;
        }
        applyAll(Collections.singletonList(instance));
    }

    /**
     * 批量翻译集合中的对象，一次任务共享一个执行上下文；集合为 null 时零动作，元素为 null 时跳过该元素。
     * 不解包元素内部字段，也不收集嵌套对象；同一元素重复出现会重复分组与回填。
     *
     * @param instances 待翻译对象列表，null 时零动作
     * @throws IllegalStateException         字段不可读、不可写或声明非法
     * @throws UnsupportedOperationException 反向（reverse = true）下 resolver 未实现反向解析
     */
    public static void applyAll(Collection<? extends Translatable> instances) {
        if (instances == null || instances.isEmpty()) {
            return;
        }
        new TranslationTask(instances).run();
    }
}
