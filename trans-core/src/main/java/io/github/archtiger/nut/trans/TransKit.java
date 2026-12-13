package io.github.archtiger.nut.trans;

import io.github.archtiger.nut.trans.resolver.TransPlan;
import io.github.archtiger.nut.trans.resolver.TransTraversal;

import java.util.Objects;

/**
 * 翻译门面：唯一的执行入口，提供单对象执行与深度遍历。
 * <p>
 * 执行方向由声明端（TransMeta / TransBinding）指定；{@link #apply(Translatable)} 只翻译对象本身，
 * {@link #applyDeep(Object)} 按结构图遍历嵌套翻译对象后逐节点执行。计划与遍历均为包内实现。
 *
 * @author : LiXin
 * @date : 2026/12/11
 */
public final class TransKit {

    private static final ClassValue<TransPlan> PLANS = new ClassValue<>() {
        @Override
        @SuppressWarnings("unchecked")
        protected TransPlan computeValue(Class<?> type) {
            return TransPlan.of((Class<? extends Translatable>) type);
        }
    };

    private static final ClassValue<TransTraversal> TRAVERSALS = new ClassValue<>() {
        @Override
        protected TransTraversal computeValue(Class<?> type) {
            return TransTraversal.of(type);
        }
    };

    private TransKit() {
    }

    /**
     * 翻译对象：按类型命中缓存计划并执行。方向由声明端指定；首次执行后注册关闭。
     *
     * @param instance 待翻译对象，非 null
     * @throws NullPointerException      instance 为 null
     * @throws UnsupportedOperationException REVERSE 策略下 resolver 未实现反向解析
     */
    public static void apply(Translatable instance) {
        Objects.requireNonNull(instance, "instance must not be null");
        PLANS.get(instance.getClass()).apply(instance);
    }

    /**
     * 深度翻译：按翻译结构遍历根对象可达的翻译节点，逐节点执行该类型的计划。
     * <p>
     * 根对象不必实现 {@link Translatable}；非 Translatable 节点只作为遍历中间层。
     * 同一实例只处理一次，容器逐层解包。遍历计划在首次调用时按根类型构建并缓存，
     * 首次调用后注册关闭。
     *
     * @param root 遍历起点，非 null
     * @throws NullPointerException          root 为 null
     * @throws IllegalStateException         边字段不可读或节点计划非法
     * @throws UnsupportedOperationException REVERSE 策略下 resolver 未实现反向解析
     */
    public static void applyDeep(Object root) {
        Objects.requireNonNull(root, "root must not be null");
        TRAVERSALS.get(root.getClass()).apply(root);
    }
}
