package io.github.archtiger.nut.trans.spring.autoconfigure;

import io.github.archtiger.nut.trans.spring.aop.TransAspect;
import org.aspectj.lang.ProceedingJoinPoint;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.context.annotation.Bean;

/**
 * nut-trans Spring Boot 自动装配：classpath 存在 AspectJ（{@link ProceedingJoinPoint}）时，
 * 注册 {@link TransAspect} 切面，使 {@code @Trans} 方法级翻译生效。
 * <p>
 * 不传递 Spring Boot 版本；编译期以 Spring Boot 3.x API 为基线，运行期由应用方 classpath 决定实际版本，
 * 因此 Spring Boot 3.x 与 4.x 均可加载本配置。
 *
 * @author : LiXin
 * @date : 2026/12/22
 */
@AutoConfiguration
@ConditionalOnClass(ProceedingJoinPoint.class)
public class TransAutoConfiguration {

    /**
     * 注册 {@code @Trans} 翻译切面 Bean。
     *
     * @return 翻译切面实例
     */
    @Bean
    public TransAspect transAspect() {
        return new TransAspect();
    }
}
