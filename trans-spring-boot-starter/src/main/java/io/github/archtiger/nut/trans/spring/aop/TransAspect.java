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
import org.springframework.core.annotation.MergedAnnotation;
import org.springframework.core.annotation.MergedAnnotations;
import org.springframework.lang.NonNull;

import java.lang.reflect.Method;

/**
 * {@link NutTrans} 方法级翻译切面：匹配标注方法及接口/父类同签名方法，按翻译位置执行 {@link TransKit#applyDeep}。
 * <p>
 * 切点采用 {@link AnnotationMethodMatcher} 的继承查找语义（{@code checkInherited = true}），
 * 实现类方法未重标时，接口方法或父类方法上的 {@code @NutTrans} 同样生效；
 * 实现类覆写方法已标注时，实现类注解优先（子类覆写替换父类行为，与 Java 覆写语义一致）。
 * 元注解用法由 {@code @NutTrans} 的 {@code @Target(METHOD)} 在编译期禁止。
 * 本切面自身即 advice：参数在方法执行前翻译，返回值在正常返回后翻译，翻译异常直接向上抛出。
 * <p>
 * 注解定位用 Spring 原生 {@link MergedAnnotations} 沿类型层级就近查找，
 * 顺序为「当前类方法自身注解 → 父类链 → 接口方法」，与 Spring 事务注解的层级语义一致，
 * 正好满足「实现类覆写方法优先、父类优先于接口」的覆写语义，无需手写层级遍历。
 * <p>
 * 本切面不额外做缓存：继承链查找的开销主要在反射（方法数组、直接声明注解数组），
 * Spring {@code MergedAnnotations} 底层已用软引用缓存这些反射结果；
 * 稳态期 JIT 又会将「已知方法 → 解析结果」折叠为常量。
 * 外层再缓存一次的边际收益趋近于零，故保持无缓存实现。
 * <p>
 * 作为标准 Spring {@code PointcutAdvisor} Bean 装配，不自行开启代理；是否拦截由 Spring 代理机制决定，
 * final 类、private / final 方法、同类内部自调用无法被拦截。
 *
 * @author : LiXin
 * @since : 2026/12/22
 */
public class TransAspect extends AbstractPointcutAdvisor implements MethodInterceptor {

    private static final AnnotationMethodMatcher MATCHER = new AnnotationMethodMatcher(NutTrans.class, true);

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
        final TransPosition position = positionOf(invocation.getMethod(), targetClass);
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
     * 取标注方法的翻译位置；切点已保证 @NutTrans 存在，找不到时抛 IllegalStateException 而非静默跳过。
     */
    private static TransPosition positionOf(Method method, Class<?> targetClass) {
        final Method specific = targetClass == null ? method : AopUtils.getMostSpecificMethod(method, targetClass);
        final MergedAnnotation<NutTrans> merged = MergedAnnotations.from(
                specific, MergedAnnotations.SearchStrategy.TYPE_HIERARCHY).get(NutTrans.class);
        if (!merged.isPresent()) {
            // 切点已保证 @NutTrans 存在，走到这里说明切点与查找行为出现偏差，直接炸出避免静默跳过翻译。
            throw new IllegalStateException("Pointcut matched but @NutTrans annotation not found: " + specific);
        }
        return merged.synthesize().value();
    }
}
