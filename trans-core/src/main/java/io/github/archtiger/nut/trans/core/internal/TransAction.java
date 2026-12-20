package io.github.archtiger.nut.trans.core.internal;

import io.github.archtiger.bytebean.core.FieldAccessors;
import io.github.archtiger.nut.trans.core.TransMeta;
import io.github.archtiger.nut.trans.core.TransResolver;
import io.github.archtiger.nut.trans.core.Translatable;
import io.github.archtiger.nut.trans.core.policy.TransPolicy;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 翻译动作：单个字段对的码值读取与结果写入。
 * <p>
 * 索引由 {@link TransExecutor} 构建期解析为 int 以加速读写；方向与解析器在构建期一并展开成本地字段，
 * 回填与收集逐动作只读字段，不再回溯 {@link TransMeta}。
 * 只消费上下文：FORWARD 查正向快照写 target，REVERSE 查反向快照写 origin。
 * 待解析键由执行器收集、批量解析由 {@link TransContext} 构造时完成，本类不生产上下文；不反射、不查注册表，仅包内可见。
 *
 * @author : LiXin
 * @date : 2026/12/11
 */
final class TransAction {

    private final int originIndex;
    private final int targetIndex;
    private final TransMeta<?, ?> meta;
    private final TransResolver<?, ?> resolver;
    private final boolean forward;

    TransAction(int originIndex, int targetIndex, TransMeta<?, ?> meta) {
        this.originIndex = originIndex;
        this.targetIndex = targetIndex;
        this.meta = Objects.requireNonNull(meta, "meta must not be null");
        this.resolver = meta.resolver();
        this.forward = meta.policy() == TransPolicy.FORWARD;
    }

    int originIndex() {
        return originIndex;
    }

    int targetIndex() {
        return targetIndex;
    }

    TransResolver<?, ?> resolver() {
        return resolver;
    }

    /**
     * 解析方向是否为正向：FORWARD 查正向表回填，REVERSE 查反向表回填。
     */
    boolean forward() {
        return forward;
    }

    /**
     * 单对象回填：从上下文快照取结果写字段；输入为 null 或未命中时不写，保留字段原值。
     */
    void apply(FieldAccessors accessors, Translatable instance, TransContext context) {
        if (forward) {
            final Object code = accessors.get(originIndex, instance);
            if (code == null) {
                return;
            }
            final Object translated = context.getValueByKey(resolver, code);
            if (translated != null) {
                write(accessors, targetIndex, instance, translated, meta.targetName());
            }
        } else {
            final Object value = accessors.get(targetIndex, instance);
            if (value == null) {
                return;
            }
            final Object code = context.getKeyByValue(resolver, value);
            if (code != null) {
                write(accessors, originIndex, instance, code, meta.originName());
            }
        }
    }

    /**
     * 段内回填：结果表按动作取一次后逐对象复用，对象循环里只剩字段读写与一次表查找。
     * 该方向没有已解析表时整段零动作；输入为 null 或未命中时不写，保留字段原值。
     *
     * @throws IllegalStateException 字段写入失败，异常信息带字段名
     */
    void applySegment(FieldAccessors accessors, List<? extends Translatable> list, int from, int to,
                      TransContext context) {
        if (forward) {
            final Map<Object, Object> table = context.forwardTable(resolver);
            if (table == null) {
                return;
            }
            for (int i = from; i < to; i++) {
                final Translatable instance = list.get(i);
                final Object code = accessors.get(originIndex, instance);
                if (code == null) {
                    continue;
                }
                final Object translated = table.get(code);
                if (translated != null) {
                    write(accessors, targetIndex, instance, translated, meta.targetName());
                }
            }
        } else {
            final Map<Object, Object> table = context.reverseTable(resolver);
            if (table == null) {
                return;
            }
            for (int i = from; i < to; i++) {
                final Translatable instance = list.get(i);
                final Object value = accessors.get(targetIndex, instance);
                if (value == null) {
                    continue;
                }
                final Object code = table.get(value);
                if (code != null) {
                    write(accessors, originIndex, instance, code, meta.originName());
                }
            }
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
