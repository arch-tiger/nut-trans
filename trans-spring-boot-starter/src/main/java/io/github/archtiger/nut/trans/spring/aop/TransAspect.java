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
import org.springframework.lang.NonNull;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * {@link NutTrans} 方法级翻译切面：匹配标注方法及接口/父类同签名方法，按翻译位置执行 {@link TransKit#applyDeep}。
 * <p>
 * 切点采用 {@link AnnotationMethodMatcher} 的继承查找语义（{@code checkInherited = true}），
 * 实现类方法未重标时，接口方法或父类方法上的 {@code @NutTrans} 同样生效；
 * 实现类覆写方法已标注时，实现类注解优先（子类覆写替换父类行为，与 Java 覆写语义一致）。
 * 元注解用法由 {@code @NutTrans} 的 {@code @Target(METHOD)} 在编译期禁止。
 * 本切面自身即 advice：参数在方法执行前翻译，返回值在正常返回后翻译，翻译异常直接向上抛出。
 * <p>
 * 作为标准 Spring {@code PointcutAdvisor} Bean 装配，不自行开启代理；是否拦截由 Spring 代理机制决定，
 * final 类、private / final 方法、同类内部自调用无法被拦截。
 *
 * @author : LiXin
 * @date : 2026/12/22
 */
public class TransAspect extends AbstractPointcutAdvisor implements MethodInterceptor {

    private static final AnnotationMethodMatcher MATCHER = new AnnotationMethodMatcher(NutTrans.class, true);

    /**
     * 出于性能原因按目标类缓存方法解析出的翻译位置。
     * <p>
     * 每次调用用 {@code AnnotatedElementUtils.findMergedAnnotation} 解析合并注解需合成注解元数据，
     * 继承注解场景还要额外定位目标类的最具体方法，这是拦截路径的主要开销；注解运行期不变，
     * 缓存后命中路径只剩一次 Map 查找且零分配，按目标类分桶使类卸载时一并回收。无注解的防御路径不缓存。
     */
    private static final ClassValue<Map<Method, TransPosition>> POSITIONS = new ClassValue<>() {
        @Override
        protected Map<Method, TransPosition> computeValue(@NonNull Class<?> type) {
            return new ConcurrentHashMap<>();
        }
    };

    private static final Pointcut POINTCUT = new StaticMethodMatcherPointcut() {
        @Override
        public boolean matches(@NonNull Method method, @NonNull Class<?> targetClass) {
            return MATCHER.matches(method, targetClass);
        }
    };

    @Override
    @NonNull
    public Pointcut getPointcut() {
        return POINTCUT;
    }

    @Override
    @NonNull
    public Advice getAdvice() {
        return this;
    }

    @Override
    public boolean isPerInstance() {
        return false;
    }

    @Override
    public Object invoke(@NonNull MethodInvocation invocation) throws Throwable {
        final Object target = invocation.getThis();
        final Class<?> targetClass = target == null ? null : AopUtils.getTargetClass(target);
        final TransPosition position = targetClass == null
                ? positionOf(invocation.getMethod(), null)
                : POSITIONS.get(targetClass).computeIfAbsent(
                invocation.getMethod(), method -> positionOf(method, targetClass));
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
     * 取注解值：实现类/子类覆写方法的注解优先，未标注时回退到接口/父类方法的注解。
     * 优先级与 Java 覆写语义一致——子类覆写方法替换父类行为，注解值同样由实现类决定。
     */
    private static TransPosition positionOf(Method method, Class<?> targetClass) {
        final Method specific = targetClass == null ? method : AopUtils.getMostSpecificMethod(method, targetClass);
        final NutTrans own = AnnotatedElementUtils.findMergedAnnotation(specific, NutTrans.class);
        if (own != null) {
            return own.value();
        }
        final NutTrans inherited = specific == method ? null
                : AnnotatedElementUtils.findMergedAnnotation(method, NutTrans.class);
        return inherited == null ? null : inherited.value();
    }
}
