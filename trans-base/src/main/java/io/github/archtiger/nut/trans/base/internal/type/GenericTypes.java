package io.github.archtiger.nut.trans.base.internal.type;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.util.HashMap;
import java.util.Map;

import org.jetbrains.annotations.ApiStatus;

/**
 * 泛型实参解析工具：沿类与接口的继承链定位指定接口的参数化位置，把类型变量映射成运行时真实类型。
 * <p>
 * 纯解析、无业务绑定：不判断字段类型、不拆容器实参、不做 K/V 兼容性校验——
 * 取哪个实参、如何使用是调用方的决策。本类只负责「把 {@link Type} 还原成能确定的运行时 {@link Class}」。
 * <p>
 * 本类位于 {@code internal} 子包，仅供库内取用。
 * 绑定表以 {@link TypeVariable} 为键（含声明类身份），因此不同层级同名变量不会误绑，
 * 且绑定值逐级递归替换，支持多层桥接与接口继承。
 *
 * @author : LiXin
 * @since : 2026/12/12
 */
@ApiStatus.Internal
public final class GenericTypes {

    /**
     * 递归替换的最大深度：类型变量链式绑定超过此深度即停止，防御环与超长桥接。
     */
    private static final int MAX_SUBSTITUTION_DEPTH = 16;

    private GenericTypes() {
    }

    /**
     * 沿 {@code type} 的类与接口继承链上溯，找到第一个参数化了 {@code target} 接口的位置，
     * 返回该接口的全部类型实参（已按绑定表替换变量）。
     * <p>
     * 找不到 {@code target}、或命中的 {@code target} 未参数化（raw 裸用）时返回 {@code {Object.class}}——
     * 后者表示「调用方应按 Object 处理」，而非异常。
     *
     * @param type   运行时业务类（沿其继承链上溯）
     * @param target 要定位的参数化接口（如 {@code TransResolver.class}、{@code Dict.class}）
     * @return 已替换变量的类型实参数组；未参数化时为 {@code {Object.class}}
     */
    public static Type[] findArguments(Class<?> type, Class<?> target) {
        final Type[] found = search(type, target, Map.of());
        return found != null ? found : new Type[]{Object.class};
    }

    /**
     * 把类型归一为运行时 Class：是 Class 直接返回，否则（类型变量、通配符、参数化类型）按 Object 处理。
     * <p>
     * 这是「宽松归一」——只要不是能确定的具体 Class，一律退化为 Object，不抛异常。
     *
     * @param type 待归一的任意类型
     * @return 能确定的运行时 Class，否则 {@code Object.class}
     */
    public static Class<?> toClass(Type type) {
        return type instanceof Class<?> clazz ? clazz : Object.class;
    }

    /**
     * 解析字段声明类型本身的运行时 Class。
     * <p>
     * {@code fieldType} 为字段的 {@code getGenericType()} 原始 Type，{@code declaring} 为字段声明类，
     * {@code type} 为运行时业务类。行为按字段形态分支：
     * <ul>
     *   <li>{@link Class}（如 {@code Integer code}）：直接返回；</li>
     *   <li>{@link ParameterizedType}（如 {@code MutableValue<T>}、{@code AtomicReference<Integer>}）：
     *       只归一原始类型，不取任何实参——取哪个实参是调用方的业务决策，本类不绑定；</li>
     *   <li>{@link TypeVariable}（如抽象基类的 {@code T code} 字段）：沿继承链替换为运行时实参；</li>
     *   <li>替换后仍不是 {@link Class}（未绑定变量、通配符、嵌套参数化）：返回 {@code null}，
     *       由调用方按「解不出具体 Class」处理（抛声明异常或显式 Object）。</li>
     * </ul>
     *
     * @param type      运行时业务类
     * @param declaring 字段声明类（替换变量时从该类向上绑定）
     * @param fieldType 字段声明类型
     * @return 字段的运行时 Class；解不出具体类型时返回 null
     */
    public static Class<?> resolveFieldClass(Class<?> type, Class<?> declaring, Type fieldType) {
        final Type resolved = resolveArgument(type, declaring, fieldType);
        if (resolved instanceof ParameterizedType parameterized
                && parameterized.getRawType() instanceof Class<?> raw) {
            return raw;
        }
        return resolved instanceof Class<?> clazz ? clazz : null;
    }

    /**
     * 把单个泛型实参整体替换为运行时 Class；仍是变量、通配符或参数化类型时返回 null。
     * <p>
     * 与 {@link #resolveFieldClass} 的区别：本方法不做「参数化类型取原始类型」的分支，
     * 只负责把实参替换成具体 Class，供调用方区分「显式 Object / 变量绑定到 Object」
     * 与「未实参化 / 嵌套参数化」。
     *
     * @param type      运行时业务类
     * @param declaring 声明该实参所属字段的类
     * @param argument  待替换的泛型实参（通常来自 {@code resolveFieldClass} 取出的 {@code MutableValue} 实参 T）
     * @return 替换后的运行时 Class；解不出时返回 null
     */
    public static Class<?> resolveFieldType(Class<?> type, Class<?> declaring, Type argument) {
        final Type resolved = resolveArgument(type, declaring, argument);
        return resolved instanceof Class<?> clazz ? clazz : null;
    }

    /**
     * 内部：把实参沿「运行时类 → 声明类」的继承链替换为真实类型。
     * 绑定表由 {@link #superclassBindings} 从运行时类逐层向上累积到声明类为止。
     */
    private static Type resolveArgument(Class<?> type, Class<?> declaring, Type argument) {
        return substitute(argument, superclassBindings(type, declaring));
    }

    /**
     * 内部：DFS 沿接口与父类链上溯，定位 {@code target} 的参数化位置。
     * <p>
     * 每下探一层先用 {@link #extend} 把当前层的类型变量绑定累积进绑定表；
     * 命中 {@code target} 时按绑定表替换其全部实参后返回；未命中且已到 Object 时返回 null。
     */
    private static Type[] search(Type current, Class<?> target, Map<TypeVariable<?>, Type> bindings) {
        final Class<?> raw = rawClass(current);
        if (raw == null || raw == Object.class) {
            return null;
        }
        final Map<TypeVariable<?>, Type> next = extend(bindings, raw, current);
        if (raw == target) {
            if (!(current instanceof ParameterizedType parameterized)) {
                return new Type[]{Object.class};
            }
            final Type[] args = parameterized.getActualTypeArguments();
            final Type[] resolved = new Type[args.length];
            for (int i = 0; i < args.length; i++) {
                resolved[i] = substitute(args[i], next);
            }
            return resolved;
        }
        for (Type face : raw.getGenericInterfaces()) {
            final Type[] found = search(face, target, next);
            if (found != null) {
                return found;
            }
        }
        final Type superclass = raw.getGenericSuperclass();
        return superclass == null ? null : search(superclass, target, next);
    }

    /**
     * 内部：取 {@link Type} 的原始 Class——Class 直返，参数化类型取其 rawType，其余返回 null。
     */
    private static Class<?> rawClass(Type type) {
        if (type instanceof Class<?> clazz) {
            return clazz;
        }
        if (type instanceof ParameterizedType parameterized
                && parameterized.getRawType() instanceof Class<?> clazz) {
            return clazz;
        }
        return null;
    }

    /**
     * 内部：把当前层（raw）的类型变量绑定累积进既有绑定表（putIfAbsent，已绑定的变量不被内层覆盖）。
     * 绑定值在写入前按既有绑定表替换一次，保证逐层映射连贯。
     */
    private static Map<TypeVariable<?>, Type> extend(Map<TypeVariable<?>, Type> bindings,
                                                     Class<?> raw, Type current) {
        if (!(current instanceof ParameterizedType parameterized)) {
            return bindings;
        }
        final TypeVariable<?>[] params = raw.getTypeParameters();
        final Type[] args = parameterized.getActualTypeArguments();
        final Map<TypeVariable<?>, Type> next = new HashMap<>(bindings);
        for (int i = 0; i < params.length && i < args.length; i++) {
            next.putIfAbsent(params[i], substitute(args[i], bindings));
        }
        return next;
    }

    /**
     * 内部：从运行时类逐层向上走到声明类，把每层参数化父类的「变量 → 实参」累积成绑定表。
     * 仅处理直接父类（不处理接口），用于字段变量替换；命中声明类即停止，不下沉到子类。
     */
    private static Map<TypeVariable<?>, Type> superclassBindings(Class<?> type, Class<?> declaring) {
        final Map<TypeVariable<?>, Type> bindings = new HashMap<>();
        for (Class<?> c = type; c != null && c != declaring; c = c.getSuperclass()) {
            final Type superclass = c.getGenericSuperclass();
            if (superclass instanceof ParameterizedType parameterized
                    && parameterized.getRawType() == c.getSuperclass()) {
                final TypeVariable<?>[] params = c.getSuperclass().getTypeParameters();
                final Type[] args = parameterized.getActualTypeArguments();
                for (int i = 0; i < params.length && i < args.length; i++) {
                    bindings.putIfAbsent(params[i], substitute(args[i], bindings));
                }
            }
        }
        return bindings;
    }

    /**
     * 内部：把类型变量沿绑定表链式替换成最终类型；遇到未绑定、自绑定或超过
     * {@link #MAX_SUBSTITUTION_DEPTH} 深度即停止，返回当前已解析到的类型。
     */
    private static Type substitute(Type type, Map<TypeVariable<?>, Type> bindings) {
        Type current = type;
        for (int i = 0; i < MAX_SUBSTITUTION_DEPTH && current instanceof TypeVariable<?> variable; i++) {
            final Type bound = bindings.get(variable);
            if (bound == null || bound == current) {
                break;
            }
            current = bound;
        }
        return current;
    }
}
