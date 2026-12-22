package io.github.archtiger.nut.trans.core;

import cn.hutool.core.lang.func.Func1;
import cn.hutool.core.lang.func.LambdaUtil;
import cn.hutool.core.util.ClassUtil;
import io.github.archtiger.nut.trans.base.Dict;
import io.github.archtiger.nut.trans.base.TransBinding;
import io.github.archtiger.nut.trans.base.TransPolicy;
import io.github.archtiger.nut.trans.base.TransResolver;
import io.github.archtiger.nut.trans.base.TransSource;
import io.github.archtiger.nut.trans.base.Translatable;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Objects;

/**
 * 翻译元数据：翻译关系的声明载体，绑定字段名对、解析器类型与执行策略。
 * <p>
 * record 自身不可变。两个工厂入口：Lambda 版（手动注册）和 Field 版（由 {@code BindingScanner} 从
 * 注解构建），执行端只消费这个 record，不关心来源。resolver 与 {@link TransBinding#resolver()} 同为
 * {@link Class}，执行期按类取唯一实例，避免同一解析器声明出多个实例。
 * <p>
 * originName / targetName 是**字段角色**，不绑定声明位置：
 * FORWARD 时从 originName 读码值、向 targetName 写译文；
 * REVERSE 时从 targetName 读译文、向 originName 写码值。
 */
public record TransMeta(
        // 码值字段名，FORWARD 读 / REVERSE 写。
        String originName,
        // 译文字段名，FORWARD 写 / REVERSE 读。
        String targetName,
        // 解析器类型，与 TransBinding#resolver 一致；执行期按类取实例。
        Class<? extends TransSource> resolver,
        // 执行策略，默认 FORWARD。
        TransPolicy policy
) {

    public TransMeta {
        Objects.requireNonNull(resolver, "resolver must not be null");
        if (!TransResolver.class.isAssignableFrom(resolver)
                && !(resolver.isEnum() && Dict.class.isAssignableFrom(resolver))) {
            throw new IllegalArgumentException("Invalid resolver key " + resolver.getName()
                    + ": expected TransResolver or enum implementing Dict");
        }
        if (policy == null) {
            policy = TransPolicy.FORWARD;
        }
    }

    /**
     * Lambda 版手动注册：两个 getter 引用确定 origin/target 字段，resolver 传实现类。
     * 沿继承链向上校验 targetName 能在 origin getter 的声明类或其祖先中找到。
     */
    public static <T extends Translatable> TransMeta of(
            Func1<T, ?> origin,
            Func1<T, ?> target,
            Class<? extends TransSource> resolver
    ) {
        return of(origin, target, resolver, TransPolicy.FORWARD);
    }

    public static <T extends Translatable> TransMeta of(
            Func1<T, ?> origin,
            Func1<T, ?> target,
            Class<? extends TransSource> resolver,
            TransPolicy policy
    ) {
        final Class<?> originDeclaring = ClassUtil.loadClass(
                LambdaUtil.resolve(origin).getImplClass());
        final String originName = LambdaUtil.getFieldName(origin);
        final String targetName = LambdaUtil.getFieldName(target);
        if (!isFieldReachable(originDeclaring, targetName)) {
            throw new IllegalArgumentException("Target field " + targetName
                    + " not reachable from " + originDeclaring.getName() + " (checked up to Object)");
        }
        return new TransMeta(originName, targetName, resolver, policy);
    }

    /**
     * 由 {@link TransBinding} 注解构建：Field 参数是"被写入的一方"（target），
     * {@link TransBinding#from()} 沿继承链向上查找 origin 字段，找不到即声明非法。
     * resolver 类型直接取注解的 {@link TransBinding#resolver()}。
     */
    public static TransMeta of(Field target) {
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
        if (!isFieldReachable(target.getDeclaringClass(), originName)) {
            throw new IllegalStateException("Origin field '" + originName
                    + "' declared on annotation of field '" + target.getName()
                    + "' not found in " + target.getDeclaringClass().getName()
                    + " or its ancestors (checked up to Object)");
        }
        return new TransMeta(originName, target.getName(), binding.resolver(), binding.policy());
    }

    /**
     * 从给定类沿继承链向上（含该类自身）查找指定名字的 declared 字段，
     * 找到返回 true，到 Object 仍未找到返回 false。
     */
    private static boolean isFieldReachable(Class<?> from, String fieldName) {
        if (fieldName == null || fieldName.isEmpty()) return false;
        for (Class<?> c = from; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (f.getName().equals(fieldName)) return true;
            }
        }
        return false;
    }
}
