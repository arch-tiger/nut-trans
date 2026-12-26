package io.github.archtiger.nut.trans.base.internal.type;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.util.HashMap;
import java.util.Map;

/**
 * 泛型实参解析工具：沿继承链定位指定接口的参数化位置，把其类型变量映射成运行时真实类型。
 * <p>
 * 本类位于 {@code internal} 子包，module-info 不导出，仅供同包内部类取用。
 * 桥接形态（子类继承自参数化中间抽象类，如 {@code UserResolver extends BaseResolver<Long,String>}，
 * 而 {@code BaseResolver<K,V> implements TransResolver<K,V>}）也能正确解析：
 * 先在中间类上拿到占位符 (K, V)，再用子类声明的实参把占位符替换成具体类型。
 *
 * @author : LiXin
 * @date : 2026/12/23
 */
public final class GenericTypes {

    private GenericTypes() {
    }

    /**
     * 沿 {@code type} 的继承链上溯，找到第一个参数化了 {@code target} 接口的类，
     * 返回该接口的全部类型实参；找不到时返回 {Object.class}。
     * <p>
     * 实参若仍是类型变量，会沿子类链映射成运行时实参；最终仍是变量（未参数化）时保持变量，
     * 由调用方按 {@link #toClass(Type)} 归一为 {@code Object.class}。
     */
    public static Type[] findArguments(Class<?> type, Class<?> target) {
        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Type face : c.getGenericInterfaces()) {
                if (face instanceof ParameterizedType parameterized
                        && parameterized.getRawType() == target) {
                    return mapVariables(type, c, parameterized.getActualTypeArguments());
                }
            }
        }
        return new Type[]{Object.class};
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
     * 三类形态分别处理：
     * <ul>
     *   <li>{@link ParameterizedType}（如 {@code MutableValue<T>}）：取实参沿继承链映射类型变量；</li>
     *   <li>{@link TypeVariable}（如抽象基类的 {@code T code} 字段）：整体作为实参沿继承链映射；</li>
     *   <li>普通 {@link Class}：直接归一。</li>
     * </ul>
     * 映射失败（实参仍是变量或嵌套参数化类型）时按 Object 处理。
     */
    public static Class<?> resolveFieldArgument(Class<?> type, Class<?> declaring, Type fieldType) {
        if (fieldType instanceof ParameterizedType parameterized
                && parameterized.getRawType() instanceof Class<?>) {
            final Type[] mapped = mapVariables(type, declaring, parameterized.getActualTypeArguments());
            if (mapped.length > 0) {
                return toClass(mapped[0]);
            }
        }
        if (fieldType instanceof TypeVariable<?> variable) {
            final Type[] mapped = mapVariables(type, declaring, new Type[]{variable});
            if (mapped.length > 0) {
                return toClass(mapped[0]);
            }
        }
        return toClass(fieldType);
    }

    /**
     * 从 {@code type} 沿 superclass 链上溯到声明类 {@code declaring}，
     * 逐级收集「占位符名 → 实参」绑定，再替换 {@code arguments} 里的类型变量。
     */
    private static Type[] mapVariables(Class<?> type, Class<?> declaring, Type[] arguments) {
        final Map<String, Type> bindings = new HashMap<>();
        for (Class<?> c = type; c != null && c != declaring; c = c.getSuperclass()) {
            final Type superclass = c.getGenericSuperclass();
            if (superclass instanceof ParameterizedType parameterized
                    && parameterized.getRawType() == c.getSuperclass()) {
                final TypeVariable<?>[] params = c.getSuperclass().getTypeParameters();
                final Type[] args = parameterized.getActualTypeArguments();
                for (int i = 0; i < params.length && i < args.length; i++) {
                    bindings.putIfAbsent(params[i].getName(), args[i]);
                }
            }
        }
        final Type[] resolved = new Type[arguments.length];
        for (int i = 0; i < arguments.length; i++) {
            Type arg = arguments[i];
            if (arg instanceof TypeVariable<?> variable) {
                arg = bindings.getOrDefault(variable.getName(), arg);
            }
            resolved[i] = arg;
        }
        return resolved;
    }
}
