package io.github.archtiger.nut.trans.spring.aop;

import io.github.archtiger.nut.trans.base.NutTrans;
import io.github.archtiger.nut.trans.base.TransBind;
import io.github.archtiger.nut.trans.base.TransPosition;
import io.github.archtiger.nut.trans.base.TransResolver;
import io.github.archtiger.nut.trans.base.Translatable;
import io.github.archtiger.nut.trans.spring.autoconfigure.TransAutoConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.EnableAspectJAutoProxy;

import java.lang.reflect.Proxy;
import java.util.Collection;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 验证 {@link TransAspect} 能拦截 {@code @NutTrans} 方法并按翻译位置触发翻译。
 * <p>
 * 用真实对象图走完整链路：声明 Translatable VO + @TransBind + TransResolver Bean，
 * 调用 {@code @NutTrans} 标注的方法后验证翻译行为。
 */
class TransAspectTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(TransAutoConfiguration.class))
            .withUserConfiguration(TestConfig.class);

    @BeforeEach
    void resetCapturedState() {
        OrderService.seenUserName = null;
        OrderService.failedVo = null;
    }

    // TC-SPRING-012: @NutTrans 返回值翻译
    @Test
    void returnValueIsTranslatedAfterMethodExecution() {
        contextRunner.run(context -> {
            OrderService service = context.getBean(OrderService.class);
            OrderVO vo = service.detail(1L);
            assertThat(vo.userName).isEqualTo("张三");
        });
    }

    // TC-SPRING-013: PARAMETER 位置翻译每个入参
    @Test
    void parametersAreTranslatedBeforeMethodExecution() {
        contextRunner.run(context -> {
            OrderService service = context.getBean(OrderService.class);

            service.save(new OrderVO(1001L));

            assertThat(service.seenUserName).isEqualTo("张三");
        });
    }

    // TC-SPRING-014: BOTH 位置翻译入参与返回值
    @Test
    void bothPositionsTranslateParametersAndReturnValue() {
        contextRunner.run(context -> {
            OrderService service = context.getBean(OrderService.class);

            OrderVO result = service.update(new OrderVO(1001L));

            assertThat(service.seenUserName).isEqualTo("张三");
            assertThat(result.userName).isEqualTo("张三");
        });
    }

    // TC-SPRING-015: 位置为 null 时零动作（源码注解不可赋 null，直接驱动切面验证该分支）
    @Test
    void nullPosition_zeroAction() {
        final NutTrans nullPosition = (NutTrans) Proxy.newProxyInstance(
                NutTrans.class.getClassLoader(),
                new Class<?>[]{NutTrans.class},
                (proxy, method, args) -> method.getName().equals("value") ? null : method.getDefaultValue());
        final OrderVO vo = new OrderVO(1001L);

        new TransAspect().translateReturn(nullPosition, vo);

        assertThat(vo.userName).isNull();
    }

    // TC-SPRING-016: 方法抛异常时不执行返回值翻译
    @Test
    void returnTranslationSkippedWhenMethodThrows() {
        contextRunner.run(context -> {
            OrderService service = context.getBean(OrderService.class);

            assertThatThrownBy(() -> service.failReturning(1001L))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("boom");
            assertThat(service.failedVo.userName).isNull();
        });
    }

    // TC-SPRING-017: 翻译异常直接向上抛出
    @Test
    void translationExceptionPropagates() {
        contextRunner.run(context -> {
            OrderService service = context.getBean(OrderService.class);

            assertThatThrownBy(service::returnWithMissingResolver)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("not registered");
        });
    }

    // TC-SPRING-018: RETURN 返回值为 null 时零动作
    @Test
    void nullReturnValue_zeroAction() {
        contextRunner.run(context -> {
            OrderService service = context.getBean(OrderService.class);

            assertThat(service.returnNull()).isNull();
        });
    }

    // TC-SPRING-019: PARAMETER 参数为 null 时跳过
    @Test
    void nullParameter_skipped() {
        contextRunner.run(context -> {
            OrderService service = context.getBean(OrderService.class);

            service.save(null);

            assertThat(service.seenUserName).isNull();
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
     * 测试用 VO：码值字段 + 译文字段，@TransBind 标在译文字段上。
     */
    static class OrderVO implements Translatable {

        private Long userId;

        @TransBind(from = "userId", resolver = UserResolver.class)
        private String userName;

        OrderVO() {
        }

        OrderVO(Long userId) {
            this.userId = userId;
        }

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
     * 解析器缺失的 VO：用于验证切面不吞翻译异常。
     */
    static class FailingVO implements Translatable {
        private final Long userId = 1001L;
        @TransBind(from = "userId", resolver = MissingResolver.class)
        private String userName;
    }

    static class MissingResolver implements TransResolver<Long, String> {
        @Override
        public Map<Long, String> resolveAll(Collection<Long> codes) {
            return Map.of();
        }
    }

    /**
     * 测试用 Service：覆盖各翻译位置与异常分支。
     */
    static class OrderService {

        static String seenUserName;
        static OrderVO failedVo;

        @NutTrans
        public OrderVO detail(Long id) {
            return new OrderVO(1001L);
        }

        @NutTrans(TransPosition.PARAMETER)
        public void save(OrderVO vo) {
            seenUserName = vo == null ? null : vo.getUserName();
        }

        @NutTrans(TransPosition.BOTH)
        public OrderVO update(OrderVO vo) {
            seenUserName = vo == null ? null : vo.getUserName();
            return new OrderVO(1001L);
        }

        @NutTrans
        public OrderVO failReturning(Long id) {
            failedVo = new OrderVO(id);
            throw new IllegalStateException("boom");
        }

        @NutTrans
        public FailingVO returnWithMissingResolver() {
            return new FailingVO();
        }

        @NutTrans
        public OrderVO returnNull() {
            return null;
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
