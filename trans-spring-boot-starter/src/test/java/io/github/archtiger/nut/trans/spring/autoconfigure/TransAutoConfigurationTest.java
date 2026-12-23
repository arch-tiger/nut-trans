package io.github.archtiger.nut.trans.spring.autoconfigure;

import io.github.archtiger.nut.trans.base.TransResolver;
import io.github.archtiger.nut.trans.spring.aop.TransAspect;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Collection;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 验证 {@link TransAutoConfiguration} 的自动装配行为。
 * <p>
 * 用 {@link ApplicationContextRunner} 驱动容器，不启动真实 Spring Boot 应用，只验证：
 * 1. 自动装配类加载后 {@link TransResolverRegistrar} 与（AspectJ 在场时）{@link TransAspect} Bean 存在；
 * 2. 容器中声明的 {@link TransResolver} Bean 在单例就绪后被批量登记进全局注册表。
 */
class TransAutoConfigurationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(TransAutoConfiguration.class));

    /**
     * 自动装配加载后，无条件注册的 TransResolverRegistrar Bean 必须存在。
     */
    // TC-SPRING-001: 装配解析器注册器 Bean
    @Test
    void resolverRegistrarBeanIsRegistered() {
        contextRunner.run(context ->
                assertThat(context).hasSingleBean(TransResolverRegistrar.class));
    }

    /**
     * classpath 存在 AspectJ（测试环境自带 aspectjweaver）时，TransAspect Bean 必须装配。
     */
    // TC-SPRING-002: AspectJ 在场时装配切面 Bean
    @Test
    void transAspectBeanIsRegisteredWhenAspectJPresent() {
        contextRunner.run(context ->
                assertThat(context).hasSingleBean(TransAspect.class));
    }

    /**
     * 容器中声明的 TransResolver Bean，在单例就绪后被 TransResolverRegistrar 批量登记进全局注册表。
     */
    // TC-SPRING-003: 容器解析器 Bean 登记进全局注册表
    @Test
    void resolverBeansAreRegisteredIntoGlobalRegistry() {
        contextRunner.withUserConfiguration(TestResolverConfig.class).run(context -> {
            // 触发 TransResolverRegistrar 的回调已在容器刷新时完成
            TransResolver<Object, Object> resolver = TransResolver.get(TestResolverBean.class);
            assertThat(resolver).isNotNull();
            assertThat(resolver).isSameAs(context.getBean(TestResolverBean.class));
        });
    }

    /**
     * 测试用配置：声明一个 TransResolver Bean。
     */
    @Configuration
    static class TestResolverConfig {

        @Bean
        TestResolverBean testResolverBean() {
            return new TestResolverBean();
        }
    }

    /**
     * 测试用解析器：最小实现，只验证注册是否生效，不关心解析逻辑。
     */
    static class TestResolverBean implements TransResolver<Object, Object> {

        @Override
        public Map<Object, Object> resolveAll(Collection<Object> codes) {
            return Map.of();
        }
    }
}
