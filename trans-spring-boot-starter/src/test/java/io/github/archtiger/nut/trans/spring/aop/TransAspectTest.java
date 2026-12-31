package io.github.archtiger.nut.trans.spring.aop;

import org.aopalliance.intercept.MethodInvocation;
import io.github.archtiger.nut.trans.base.NutTrans;
import io.github.archtiger.nut.trans.base.TransBind;
import io.github.archtiger.nut.trans.base.TransPosition;
import io.github.archtiger.nut.trans.base.TransResolver;
import io.github.archtiger.nut.trans.base.Translatable;
import io.github.archtiger.nut.trans.spring.autoconfigure.TransAutoConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.beans.factory.FactoryBean;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.EnableAspectJAutoProxy;
import org.springframework.util.ReflectionUtils;

import java.lang.reflect.AccessibleObject;
import java.lang.reflect.Method;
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

    private final ApplicationContextRunner interfaceRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(TransAutoConfiguration.class));

    @BeforeEach
    void resetCapturedState() {
        OrderService.seenUserName = null;
        OrderService.failedVo = null;
        InterfaceImpl.seenUserName = null;
        PriorityImpl.seenUserName = null;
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

    // TC-SPRING-015: 切点匹配但找不到注解时抛异常（直接驱动 invoke，无 @NutTrans 注解）
    @Test
    void nullPosition_zeroAction() throws Throwable {
        final Method method = ReflectionUtils.findMethod(TransAspectTest.class, "noAnnotation");
        final MethodInvocation invocation = new MethodInvocation() {
            @Override public Method getMethod() { return method; }
            @Override public Object[] getArguments() { return new Object[0]; }
            @Override public Object proceed() throws Throwable { return new OrderVO(1001L); }
            @Override public Object getThis() { return null; }
            @Override public AccessibleObject getStaticPart() { return method; }
        };

        assertThatThrownBy(() -> new TransAspect().invoke(invocation))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("@NutTrans annotation not found");
    }

    private void noAnnotation() {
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

    // TC-SPRING-020: 接口方法标 @NutTrans、实现类未标（JDK 代理）
    @Test
    void interfaceAnnotationWorksWithJdkProxy() {
        interfaceRunner.withUserConfiguration(InterfaceImplConfig.class, JdkProxyConfig.class).run(context -> {
            assertThat(context.getBean(InterfaceApi.class)).isNotInstanceOf(InterfaceImpl.class);
            assertThat(context.getBean(InterfaceApi.class).detail(1L).userName).isEqualTo("张三");
        });
    }

    // TC-SPRING-021: 接口方法标 @NutTrans、实现类未标（CGLIB 代理）
    @Test
    void interfaceAnnotationWorksWithCglibProxy() {
        interfaceRunner.withUserConfiguration(InterfaceImplConfig.class, CglibProxyConfig.class).run(context -> {
            assertThat(context.getBean(InterfaceImpl.class).detail(1L).userName).isEqualTo("张三");
        });
    }

    // TC-SPRING-022: 接口方法标 @NutTrans(BOTH)、实现类未标
    @Test
    void interfaceAnnotationBothPositions() {
        interfaceRunner.withUserConfiguration(InterfaceImplConfig.class, JdkProxyConfig.class).run(context -> {
            InterfaceBothApi service = context.getBean(InterfaceBothApi.class);
            OrderVO result = service.update(new OrderVO(1001L));
            assertThat(InterfaceImpl.seenUserName).isEqualTo("张三");
            assertThat(result.userName).isEqualTo("张三");
        });
    }

    // TC-SPRING-023: 继承接口上的 @NutTrans 生效
    @Test
    void inheritedInterfaceAnnotationWorks() {
        interfaceRunner.withUserConfiguration(InheritedInterfaceConfig.class, JdkProxyConfig.class).run(context -> {
            assertThat(context.getBean(DerivedApi.class).detail(1L).userName).isEqualTo("张三");
        });
    }

    // TC-SPRING-024: 父类方法标 @NutTrans、子类覆写未重标时生效
    @Test
    void superclassMethodAnnotationWorks() {
        interfaceRunner.withUserConfiguration(InheritedInterfaceConfig.class, JdkProxyConfig.class).run(context -> {
            assertThat(context.getBean(DerivedService.class).detail(1L).userName).isEqualTo("张三");
        });
    }

    // TC-SPRING-025: 框架生成的 JDK 代理接口方法标 @NutTrans
    @Test
    void generatedJdkProxyInterfaceAnnotationWorks() {
        interfaceRunner.withUserConfiguration(GeneratedProxyConfig.class, JdkProxyConfig.class).run(context -> {
            assertThat(context.getBean(MapperApi.class).detail(1L).userName).isEqualTo("张三");
        });
    }

    // TC-SPRING-026: 实现类方法注解优先于接口方法注解
    @Test
    void implementationAnnotationOverridesInterfaceAnnotation() {
        interfaceRunner.withUserConfiguration(PriorityConfig.class, CglibProxyConfig.class).run(context -> {
            PriorityService service = context.getBean(PriorityService.class);
            // 接口标 RETURN，实现类标 PARAMETER：实现类优先 → 入参被翻译、返回值不翻译
            OrderVO result = service.save(new OrderVO(1001L));
            assertThat(PriorityImpl.seenUserName).isEqualTo("张三");
            assertThat(result.userName).isNull();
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

    @Configuration
    @EnableAspectJAutoProxy(proxyTargetClass = false)
    static class JdkProxyConfig {
    }

    @Configuration
    @EnableAspectJAutoProxy(proxyTargetClass = true)
    static class CglibProxyConfig {
    }

    interface InterfaceApi {
        @NutTrans
        OrderVO detail(Long id);
    }

    interface InterfaceBothApi {
        @NutTrans(TransPosition.BOTH)
        OrderVO update(OrderVO vo);
    }

    static class InterfaceImpl implements InterfaceApi, InterfaceBothApi {
        static String seenUserName;

        @Override
        public OrderVO detail(Long id) {
            return new OrderVO(1001L);
        }

        @Override
        public OrderVO update(OrderVO vo) {
            seenUserName = vo.getUserName();
            return new OrderVO(1001L);
        }
    }

    interface BaseApi {
        @NutTrans
        OrderVO detail(Long id);
    }

    interface DerivedApi extends BaseApi {
    }

    static class DerivedImpl implements DerivedApi {
        @Override
        public OrderVO detail(Long id) {
            return new OrderVO(1001L);
        }
    }

    static class BaseService {
        @NutTrans
        public OrderVO detail(Long id) {
            return new OrderVO(1001L);
        }
    }

    static class DerivedService extends BaseService {
        @Override
        public OrderVO detail(Long id) {
            return new OrderVO(1001L);
        }
    }

    interface MapperApi {
        @NutTrans
        OrderVO detail(Long id);
    }

    static class FakeMapperFactoryBean implements FactoryBean<MapperApi> {
        @Override
        public MapperApi getObject() {
            return (MapperApi) Proxy.newProxyInstance(
                    MapperApi.class.getClassLoader(),
                    new Class<?>[]{MapperApi.class},
                    (proxy, method, args) -> new OrderVO(1001L));
        }

        @Override
        public Class<?> getObjectType() {
            return MapperApi.class;
        }
    }

    @Configuration
    static class InterfaceImplConfig {
        @Bean
        UserResolver userResolver() {
            return new UserResolver();
        }

        @Bean
        InterfaceImpl interfaceImpl() {
            return new InterfaceImpl();
        }
    }

    @Configuration
    static class InheritedInterfaceConfig {
        @Bean
        UserResolver userResolver() {
            return new UserResolver();
        }

        @Bean
        DerivedImpl derivedImpl() {
            return new DerivedImpl();
        }

        @Bean
        DerivedService derivedService() {
            return new DerivedService();
        }
    }

    @Configuration
    static class GeneratedProxyConfig {
        @Bean
        UserResolver userResolver() {
            return new UserResolver();
        }

        @Bean
        FakeMapperFactoryBean mapperApi() {
            return new FakeMapperFactoryBean();
        }
    }

    /**
     * 优先级测试夹具：接口标 RETURN、实现类覆写方法标 PARAMETER，验证实现类优先。
     */
    interface PriorityService {
        @NutTrans
        OrderVO save(OrderVO vo);
    }

    static class PriorityImpl implements PriorityService {
        static String seenUserName;

        @Override
        @NutTrans(TransPosition.PARAMETER)
        public OrderVO save(OrderVO vo) {
            seenUserName = vo.getUserName();
            return new OrderVO(1001L);
        }
    }

    @Configuration
    static class PriorityConfig {
        @Bean
        UserResolver userResolver() {
            return new UserResolver();
        }

        @Bean
        PriorityImpl priorityImpl() {
            return new PriorityImpl();
        }
    }
}
