package io.github.archtiger.nut.trans.base;

import io.github.archtiger.nut.trans.base.internal.DictResolver;
import io.github.archtiger.nut.trans.base.internal.TransResolverCache;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * 翻译解析器：把码值解析成译文数据。
 * <p>
 * 实现类可直接实例化，或用 {@link #register(Class, Supplier)} 按需创建并复用。
 *
 * @author : LiXin
 * @date : 2026/12/11
 */
public non-sealed interface TransResolver<K, V> extends TransSource {

    /**
     * 获取解析器实例：字典类型首次取用时按类建索引并注册，其余类型须先注册。
     * 常规用法是 {@code TransResolver.get(StatusDict.class)}。
     *
     * @throws IllegalStateException 该类型未注册且非字典类型
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    static <R extends TransResolver<?, ?>> R get(Class<? extends TransSource> key) {
        Objects.requireNonNull(key, "key must not be null");
        final TransResolver<?, ?> resolver = TransResolverCache.get(key);
        if (resolver != null) {
            return (R) resolver;
        }
        if (Dict.class.isAssignableFrom(key)) {
            return (R) DictResolver.of((Class) key);
        }
        throw new IllegalStateException("Resolver " + key.getName() + " not registered");
    }

    /**
     * 获取已注册的解析器实例；未注册时用工厂创建并注册。
     * <p>
     * key 必须是解析器类或字典枚举；已注册时直接返回现有实例，不调用工厂。
     *
     * @throws NullPointerException key、factory 为 null，或工厂返回 null
     */
    @SuppressWarnings("unchecked")
    static <R extends TransResolver<?, ?>> R register(Class<? extends TransSource> key, Supplier<R> factory) {
        Objects.requireNonNull(key, "key must not be null");
        Objects.requireNonNull(factory, "factory must not be null");
        return (R) TransResolverCache.register(key, factory);
    }

    /**
     * 批量解析；未命中的码值不出现在结果中。入参集合的迭代顺序不作保证，实现不得依赖顺序。
     * 返回值由框架按引用持有至本次任务结束：框架只丢弃引用、不修改其内容，也不要求返回副本；
     * 实现须保证该 Map 在任务期间不被自身或其他线程改动，若复用内部缓存，应返回不可变视图或副本；
     * 正向与反向两次调用须返回不同的 Map 实例，不得共用同一对象。
     */
    Map<K, V> resolveAll(Collection<K> codes);

    /**
     * 解析单个码值；无对应译文时返回 null。
     */
    default V resolveOne(K code) {
        return resolveAll(Collections.singleton(code)).get(code);
    }

    /**
     * 批量反向解析；默认不支持反向，由实现类按需覆盖。入参集合的迭代顺序不作保证，实现不得依赖顺序。
     * 返回值所有权与任务期约束同 {@link #resolveAll(Collection)}。
     */
    default Map<V, K> reverseResolveAll(Collection<V> values) {
        throw new UnsupportedOperationException(
                getClass().getName() + " does not support reverse translation");
    }

    /**
     * 反向解析单个译文；无对应码值时返回 null。
     */
    default K reverseResolveOne(V value) {
        return reverseResolveAll(Collections.singleton(value)).get(value);
    }

    /**
     * 本解析器 K（码值）的运行时真实类型。
     * <p>
     * 沿实现类的继承链上溯，找到 {@code TransResolver<K, V>} 这个参数化接口的位置，
     * 取其第一个类型实参；桥接形态（子类继承自参数化中间抽象类）也能正确解析。
     * 解不出时按 Object 处理。结果按实现类 ClassValue 缓存，反射只跑一次。
     */
    default Class<?> keyType() {
        return ResolverTypes.get(getClass())[0];
    }

    /**
     * 本解析器 V（译文）的运行时真实类型。语义同 {@link #keyType()}，取第二个类型实参。
     */
    default Class<?> valueType() {
        return ResolverTypes.get(getClass())[1];
    }

    /**
     * 解析器 K/V 类型的 ClassValue 缓存：按实现类缓存一份 {keyType, valueType}，
     * 反射解析只跑一次，后续每次 keyType()/valueType() 是一次数组读取。
     */
    ClassValue<Class<?>[]> ResolverTypes = new ClassValue<>() {
        @Override
        protected Class<?>[] computeValue(Class<?> type) {
            final Type[] arguments = findTransResolverArguments(type);
            final Class<?> key = resolveClass(arguments[0]);
            final Class<?> value = resolveClass(arguments[1]);
            return new Class<?>[]{key, value};
        }
    };

    /**
     * 沿继承链上溯找 {@code TransResolver} 的参数化 type，返回其两个类型实参；
     * 找不到时返回两个 Object.class 占位。
     * <p>
     * 桥接形态（如 {@code class UserResolver extends BaseResolver<Long, String>}，
     * 而 {@code BaseResolver<K,V> implements TransResolver<K,V>}）也能正确解析：
     * 先在 BaseResolver 上拿到 {@code TransResolver<K,V>} 的占位符 (K, V)，
     * 再用 UserResolver 声明的 {@code BaseResolver<Long,String>} 把占位符映射成实参。
     */
    private static Type[] findTransResolverArguments(Class<?> type) {
        // 沿类继承链上溯，找到第一个实现了 TransResolver（含参数化）的类
        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Type iface : c.getGenericInterfaces()) {
                if (iface instanceof ParameterizedType parameterized
                        && parameterized.getRawType() == TransResolver.class) {
                    // 拿到占位符 (K, V)，再沿当前 c 到 type 的 superclass 链映射成实参
                    return mapTypeVariables(type, c, parameterized.getActualTypeArguments());
                }
            }
        }
        return new Type[]{Object.class, Object.class};
    }

    /**
     * 把 TransResolver 上的类型变量（如 K, V）沿子类链映射成具体类型。
     * 例如 c = BaseResolver、type = UserResolver：
     * BaseResolver 上 TransResolver 的实参是 (K, V)，
     * UserResolver.getGenericSuperclass() = BaseResolver<Long, String>，
     * 据此把 K→Long、V→String。
     */
    private static Type[] mapTypeVariables(Class<?> type, Class<?> declaring, Type[] arguments) {
        // 从 type 沿 superclass 链上溯到 declaring，收集每一步的实参映射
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
        // 用 bindings 替换 arguments 中的类型变量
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

    private static Class<?> resolveClass(Type type) {
        return type instanceof Class<?> clazz ? clazz : Object.class;
    }

}
