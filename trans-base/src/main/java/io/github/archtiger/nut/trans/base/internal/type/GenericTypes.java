package io.github.archtiger.nut.trans.base.internal.type;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.util.HashMap;
import java.util.Map;

/**
 * 泛型实参解析工具：沿类与接口的继承链定位指定接口的参数化位置，把类型变量映射成运行时真实类型。
 * <p>
 * 本类位于 {@code internal} 子包，module-info 不导出，仅供同包内部类取用。
 * 绑定表以 {@link TypeVariable} 为键（含声明类身份），因此不同层级同名变量不会误绑，
 * 且绑定值逐级递归替换，支持多层桥接与接口继承。
 */
public final class GenericTypes {

    private static final int MAX_SUBSTITUTION_DEPTH = 16;

    private GenericTypes() {
    }

    /**
     * 沿 {@code type} 的类与接口继承链上溯，找到第一个参数化了 {@code target} 接口的位置，
     * 返回该接口的全部类型实参；找不到或目标未参数化时返回 {Object.class}。
     */
    public static Type[] findArguments(Class<?> type, Class<?> target) {
        final Type[] found = search(type, target, Map.of());
        return found != null ? found : new Type[]{Object.class};
    }

    /**
     * 把类型归一为运行时 Class：是 Class 直接返回，否则（类型变量、通配符、参数化类型）按 Object 处理。
     */
    public static Class<?> toClass(Type type) {
        return type instanceof Class<?> clazz ? clazz : Object.class;
    }

    /**
     * 解析字段泛型实参：{@code fieldType} 为字段的 {@code getGenericType()} 原始 Type，
     * {@code declaring} 为字段声明类，{@code type} 为运行时业务类。
     * <p>
     * {@link ParameterizedType}（如 {@code MutableValue<T>}）取其第一个实参，
     * {@link TypeVariable}（如抽象基类的 {@code T code} 字段）整体解析；
     * 映射失败（实参仍是变量或嵌套参数化类型）时按 Object 处理。
     */
    public static Class<?> resolveFieldArgument(Class<?> type, Class<?> declaring, Type fieldType) {
        if (fieldType instanceof ParameterizedType parameterized
                && parameterized.getRawType() instanceof Class<?>) {
            final Type[] args = parameterized.getActualTypeArguments();
            if (args.length > 0) {
                return toClass(resolveArgument(type, declaring, args[0]));
            }
            return Object.class;
        }
        return toClass(resolveArgument(type, declaring, fieldType));
    }

    /**
     * 把单个泛型实参整体替换为运行时 Class；仍是变量、通配符或参数化类型时返回 null，
     * 供调用方区分「显式 Object / 变量绑定到 Object」与「未实参化 / 嵌套参数化」。
     */
    public static Class<?> resolveFieldType(Class<?> type, Class<?> declaring, Type argument) {
        final Type resolved = resolveArgument(type, declaring, argument);
        return resolved instanceof Class<?> clazz ? clazz : null;
    }

    private static Type resolveArgument(Class<?> type, Class<?> declaring, Type argument) {
        return substitute(argument, superclassBindings(type, declaring));
    }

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
