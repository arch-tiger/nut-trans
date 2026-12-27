package io.github.archtiger.nut.trans.spring.autoconfigure;

import io.github.archtiger.nut.trans.base.TransResolver;
import io.github.archtiger.nut.trans.base.TransSource;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationContextAware;
import org.springframework.lang.NonNull;

import java.util.Map;

/**
 * Spring Bean 解析器注册器：容器单例全部就绪后，把容器中所有 {@link TransResolver} 类型的 Bean
 * 批量登记进 {@link TransResolver} 的全局注册表，省去手写 {@code TransResolver.register}。
 * <p>
 * 触发时机为 {@link SmartInitializingSingleton}——Spring 在所有单例 Bean 创建完后统一回调一次，
 * 此时取 Bean 必然已完成初始化。注册 key 用 {@link AopUtils#getTargetClass} 解包代理后的原始类，
 * 避免代理类与 {@code @TransBind(resolver = XxxResolver.class)} 声明的类型对不上：容器内的代理只可能是
 * Spring AOP 产出的——JDK 代理同样实现 {@code Advised}、CGLIB 代理直接取超类，两种形态均可解包；
 * 手工 {@code Proxy.newProxyInstance} 代理不属于 Spring 容器语义，{@code getBeansOfType} 不会返回。
 * 注册幂等：已注册的类型直接复用现有实例，不重复创建。
 *
 * @author : LiXin
 * @date : 2026/12/23
 */
public class TransResolverRegistrar implements SmartInitializingSingleton, ApplicationContextAware {

    private ApplicationContext applicationContext;

    @Override
    public void setApplicationContext(@NonNull ApplicationContext applicationContext) {
        this.applicationContext = applicationContext;
    }

    /**
     * 容器单例全部就绪后回调：遍历所有 {@link TransResolver} 类型 Bean，逐个按原始类注册。
     */
    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void afterSingletonsInstantiated() {
        final Map<String, TransResolver> resolvers = applicationContext.getBeansOfType(TransResolver.class);
        for (TransResolver resolver : resolvers.values()) {
            // getBeansOfType 已保证 Bean 是 TransResolver（即 TransSource 子类型），强转匹配 register 的 key 约束
            final Class<? extends TransSource> key = (Class<? extends TransSource>) AopUtils.getTargetClass(resolver);
            TransResolver.register(key, () -> resolver);
        }
    }
}
