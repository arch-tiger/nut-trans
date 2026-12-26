package io.github.archtiger.nut.trans.spring.aop;

import io.github.archtiger.nut.trans.base.NutTrans;
import io.github.archtiger.nut.trans.base.TransPosition;
import io.github.archtiger.nut.trans.core.TransKit;
import org.aopalliance.aop.Advice;
import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;
import org.springframework.aop.Pointcut;
import org.springframework.aop.support.AbstractPointcutAdvisor;
import org.springframework.aop.support.AopUtils;
import org.springframework.aop.support.StaticMethodMatcherPointcut;
import org.springframework.aop.support.annotation.AnnotationMethodMatcher;
import org.springframework.core.annotation.AnnotatedElementUtils;

import java.lang.reflect.Method;

/**
 * {@link NutTrans} 方法级翻译切面：匹配标注方法及接口/父类同签名方法，按翻译位置执行 {@link TransKit#applyDeep}。
 * <p>
 * 切点采用 {@link AnnotationMethodMatcher} 的继承查找语义（{@code checkInherited = true}），
 * 实现类方法未重标时，接口方法或父类方法上的 {@code @NutTrans} 同样生效；
 * 元注解用法由 {@code @NutTrans} 的 {@code @Target(METHOD)} 在编译期禁止。
 * 本切面自身即 advice：参数在方法执行前翻译，返回值在正常返回后翻译，翻译异常直接向上抛出。
 *
 * @author : LiXin
 * @date : 2026/12/22
 */
public class TransAspect extends AbstractPointcutAdvisor implements MethodInterceptor {

    private static final AnnotationMethodMatcher MATCHER = new AnnotationMethodMatcher(NutTrans.class, true);

    private static final Pointcut POINTCUT = new StaticMethodMatcherPointcut() {
        @Override
        public boolean matches(Method method, Class<?> targetClass) {
            return MATCHER.matches(method, targetClass);
        }
    };

    @Override
    public Pointcut getPointcut() {
        return POINTCUT;
    }

    @Override
    public Advice getAdvice() {
        return this;
    }

    @Override
    public boolean isPerInstance() {
        return false;
    }

    @Override
    public Object invoke(MethodInvocation invocation) throws Throwable {
        final NutTrans trans = findAnnotation(invocation);
        final TransPosition position = trans == null ? null : trans.value();
        if (position == TransPosition.PARAMETER || position == TransPosition.BOTH) {
            for (Object arg : invocation.getArguments()) {
                TransKit.applyDeep(arg);
            }
        }
        final Object result = invocation.proceed();
        if (position == TransPosition.RETURN || position == TransPosition.BOTH) {
            TransKit.applyDeep(result);
        }
        return result;
    }

    /**
     * 按与切点一致的继承查找语义取注解值：先查连接点方法，再查目标类的最具体方法。
     */
    private static NutTrans findAnnotation(MethodInvocation invocation) {
        final Method method = invocation.getMethod();
        final NutTrans direct = AnnotatedElementUtils.findMergedAnnotation(method, NutTrans.class);
        if (direct != null || invocation.getThis() == null) {
            return direct;
        }
        final Method specific = AopUtils.getMostSpecificMethod(method, AopUtils.getTargetClass(invocation.getThis()));
        return specific == method ? null : AnnotatedElementUtils.findMergedAnnotation(specific, NutTrans.class);
    }

    /**
     * 供位置为 null 的边界用例直接驱动。
     */
    void translateReturn(NutTrans trans, Object result) {
        if (trans != null && (trans.value() == TransPosition.RETURN || trans.value() == TransPosition.BOTH)) {
            TransKit.applyDeep(result);
        }
    }
}
