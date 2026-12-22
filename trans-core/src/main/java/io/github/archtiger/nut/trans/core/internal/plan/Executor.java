package io.github.archtiger.nut.trans.core.internal.plan;

import io.github.archtiger.bytebean.core.FieldAccessors;
import io.github.archtiger.nut.trans.base.TransResolver;
import io.github.archtiger.nut.trans.base.Translatable;
import io.github.archtiger.nut.trans.core.internal.decl.BindingScanner;
import io.github.archtiger.nut.trans.core.internal.decl.TransDeclarationRegistry;

import java.util.*;

/**
 * 按类型缓存的执行计划：持有按解析器身份分组、组内按方向分开的动作表，供任务读取。
 * <p>
 * 首次 {@link #get} 时由 {@link BindingScanner} 补齐注解注册、由 {@link ActionCompiler} 校验并编译；
 * 解析器与方向在此按声明解析并编码进分组，字段访问器随读/写索引封装在 {@link FieldBinding} 中由 {@link Action} 持有。
 * 本类不参与任务编排，分组、聚键与回填由
 * {@link io.github.archtiger.nut.trans.core.internal.task.TranslationTask} 驱动 {@link Action} 完成。
 * 同一类型的执行器由本类的 {@code ClassValue} 缓存并被多个实例共享，构建结果不可变。
 *
 * @author : LiXin
 * @date : 2026/12/11
 */
public final class Executor {

    private static final ClassValue<Executor> CACHE = new ClassValue<>() {
        @Override
        @SuppressWarnings("unchecked")
        protected Executor computeValue(Class<?> type) {
            return build((Class<? extends Translatable>) type);
        }
    };

    /**
     * 构建期按解析器身份分组、组内按方向分开，之后只读。
     */
    private final Map<TransResolver<?, ?>, ActionCompiler.ResolverActions> actionsByResolver;

    private Executor(Map<TransResolver<?, ?>, ActionCompiler.ResolverActions> actionsByResolver) {
        this.actionsByResolver = actionsByResolver;
    }

    /**
     * 获取指定类型的执行器；首次获取时确保注解扫描完成、调用编译构建，字段不可用或声明非法时立即抛出。
     */
    public static Executor get(Class<? extends Translatable> type) {
        return CACHE.get(type);
    }

    /**
     * 本类动作涉及的解析器，按身份区分；供调用方分组时只读遍历。
     */
    public Set<TransResolver<?, ?>> resolvers() {
        return actionsByResolver.keySet();
    }

    /**
     * 指定解析器名下的动作，按方向分开；只读。
     */
    public ActionCompiler.ResolverActions actionsOf(TransResolver<?, ?> resolver) {
        return actionsByResolver.get(resolver);
    }

    private static Executor build(Class<? extends Translatable> type) {
        BindingScanner.scanIfNeeded(type);
        final Optional<FieldAccessors> holder = FieldAccessors.of(type);
        if (holder.isEmpty()) {
            throw new IllegalStateException("No accessible field in " + type.getName());
        }
        final FieldAccessors accessors = holder.get();
        return new Executor(ActionCompiler.compile(type, accessors, TransDeclarationRegistry.get(type).values()));
    }
}
