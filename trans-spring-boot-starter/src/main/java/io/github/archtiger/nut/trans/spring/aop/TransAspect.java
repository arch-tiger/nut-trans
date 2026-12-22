package io.github.archtiger.nut.trans.spring.aop;

import io.github.archtiger.nut.trans.base.Trans;
import io.github.archtiger.nut.trans.base.TransPosition;
import io.github.archtiger.nut.trans.core.TransKit;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;

import java.lang.reflect.Method;

/**
 * {@link Trans} 方法级翻译切面：拦截标注 {@code @Trans} 的方法，按声明的翻译位置执行 {@link TransKit#applyDeep}。
 * <p>
 * 职责单一——只做拦截与位置分发：{@link TransPosition#PARAMETER} / {@link TransPosition#BOTH}
 * 在方法执行前翻译每个参数，{@link TransPosition#RETURN} / {@link TransPosition#BOTH}
 * 在方法正常返回后翻译返回值。翻译异常直接向上抛出，不静默吞掉。
 * 方向与解析器仍由声明端（TransBinding）决定，切面不感知。
 *
 * @author : LiXin
 * @date : 2026/12/22
 */
@Aspect
public class TransAspect {

    /**
     * 环绕拦截 {@code @Trans} 方法：先按位置处理参数，再放行执行，最后按位置处理返回值。
     * <p>
     * 方法自身抛异常时直接向上传播，不执行任何翻译；翻译过程抛的异常同样直接抛出。
     *
     * @param point 连接点
     * @return 目标方法的返回值（可能已被翻译）
     * @throws Throwable 目标方法异常或翻译异常
     */
    @Around("@annotation(io.github.archtiger.nut.trans.base.Trans)")
    public Object translate(ProceedingJoinPoint point) throws Throwable {
        TransPosition position = resolvePosition(point);

        if (position == TransPosition.PARAMETER || position == TransPosition.BOTH) {
            translateParameters(point.getArgs());
        }

        Object result = point.proceed();

        if (position == TransPosition.RETURN || position == TransPosition.BOTH) {
            TransKit.applyDeep(result);
        }
        return result;
    }

    /**
     * 读取被拦截方法上的 {@link Trans} 注解，取其翻译位置。
     *
     * @param point 连接点
     * @return 声明的翻译位置
     */
    private TransPosition resolvePosition(ProceedingJoinPoint point) {
        MethodSignature signature = (MethodSignature) point.getSignature();
        Method method = signature.getMethod();
        return method.getAnnotation(Trans.class).value();
    }

    /**
     * 翻译方法参数：逐个深度翻译，null 元素由 {@link TransKit#applyDeep} 内部判空跳过。
     *
     * @param args 目标方法实参
     */
    private void translateParameters(Object[] args) {
        for (Object arg : args) {
            TransKit.applyDeep(arg);
        }
    }
}
