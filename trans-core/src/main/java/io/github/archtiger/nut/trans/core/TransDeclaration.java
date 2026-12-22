package io.github.archtiger.nut.trans.core;

import cn.hutool.core.lang.func.Func1;
import cn.hutool.core.lang.func.LambdaUtil;
import io.github.archtiger.nut.trans.base.TransBinding;
import io.github.archtiger.nut.trans.base.TransPolicy;
import io.github.archtiger.nut.trans.base.TransSource;
import io.github.archtiger.nut.trans.base.Translatable;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Objects;

/**
 * 翻译声明：单条字段级翻译关系，绑定码值字段名、目标字段名、解析器类型与执行策略。
 * <p>
 * record 自身不可变。两个工厂入口：Lambda 版（手动注册）和 Field 版（由 {@code BindingScanner} 从
 * 注解构建），执行端只消费这个 record，不关心来源。resolver 与 {@link TransBinding#resolver()} 同为
 * {@link Class}，执行期按类取唯一实例，避免同一解析器声明出多个实例。
 * <p>
 * originName / targetName 是**字段角色**，不绑定声明位置：
 * FORWARD 时从 originName 读码值、向 targetName 写译文；
 * REVERSE 时从 targetName 读译文、向 originName 写码值。
 */
public record TransDeclaration(
        // 码值字段名，FORWARD 读 / REVERSE 写。
        String originName,
        // 译文字段名，FORWARD 写 / REVERSE 读。
        String targetName,
        // 解析器类型，与 TransBinding#resolver 一致；执行期按类取实例。
        Class<? extends TransSource> resolver,
        // 执行策略，默认 FORWARD。
        TransPolicy policy
) {

    public TransDeclaration {
        Objects.requireNonNull(resolver, "resolver must not be null");
        if (policy == null) {
            policy = TransPolicy.FORWARD;
        }
    }

    /**
     * Lambda 版手动注册：两个 getter 引用确定 origin/target 字段，resolver 传实现类。
     * 沿继承链向上校验 targetName 能在 origin getter 的声明类或其祖先中找到。
     */
    public static <T extends Translatable> TransDeclaration of(
            Func1<T, ?> origin,
            Func1<T, ?> target,
            Class<? extends TransSource> resolver
    ) {
        return of(origin, target, resolver, TransPolicy.FORWARD);
    }

    public static <T extends Translatable> TransDeclaration of(
            Func1<T, ?> origin,
            Func1<T, ?> target,
            Class<? extends TransSource> resolver,
            TransPolicy policy
    ) {
        final Class<?> originDeclaring = LambdaUtil.getRealClass(origin);
        final String originName = LambdaUtil.getFieldName(origin);
        final String targetName = LambdaUtil.getFieldName(target);
        requireFieldReachable(originDeclaring, targetName, "Target");
        return new TransDeclaration(originName, targetName, resolver, policy);
    }

    /**
     * 由 {@link TransBinding} 注解构建：Field 参数是"被写入的一方"（target），
     * {@link TransBinding#from()} 沿继承链向上查找 origin 字段，找不到即声明非法。
     * resolver 类型直接取注解的 {@link TransBinding#resolver()}。
     */
    public static TransDeclaration of(Field target) {
        final TransBinding binding = target.getAnnotation(TransBinding.class);
        if (binding == null) {
            throw new IllegalArgumentException(TransBinding.class.getName() + " missing on " + target.getName());
        }
        if (Modifier.isStatic(target.getModifiers())) {
            throw new IllegalStateException(
                    TransBinding.class.getName() + " field " + target.getName()
                            + " in " + target.getDeclaringClass().getName() + " must not be static");
        }
        final String originName = binding.from();
        requireFieldReachable(target.getDeclaringClass(), originName, "Origin");
        return new TransDeclaration(originName, target.getName(), binding.resolver(), binding.policy());
    }

    /**
     * 校验字段能从给定类沿继承链向上找到，缺失即抛声明非法异常。
     * role 取 Target / Origin，用于拼统一的消息。
     */
    private static void requireFieldReachable(Class<?> from, String fieldName, String role) {
        if (isFieldMissing(from, fieldName)) {
            throw new IllegalStateException(role + " field " + fieldName
                    + " not reachable from " + from.getName() + " (checked up to Object)");
        }
    }

    /**
     * 判断给定类沿继承链向上（含该类自身）是否找不到指定名字的 declared 字段。
     * 字段名为 null 或空时视为缺失；到 Object 仍未找到返回 true。
     */
    private static boolean isFieldMissing(Class<?> from, String fieldName) {
        if (fieldName == null || fieldName.isEmpty()) return true;
        for (Class<?> c = from; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (f.getName().equals(fieldName)) return false;
            }
        }
        return true;
    }
}
