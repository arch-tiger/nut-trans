package io.github.archtiger.nut.trans.base.internal.type;

import io.github.archtiger.nut.trans.base.TransResolver;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.NonNull;

import java.lang.reflect.Type;
import java.util.List;

/**
 * {@link TransResolver} 实现类 K/V 泛型实参的 ClassValue 缓存。
 * <p>
 * 本类位于 {@code internal} 子包，仅限 {@link TransResolver} 的 keyType()/valueType() 取用；
 * 本包仅供库内调用，缓存槽位 {@link #CACHE} 私有，杜绝外部读写。
 * 槽位随实现类 Class 同生共死，首次访问时沿继承链解析一次泛型实参，后续每次取 K/V 是一次列表读取。
 *
 * @author : LiXin
 * @since : 2026/12/23
 */
@ApiStatus.Internal
public final class ResolverTypeCache {

    /**
     * 槽位值：不可变列表 [keyType, valueType]；List.of 从语言层面保证只读，调用方拿到引用也无法改写缓存。
     */
    private static final ClassValue<List<Class<?>>> CACHE = new ClassValue<>() {
        @Override
        protected List<Class<?>> computeValue(@NonNull Class<?> type) {
            final Type[] arguments = GenericTypes.findArguments(type, TransResolver.class);
            final Class<?> keyType = arguments.length > 0 ? GenericTypes.toClass(arguments[0]) : Object.class;
            final Class<?> valueType = arguments.length > 1 ? GenericTypes.toClass(arguments[1]) : Object.class;
            return List.of(keyType, valueType);
        }
    };

    private ResolverTypeCache() {
    }

    /**
     * 取实现类的不可变列表 [keyType, valueType]；解不出的实参按 Object.class 处理。
     */
    public static List<Class<?>> get(Class<?> resolverClass) {
        return CACHE.get(resolverClass);
    }
}
