package io.github.archtiger.nut.trans.spring.autoconfigure;

import io.github.archtiger.nut.trans.core.TransTraversal;
import org.springframework.beans.factory.SmartInitializingSingleton;

/**
 * 可钻类型配置登记器：容器单例就绪后，把 {@link TransTraversalProperties} 中的
 * 类型与基础包名转发给 {@link TransTraversal}，装配期单线程完成。
 *
 * @since : 2026/12/23
 */
public class TransTraversalRegistrar implements SmartInitializingSingleton {

    private final TransTraversalProperties properties;

    public TransTraversalRegistrar(TransTraversalProperties properties) {
        this.properties = properties;
    }

    /**
     * 容器单例全部就绪后回调：逐项登记可钻类型与基础包名。
     */
    @Override
    public void afterSingletonsInstantiated() {
        if (properties.getTypes() != null) {
            for (Class<?> type : properties.getTypes()) {
                TransTraversal.register(type);
            }
        }
        if (properties.getPackages() != null) {
            for (String prefix : properties.getPackages()) {
                TransTraversal.registerPackage(prefix);
            }
        }
    }
}
