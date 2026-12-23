package io.github.archtiger.nut.trans.spring.aop;

import io.github.archtiger.nut.trans.base.NutTrans;
import io.github.archtiger.nut.trans.base.TransPosition;
import io.github.archtiger.nut.trans.core.TransKit;
import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.annotation.AfterReturning;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Before;

/**
 * {@link NutTrans} 方法级翻译切面：拦截标注 {@code @NutTrans} 的方法，按声明的翻译位置执行 {@link TransKit#applyDeep}。
 * <p>
 * 职责单一——只做拦截与位置分发：{@link Before} 处理参数翻译，{@link AfterReturning} 处理返回值翻译，
 * 各自读取绑定进来的 {@link NutTrans} 注解判断是否适用。翻译异常直接向上抛出，不静默吞掉。
 * 方向与解析器仍由声明端（TransBinding）决定，切面不感知。
 *
 * @author : LiXin
 * @date : 2026/12/22
 */
@Aspect
public class TransAspect {

    /**
     * 方法执行前翻译参数：位置为 {@link TransPosition#PARAMETER} 或 {@link TransPosition#BOTH} 时，
     * 逐个深度翻译实参，null 元素由 {@link TransKit#applyDeep} 内部判空跳过。
     *
     * @param point 连接点
     * @param trans 被拦截方法上的注解，由切点参数绑定注入
     */
    @Before("@annotation(trans)")
    public void translateParameters(JoinPoint point, NutTrans trans) {
        if (trans.value() == TransPosition.PARAMETER || trans.value() == TransPosition.BOTH) {
            for (Object arg : point.getArgs()) {
                TransKit.applyDeep(arg);
            }
        }
    }

    /**
     * 方法正常返回后翻译返回值：位置为 {@link TransPosition#RETURN} 或 {@link TransPosition#BOTH} 时执行。
     * 方法抛异常时本 advice 不触发，即不执行返回值翻译。
     *
     * @param trans  被拦截方法上的注解，由切点参数绑定注入
     * @param result 目标方法返回值，由 returning 绑定注入
     */
    @AfterReturning(pointcut = "@annotation(trans)", returning = "result")
    public void translateReturn(NutTrans trans, Object result) {
        if (trans.value() == TransPosition.RETURN || trans.value() == TransPosition.BOTH) {
            TransKit.applyDeep(result);
        }
    }
}
