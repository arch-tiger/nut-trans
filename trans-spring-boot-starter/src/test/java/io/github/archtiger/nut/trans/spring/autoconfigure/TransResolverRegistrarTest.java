package io.github.archtiger.nut.trans.spring.autoconfigure;

import io.github.archtiger.nut.trans.base.TransResolver;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.EnableAspectJAutoProxy;

import java.util.Collection;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 验证 {@link TransResolverRegistrar} 的批量注册行为。
 * <p>
 * 直接驱动注册器，不走整个自动装配，聚焦：普通 Bean 注册、被代理 Bean 的 key 解包、空容器不报错。
 */
class TransResolverRegistrarTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(RegistrarConfig.class);

    /**
     * 容器中的 TransResolver Bean 在单例就绪后被注册进全局表，key 为原始类，value 为容器实例。
     */
    // TC-SPRING-004: 普通解析器按原始类登记
    @Test
    void resolverBeanIsRegisteredWithOriginalClassAsKey() {
        contextRunner.run(context -> {
            TestResolver resolver = context.getBean(TestResolver.class);
            TransResolver<?, ?> registered = TransResolver.get(TestResolver.class);
            assertThat(registered).isSameAs(resolver);
        });
    }

    /**
     * 被 CGLIB 代理的 Bean：key 解包为原始类（与 @TransBind 声明对齐），value 仍为代理对象。
     */
    // TC-SPRING-005: CGLIB 代理解析器按原始类登记
    @Test
    void proxiedResolverUsesOriginalClassAsKey() {
        // 独立 runner：只含 registrar，不复用带 TestResolver 的 RegistrarConfig——
        // 重复注册现已报错，各 context 的 resolver key 必须互不重叠
        new ApplicationContextRunner()
                .withUserConfiguration(RegistrarOnlyConfig.class, ProxiedConfig.class).run(context -> {
            ProxiedResolver proxiedBean = context.getBean(ProxiedResolver.class);
            // key 必须是原始类而非代理类，否则与 @TransBind(resolver = ProxiedResolver.class) 对不上
            TransResolver<?, ?> registered = TransResolver.get(ProxiedResolver.class);
            assertThat(registered).isSameAs(proxiedBean);
        });
    }

    /**
     * 空容器（无 TransResolver Bean）：注册器不报错，零动作。
     */
    // TC-SPRING-006: 无解析器 Bean 时零动作
    @Test
    void emptyContainerDoesNotThrow() {
        new ApplicationContextRunner().withUserConfiguration(RegistrarOnlyConfig.class).run(context -> {
            // 容器启动即完成注册，无异常即通过
            assertThat(context.getBean(TransResolverRegistrar.class)).isNotNull();
        });
    }

    /**
     * 基础配置：注册 TransResolverRegistrar 与一个普通 TransResolver Bean。
     */
    @Configuration
    static class RegistrarConfig {

        @Bean
        TransResolverRegistrar transResolverRegistrar() {
            return new TransResolverRegistrar();
        }

        @Bean
        TestResolver testResolver() {
            return new TestResolver();
        }
    }

    /**
     * 仅注册器的配置：验证空容器与零动作场景，不声明任何 Resolver Bean。
     */
    @Configuration
    static class RegistrarOnlyConfig {

        @Bean
        TransResolverRegistrar transResolverRegistrar() {
            return new TransResolverRegistrar();
        }
    }

    /**
     * 代理配置：启用 AspectJ 自动代理，声明一个会被代理的 Resolver。
     */
    @Configuration
    @EnableAspectJAutoProxy(proxyTargetClass = true)
    static class ProxiedConfig {

        @Bean
        ProxiedResolver proxiedResolver() {
            return new ProxiedResolver();
        }
    }

    /**
     * 测试用解析器：最小实现。
     */
    static class TestResolver implements TransResolver<Object, Object> {

        @Override
        public Map<Object, Object> resolveAll(Collection<Object> codes) {
            return Map.of();
        }
    }

    /**
     * 会被 CGLIB 代理的解析器（无接口，强制子类代理）。
     */
    static class ProxiedResolver implements TransResolver<Object, Object> {

        @Override
        public Map<Object, Object> resolveAll(Collection<Object> codes) {
            return Map.of();
        }
    }
}
