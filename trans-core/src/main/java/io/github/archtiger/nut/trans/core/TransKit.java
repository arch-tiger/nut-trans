package io.github.archtiger.nut.trans.core;

import io.github.archtiger.nut.trans.core.executor.TransExecutor;
import io.github.archtiger.nut.trans.core.walker.TransObjectWalker;

/**
 * 翻译门面：唯一的执行入口，只做判空与转发，不持有缓存。
 * <p>
 * 执行方向由声明端（TransMeta / TransBinding）指定；{@link #apply(Translatable)} 直接执行当前对象，
 * {@link #applyDeep(Object)} 委托 {@link TransObjectWalker} 遍历对象图并逐节点执行。
 *
 * @author : LiXin
 * @date : 2026-12-11
 */
public final class TransKit {

    private TransKit() {
    }

    /**
     * 翻译当前对象，不解包容器，也不遍历嵌套字段；null 时零动作。
     *
     * @param instance 待翻译对象，null 时零动作
     * @throws IllegalStateException         字段不可读、不可写或声明非法
     * @throws UnsupportedOperationException REVERSE 策略下 resolver 未实现反向解析
     */
    public static void apply(Translatable instance) {
        if (instance == null) {
            return;
        }
        TransExecutor.get(instance.getClass()).apply(instance);
    }

    /**
     * 深度翻译：发现并翻译对象图中全部 Translatable 对象，同一实例只翻译一次；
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
        TransObjectWalker.INSTANCE.apply(root);
    }
}
