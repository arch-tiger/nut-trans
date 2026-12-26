package io.github.archtiger.nut.trans.core.internal.plan;

import io.github.archtiger.bytebean.core.FieldAccessors;
import io.github.archtiger.nut.trans.base.TransResolver;
import io.github.archtiger.nut.trans.base.Translatable;
import io.github.archtiger.nut.trans.core.internal.decl.TransDeclaration;

import java.util.*;

/**
 * Action 构建器：输入已注册的 TransDeclaration 列表与对应类型的 FieldAccessors，
 * 做构建期校验并产出按解析器身份分组、组内按方向分开的不可变动作表。
 * <p>
 * 本类只负责"校验 + 构建"，不接触注册表、不触发注解扫描、不持有缓存：
 * 构建是冷路径，结果由 Executor 的 ClassValue 缓存复用。解析器实例在此按声明的类解析，
 * 方向在此编码进分组，二者都不进 Action——Action 只按传入的集合与表做读写。
 * 校验集中在此：读/写字段的 getter/setter 索引必须可用；origin 与 target 不得是同一字段；
 * 同一写字段不得被多条声明共享；同一字段不得既是一条声明的写入目标又是另一条的读取源
 * （否则结果依赖动作执行顺序）。
 *
 * @author : LiXin
 * @date : 2026-12-21
 */
public final class ActionCompiler {

    private ActionCompiler() {
    }

    /**
     * 把已注册的声明列表编译成按解析器分组的动作表。
     *
     * @param type      业务类型，仅用于拼异常消息
     * @param accessors 该类型的字段访问器，已确认可用
     * @param metas     已注册的声明列表（可能为空）
     * @return 解析器实例 → 该方向的动作数组，身份语义、组内保持声明顺序；metas 为空时返回空表
     * @throws IllegalStateException 任一声明的字段索引不可用、同字段冲突或读写交叉
     */
    static Map<TransResolver<?, ?>, ResolverActions> compile(Class<? extends Translatable> type,
                                                             FieldAccessors accessors,
                                                             Collection<TransDeclaration> metas) {
        if (metas.isEmpty()) {
            return Collections.emptyMap();
        }
        // 校验登记区：读/写索引的冲突检测状态，循环结束后再做读写交叉校验
        Map<Integer, String> writes = new HashMap<>(metas.size());
        Set<Integer> reads = new HashSet<>(metas.size());
        // 分组构建区：按解析器身份累积动作，循环结束后冻结
        Map<TransResolver<?, ?>, Builder> grouped = new IdentityHashMap<>(metas.size());

        for (TransDeclaration meta : metas) {
            CompiledAction action = compileOne(type, accessors, meta, writes, reads);
            action.addTo(grouped);
        }
        checkReadWriteCross(type, writes, reads);
        return freeze(grouped);
    }

    /**
     * 编译单条声明：按方向解析读/写字段名 → 校验字段索引 → 校验类型兼容 → 构建动作。
     * 返回的 {@link CompiledAction} 携带解析器与方向，由调用方按解析器分组。
     */
    private static CompiledAction compileOne(Class<? extends Translatable> type,
                                             FieldAccessors accessors,
                                             TransDeclaration meta,
                                             Map<Integer, String> writes,
                                             Set<Integer> reads) {
        // 步骤1：按方向解析读/写字段名与角色名（异常消息用）
        DirectionBinding binding = DirectionBinding.of(meta);
        boolean readContainer = binding.reverse() ? meta.targetValueContainer() : meta.originValueContainer();
        boolean writeContainer = binding.reverse() ? meta.originValueContainer() : meta.targetValueContainer();
        // 步骤2：校验字段索引（getter/setter 可用、不同槽位、写不冲突、登记读）
        FieldIndexes indexes = validateFieldIndexes(type, accessors, binding, writeContainer, writes, reads);
        // 步骤3：按声明类解析唯一解析器实例
        TransResolver<?, ?> resolver = TransResolver.get(meta.resolver());
        // 步骤4：校验字段类型与解析器 K/V 兼容
        validateTypeCompatibility(meta, resolver);
        // 步骤5：构建动作；写字段声明类型按方向取（正向 target、反向 origin），供回填拆箱基本类型
        Class<?> writeType = binding.reverse() ? meta.originType() : meta.targetType();
        Action action = Action.of(new FieldBinding(accessors, indexes.readIndex(), indexes.writeIndex(),
                binding.writeName(), writeType, readContainer, writeContainer));
        return new CompiledAction(action, resolver, binding.reverse());
    }

    /**
     * 方向绑定：按 forward 解析读/写字段名与角色名，供后续索引校验与异常消息使用。
     */
    private record DirectionBinding(boolean reverse, String readName, String writeName,
                                    String readRole, String writeRole) {
        static DirectionBinding of(TransDeclaration meta) {
            boolean reverse = !meta.forward();
            String readName = reverse ? meta.targetName() : meta.originName();
            String writeName = reverse ? meta.originName() : meta.targetName();
            String readRole = reverse ? "Target" : "Origin";
            String writeRole = reverse ? "Origin" : "Target";
            return new DirectionBinding(reverse, readName, writeName, readRole, writeRole);
        }
    }

    /**
     * 字段索引：读字段的 getter 索引与写字段的 setter 索引，已通过可用性与冲突校验。
     */
    private record FieldIndexes(int readIndex, int writeIndex) {
    }

    /**
     * 校验字段索引：读 getter 可用、写索引可用、二者不同槽位、写不被多条声明共享，并登记读索引。
     * MutableValue 容器字段通过 getter 取容器引用后原地写入，不要求字段可写。
     */
    private static FieldIndexes validateFieldIndexes(Class<? extends Translatable> type,
                                                     FieldAccessors accessors,
                                                     DirectionBinding binding,
                                                     boolean writeContainer,
                                                     Map<Integer, String> writes,
                                                     Set<Integer> reads) {
        // 读索引恒取 getter；普通字段的写索引取 setter，容器字段的写索引取 getter（读容器引用）。
        // 不可写字段的 setter 索引为 -1，直接据此判不可写，无需另加校验层。
        int readIndex = accessors.getterIndexOfName(binding.readName());
        if (readIndex < 0) {
            throw new IllegalStateException(
                    binding.readRole() + " field " + binding.readName() + " not found in " + type.getName());
        }
        int writeIndex = writeContainer
                ? accessors.getterIndexOfName(binding.writeName())
                : accessors.setterIndexOfName(binding.writeName());
        if (writeIndex < 0) {
            throw new IllegalStateException(
                    binding.writeRole() + " field " + binding.writeName() + " not writable in " + type.getName());
        }
        if (readIndex == writeIndex) {
            throw new IllegalStateException(
                    "Origin and target must differ: " + binding.readName() + " in " + type.getName());
        }
        if (writes.putIfAbsent(writeIndex, binding.writeName()) != null) {
            throw new IllegalStateException(
                    "Field " + binding.writeName() + " written by more than one declaration in " + type.getName());
        }
        // reads 只登记索引：同一读索引被多个 action 复用时合法存在，cross-check 只关心索引存在性
        reads.add(readIndex);
        return new FieldIndexes(readIndex, writeIndex);
    }

    /**
     * 字段有效值类型与解析器 K/V 兼容校验：origin 类型必须可赋值给 K，target 类型必须可赋值给 V。
     * 比对前两侧各做一次归一化：基本类型映射为其包装类，允许 int 与 Integer 等互认；
     * MutableValue 字段取 T；解析器未参数化时 keyType/valueType 返回 Object，等于放行。
     */
    private static void validateTypeCompatibility(TransDeclaration meta, TransResolver<?, ?> resolver) {
        final Class<?> keyType = wrap(resolver.keyType());
        final Class<?> valueType = wrap(resolver.valueType());
        if (!keyType.isAssignableFrom(wrap(meta.originType()))) {
            throw new IllegalStateException("Origin field " + meta.originName() + " of type "
                    + meta.originType().getName() + " is not assignable to resolver key type "
                    + resolver.keyType().getName() + " of " + meta.resolver().getName()
                    + " in " + meta.targetName());
        }
        if (!valueType.isAssignableFrom(wrap(meta.targetType()))) {
            throw new IllegalStateException("Target field " + meta.targetName() + " of type "
                    + meta.targetType().getName() + " is not assignable to resolver value type "
                    + resolver.valueType().getName() + " of " + meta.resolver().getName()
                    + " in " + meta.originName());
        }
    }

    /**
     * 归一化类型：基本类型映射为其包装类，其余原样返回；仅用于类型兼容比对，不改写字段元数据。
     */
    private static Class<?> wrap(Class<?> type) {
        if (!type.isPrimitive() || type == void.class) {
            return type;
        }
        if (type == int.class) return Integer.class;
        if (type == long.class) return Long.class;
        if (type == double.class) return Double.class;
        if (type == float.class) return Float.class;
        if (type == boolean.class) return Boolean.class;
        if (type == byte.class) return Byte.class;
        if (type == char.class) return Character.class;
        return Short.class;
    }

    /**
     * 读写交叉校验：某字段被一条声明写入、同时被另一条读取时，结果依赖动作执行顺序，判声明非法。
     */
    private static void checkReadWriteCross(Class<? extends Translatable> type,
                                            Map<Integer, String> writes,
                                            Set<Integer> reads) {
        writes.forEach((index, field) -> {
            if (reads.contains(index)) {
                throw new IllegalStateException("Field " + field + " written by one declaration and read by "
                        + "another, so the result depends on action order: " + type.getName());
            }
        });
    }

    /**
     * 冻结分组：把每个解析器名下的 Builder 转成不可变的 ResolverActions，包一层不可变 Map。
     */
    private static Map<TransResolver<?, ?>, ResolverActions> freeze(
            Map<TransResolver<?, ?>, Builder> grouped) {
        Map<TransResolver<?, ?>, ResolverActions> frozen = new IdentityHashMap<>(grouped.size());
        grouped.forEach((resolver, builder) -> frozen.put(resolver, builder.freeze()));
        return Collections.unmodifiableMap(frozen);
    }

    /**
     * 单条声明编译后的产物：动作本体 + 分组所需的解析器与方向。
     * 作用是把"构建动作"与"按解析器分组"两步解耦，让 compileOne 不必直接操作分组 Map。
     */
    private record CompiledAction(Action action, TransResolver<?, ?> resolver, boolean reverse) {
        void addTo(Map<TransResolver<?, ?>, Builder> grouped) {
            Builder builder = grouped.computeIfAbsent(resolver, r -> new Builder());
            (reverse ? builder.reverse : builder.forward).add(action);
        }
    }

    private static final class Builder {
        private final List<Action> forward = new ArrayList<>(4);
        private final List<Action> reverse = new ArrayList<>(4);

        ResolverActions freeze() {
            return new ResolverActions(forward.toArray(new Action[0]), reverse.toArray(new Action[0]));
        }
    }
}
