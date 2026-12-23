package io.github.archtiger.nut.trans.spring.aop;

import io.github.archtiger.nut.trans.base.NutTrans;
import io.github.archtiger.nut.trans.base.TransBinding;
import io.github.archtiger.nut.trans.base.TransResolver;
import io.github.archtiger.nut.trans.base.Translatable;
import io.github.archtiger.nut.trans.spring.autoconfigure.TransAutoConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.EnableAspectJAutoProxy;

import java.util.Collection;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 验证 {@link TransAspect} 能拦截 {@code @NutTrans} 方法并触发翻译。
 * <p>
 * 用真实对象图走完整链路：声明 Translatable VO + @TransBinding + TransResolver Bean，
 * 调用 @NutTrans 标注的 Service 方法后，验证译文字段被填充。
 */
class TransAspectTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(TransAutoConfiguration.class))
            .withUserConfiguration(TestConfig.class);

    /**
     * RETURN 位置：方法返回后，返回值中的 Translatable 对象被翻译，译文字段被填充。
     */
    @Test
    void returnValueIsTranslatedAfterMethodExecution() {
        contextRunner.run(context -> {
            OrderService service = context.getBean(OrderService.class);
            OrderVO vo = service.detail(1L);
            assertThat(vo.userName).isEqualTo("张三");
        });
    }

    /**
     * 测试用配置：启用 AspectJ 自动代理，声明 Service、Resolver Bean。
     */
    @Configuration
    @EnableAspectJAutoProxy
    static class TestConfig {

        @Bean
        OrderService orderService() {
            return new OrderService();
        }

        @Bean
        UserResolver userResolver() {
            return new UserResolver();
        }
    }

    /**
     * 测试用 VO：码值字段 + 译文字段，@TransBinding 标在译文字段上。
     */
    static class OrderVO implements Translatable {

        private Long userId;

        @TransBinding(from = "userId", resolver = UserResolver.class)
        private String userName;

        public Long getUserId() {
            return userId;
        }

        public void setUserId(Long userId) {
            this.userId = userId;
        }

        public String getUserName() {
            return userName;
        }
    }

    /**
     * 测试用 Service：@NutTrans 标注在方法上，返回 OrderVO。
     */
    static class OrderService {

        @NutTrans
        public OrderVO detail(Long id) {
            OrderVO vo = new OrderVO();
            vo.setUserId(1001L);
            return vo;
        }
    }

    /**
     * 测试用解析器：把 1001 映射为 "张三"。
     */
    static class UserResolver implements TransResolver<Long, String> {

        @Override
        public Map<Long, String> resolveAll(Collection<Long> codes) {
            if (codes.contains(1001L)) {
                return Map.of(1001L, "张三");
            }
            return Map.of();
        }
    }
}
