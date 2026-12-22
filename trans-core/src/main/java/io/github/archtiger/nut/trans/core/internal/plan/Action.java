package io.github.archtiger.nut.trans.core.internal.plan;

import io.github.archtiger.nut.trans.base.Translatable;

import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 翻译动作：单个字段对的编排，执行链上的消费执行器。
 * <p>
 * 只持有 {@link FieldBinding}——bytebean 字段读写（含方向与写字段名）已封装其中。
 * 本类不持有解析器、不认识方向、不碰 bytebean 细节、不解析、不反射、不查注册表。
 * {@link TranslationTask} 生产聚合集合与结果上下文，{@link #collectKeys} 把读出的输入并入传入的集合，
 * {@link #apply} 查传入的结果表后写回；本类只消费传入的数据并执行读写，仅模块内可见。
 *
 * @author : LiXin
 * @date : 2026/12/11
 */
public final class Action {

    private final FieldBinding binding;

    private Action(FieldBinding binding) {
        this.binding = Objects.requireNonNull(binding, "binding must not be null");
    }

    /**
     * 由执行器构建期调用：字段绑定的读/写索引与字段名由调用方已解析并校验合法。
     */
    static Action of(FieldBinding binding) {
        return new Action(binding);
    }

    /**
     * 单实例聚键：读输入并入调用方传入的聚合集合，null 输入跳过。
     * 集合归属的解析器与方向由生产方选定，本类不参与分组。
     */
    public void collectKeys(Translatable instance, Set<Object> keys) {
        final Object input = binding.read(instance);
        if (input != null) {
            keys.add(input);
        }
    }

    /**
     * 单实例回填：查调用方传入的结果表，命中才写；表为 null、输入为 null 或未命中时不写。
     *
     * @throws IllegalStateException 字段写入失败，异常信息带字段名
     */
    public void apply(Translatable instance, Map<Object, Object> table) {
        if (table == null) {
            return;
        }
        final Object input = binding.read(instance);
        if (input == null) {
            return;
        }
        final Object result = table.get(input);
        if (result != null) {
            binding.write(instance, result);
        }
    }
}
