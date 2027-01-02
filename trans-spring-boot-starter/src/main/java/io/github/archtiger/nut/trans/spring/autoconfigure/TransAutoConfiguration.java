package io.github.archtiger.nut.trans.spring.autoconfigure;

import io.github.archtiger.nut.trans.base.TransResolver;
import io.github.archtiger.nut.trans.spring.aop.TransAspect;
import org.aspectj.lang.ProceedingJoinPoint;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/**
 * nut-trans Spring Boot 自动装配。
 * <p>
 * 三件事独立生效：
 * <ul>
 *   <li>{@link TransResolverRegistrar}：无条件装配，把容器中所有 {@link TransResolver} 类型 Bean
 *       批量登记进全局注册表，省去手写 {@code TransResolver.register}。</li>
 *   <li>{@link TransTraversalRegistrar}：无条件装配，把 {@link TransTraversalProperties}
 *       配置的类型与基础包名登记进 {@code TransTraversal}。</li>
 *   <li>{@link TransAspect}：仅在 classpath 存在 AspectJ（{@link ProceedingJoinPoint}）时装配标准
 *       {@code PointcutAdvisor} Bean。{@link ProceedingJoinPoint} 仅作 AOP starter 在场的探针，
 *       切面自身只依赖 {@code spring-aop}；starter 不自行开启代理，是否生效由 Spring 容器与应用决定。</li>
 * </ul>
 * 不传递 Spring Boot 版本；编译期以 Spring Boot 3.x API 为基线，运行期由应用方 classpath 决定实际版本，
 * 因此 Spring Boot 3.x 与 4.x 均可加载本配置。
 *
 * @author : LiXin
 * @since : 2026/12/22
 */
@AutoConfiguration
@EnableConfigurationProperties(TransTraversalProperties.class)
public class TransAutoConfiguration {

    /**
     * 注册解析器 Bean 自动登记器：容器单例就绪后批量注册所有 {@link TransResolver} Bean。
     *
     * @return 解析器注册器实例
     */
    @Bean
    public TransResolverRegistrar transResolverRegistrar() {
        return new TransResolverRegistrar();
    }

    /**
     * 注册可钻类型配置登记器：容器单例就绪后登记 {@link TransTraversalProperties} 中的条目。
     *
     * @param properties 可钻类型配置
     * @return 可钻类型登记器实例
     */
    @Bean
    public TransTraversalRegistrar transTraversalRegistrar(TransTraversalProperties properties) {
        return new TransTraversalRegistrar(properties);
    }

    /**
     * 注册标准 Spring {@code PointcutAdvisor} Bean：仅在 classpath 存在 AspectJ 时装配；是否拦截由 Spring 代理机制决定。
     *
     * @return 翻译切面实例
     */
    @Bean
    @ConditionalOnClass(ProceedingJoinPoint.class)
    public TransAspect transAspect() {
        return new TransAspect();
    }
}
