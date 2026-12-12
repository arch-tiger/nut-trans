package io.github.archtiger.nut.trans.plan;

import io.github.archtiger.bytebean.core.FieldAccessors;
import io.github.archtiger.bytebean.core.support.model.Holder;
import io.github.archtiger.nut.trans.Translatable;
import io.github.archtiger.nut.trans.TransResolver;
import io.github.archtiger.nut.trans.spec.TransMeta;
import io.github.archtiger.nut.trans.spec.TransRegistry;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 翻译计划：一个类型全部翻译动作的执行序列。
 * <p>
 * 构建期读取注册表元数据，借 {@link FieldAccessors} 把字段名解析为统一索引并校验；
 * 执行期只按索引按策略读写，策略由声明端（TransMeta）指定，执行端不关心。
 * 同一类型的计划可被多个实例共享，构建结果不可变。
 *
 * @author : LiXin
 * @date : 2026/12/11
 */
public final class TransPlan {

    private final FieldAccessors accessors;
    private final TransAction[] actions;

    private TransPlan(FieldAccessors accessors, TransAction[] actions) {
        this.accessors = accessors;
        this.actions = actions;
    }

    /**
     * 对实例执行全部动作。策略由各动作声明端指定，执行端不关心。
     */
    public void apply(Translatable instance) {
        for (TransAction action : actions) {
            action.apply(accessors, instance);
        }
    }

    /**
     * 构建指定类型的计划；字段不可用或声明非法时立即抛出，不静默跳过。
     */
    public static TransPlan of(Class<? extends Translatable> type) {
        final Map<String, TransMeta<?, ?>> metas = TransRegistry.get(type);
        if (metas.isEmpty()) {
            return new TransPlan(null, new TransAction[0]);
        }

        final Holder<FieldAccessors> holder = FieldAccessors.of(type);
        if (holder.isEmpty()) {
            throw new IllegalStateException("No accessible field in " + type.getName());
        }
        final FieldAccessors accessors = holder.value();

        final List<TransAction> actions = new ArrayList<>(metas.size());
        for (TransMeta<?, ?> meta : metas.values()) {
            final int originIndex = accessors.getterIndexOfName(meta.originName());
            if (originIndex < 0) {
                throw new IllegalStateException(
                        "Origin field " + meta.originName() + " not found in " + type.getName());
            }
            final int targetIndex = accessors.setterIndexOfName(meta.targetName());
            if (targetIndex < 0) {
                throw new IllegalStateException(
                        "Target field " + meta.targetName() + " not writable in " + type.getName());
            }
            actions.add(new TransAction(originIndex, targetIndex, castResolver(meta.resolver()), meta.policy()));
        }
        return new TransPlan(accessors, actions.toArray(new TransAction[0]));
    }

    @SuppressWarnings("unchecked")
    private static TransResolver<Object, Object> castResolver(TransResolver<?, ?> resolver) {
        return (TransResolver<Object, Object>) resolver;
    }
}
