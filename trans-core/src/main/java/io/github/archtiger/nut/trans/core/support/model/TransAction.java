package io.github.archtiger.nut.trans.core.support.model;

import io.github.archtiger.bytebean.core.FieldAccessors;
import io.github.archtiger.nut.trans.core.TransContext;
import io.github.archtiger.nut.trans.core.TransExecutor;
import io.github.archtiger.nut.trans.core.Translatable;
import io.github.archtiger.nut.trans.core.policy.TransPolicy;

import java.util.Objects;

/**
 * 翻译动作：单个字段对的码值读取与结果写入。
 * <p>
 * 索引由 {@link TransExecutor} 构建期解析为 int 以加速读写，resolver 与策略直接透传 {@link TransMeta}。
 * 只消费上下文：FORWARD 查正向快照写 target，REVERSE 查反向快照写 origin。
 * 待解析键由执行器收集、批量解析由 {@link TransContext} 构造时完成，本类不生产上下文；不反射、不查注册表，仅包内可见。
 *
 * @author : LiXin
 * @date : 2026/12/11
 */
public record TransAction(
        int originIndex,
        int targetIndex,
        TransMeta<?, ?> meta
) {

    public TransAction {
        Objects.requireNonNull(meta, "meta must not be null");
    }

    /**
     * 解析方向是否为正向：FORWARD 查正向表回填，REVERSE 查反向表回填。
     */
    public boolean forward() {
        return meta.policy() == TransPolicy.FORWARD;
    }

    /**
     * 回填阶段：FORWARD 从正向快照取译文写入 target；REVERSE 从反向快照取码值写入 origin。
     * 输入值为 null 时跳过；解析结果为 null（含未命中）时不写，保留字段原值。
     *
     * @throws IllegalStateException 字段写入失败，异常信息带字段名
     */
    public void apply(FieldAccessors accessors, Translatable instance, TransContext context) {
        if (forward()) {
            final Object code = accessors.get(originIndex, instance);
            if (code == null) {
                return;
            }
            final Object translated = context.getValueByKey(meta.resolver(), code);
            if (translated == null) {
                return;
            }
            write(accessors, targetIndex, instance, translated, meta.targetName());
        } else {
            final Object value = accessors.get(targetIndex, instance);
            if (value == null) {
                return;
            }
            final Object code = context.getKeyByValue(meta.resolver(), value);
            if (code == null) {
                return;
            }
            write(accessors, originIndex, instance, code, meta.originName());
        }
    }

    private void write(FieldAccessors accessors, int index, Translatable instance, Object value, String field) {
        try {
            accessors.set(index, instance, value);
        } catch (RuntimeException e) {
            throw new IllegalStateException(
                    "Failed to write field " + field + " of " + instance.getClass().getName()
                            + ": " + e.getMessage(), e);
        }
    }
}
