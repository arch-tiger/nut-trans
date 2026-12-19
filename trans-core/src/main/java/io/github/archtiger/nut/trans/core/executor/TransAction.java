package io.github.archtiger.nut.trans.core.executor;

import io.github.archtiger.bytebean.core.FieldAccessors;
import io.github.archtiger.nut.trans.core.TransContext;
import io.github.archtiger.nut.trans.core.TransMeta;
import io.github.archtiger.nut.trans.core.Translatable;
import io.github.archtiger.nut.trans.core.policy.TransPolicy;
import io.github.archtiger.nut.trans.core.resolver.TransResolver;

import java.util.Objects;

/**
 * 翻译动作：单个字段对的码值读取与结果写入。
 * <p>
 * 索引由 {@link TransExecutor} 构建期解析为 int 以加速读写，resolver 与策略直接透传 {@link TransMeta}。
 * 只消费上下文：FORWARD 从快照查结果写 target，REVERSE 逐条反查写 origin。
 * 码值收集由执行器负责、批量解析由 {@link TransContext} 构造时完成，本类不生产上下文；不反射、不查注册表，仅包内可见。
 *
 * @author : LiXin
 * @date : 2026/12/11
 */
record TransAction(
        int originIndex,
        int targetIndex,
        TransMeta<?, ?> meta
) {

    TransAction {
        Objects.requireNonNull(meta, "meta must not be null");
    }

    /**
     * 解析方向是否为正向：FORWARD 查快照回填，REVERSE 逐条反查。
     */
    boolean forward() {
        return meta.policy() == TransPolicy.FORWARD;
    }

    /**
     * 回填阶段：FORWARD 从上下文快照取译文写入 target；REVERSE 读 target 逐条反查写入 origin。
     * 输入值为 null 时跳过；解析结果为 null 时写入 null。
     */
    @SuppressWarnings("unchecked")
    void apply(FieldAccessors accessors, Translatable instance, TransContext context) {
        if (forward()) {
            final Object code = accessors.get(originIndex, instance);
            if (code == null) {
                return;
            }
            accessors.set(targetIndex, instance, context.get(meta.resolver(), code));
        } else {
            final TransResolver<Object, Object> resolver = (TransResolver<Object, Object>) meta.resolver();
            final Object value = accessors.get(targetIndex, instance);
            if (value == null) {
                return;
            }
            accessors.set(originIndex, instance, resolver.reverseResolveOne(value));
        }
    }
}
