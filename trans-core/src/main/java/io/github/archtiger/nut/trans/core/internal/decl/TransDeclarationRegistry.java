package io.github.archtiger.nut.trans.core.internal.decl;

import io.github.archtiger.bytebean.core.ReflectUtil;
import io.github.archtiger.nut.trans.base.TransBind;
import io.github.archtiger.nut.trans.base.TransResolver;
import io.github.archtiger.nut.trans.base.TransSource;
import io.github.archtiger.nut.trans.base.Translatable;
import org.jspecify.annotations.NonNull;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.*;

/**
 * 翻译声明注册表：按业务类型缓存扫描结果，无声明时缓存 {@link Optional#empty()}。
 * <p>
 * 注解扫描、解析器 K/V 严格匹配校验与缓存同在此处，外部只需 {@link #get}；首次 get 时扫描并锁定结果，之后只读复用。
 * 同一目标字段被多条声明写入时立即抛异常。缓存不失效，类型卸载时随之回收。
 *
 * @author : LiXin
 * @date : 2026/12/11
 */
public final class TransDeclarationRegistry {

    private static final ClassValue<Optional<Map<String, TransDeclaration>>> CACHE = new ClassValue<>() {
        @Override
        @SuppressWarnings("unchecked")
        protected Optional<Map<String, TransDeclaration>> computeValue(@NonNull Class<?> type) {
            return scan((Class<? extends Translatable>) type);
        }
    };

    private TransDeclarationRegistry() {
    }

    /**
     * 取该类型的声明表：首次调用扫描注解并校验字段与解析器 K/V 严格匹配，无声明缓存为空 Optional，之后只读复用。
     */
    public static Optional<Map<String, TransDeclaration>> get(Class<? extends Translatable> type) {
        Objects.requireNonNull(type, "type is null");
        return CACHE.get(type);
    }

    /**
     * 沿继承链（子类在前）收集 {@link TransBind} 声明；同名字段仅在带注解的声明间先到先得，
     * 子类无注解同名普通字段不遮蔽父类声明。static 与合成字段跳过，字段来自 ByteBean {@link ReflectUtil#getFields}。
     */
    private static Optional<Map<String, TransDeclaration>> scan(Class<? extends Translatable> type) {
        final List<TransDeclaration> metas = new ArrayList<>();
        final Set<String> declaredTargets = new HashSet<>();
        for (Field field : ReflectUtil.getFields(type)) {
            if (field.isSynthetic()) continue;
            if (Modifier.isStatic(field.getModifiers())) {
                if (field.getAnnotation(TransBind.class) != null) {
                    throw new IllegalStateException(TransBind.class.getName() + " field "
                            + field.getName() + " in " + field.getDeclaringClass().getName() + " must not be static");
                }
                continue;
            }
            if (field.getAnnotation(TransBind.class) == null || !declaredTargets.add(field.getName())) continue;
            metas.add(TransDeclaration.of(type, field));
        }
        if (metas.isEmpty()) {
            return Optional.empty();
        }
        final Map<String, TransDeclaration> table = new HashMap<>(metas.size());
        for (TransDeclaration meta : metas) {
            if (table.putIfAbsent(meta.targetName(), meta) != null) {
                throw new IllegalStateException("Field " + meta.targetName()
                        + " has more than one translation declaration in " + type.getName());
            }
            validateTypes(meta);
        }
        return Optional.of(Collections.unmodifiableMap(table));
    }

    /**
     * 严格类型匹配：读字段恒为 origin（from 指向），写字段恒为 target（注解标注）。
     * 读字段流入解析器入参（正向 K / 反向 V），解析器返回值写回目标字段（正向 V / 反向 K）。
     * 两侧有效类型必须严格相等，仅基本类型与对应包装类互认；双方同为 Object 时放行，
     * 其余 Object 与具体类型组合一律拒绝。
     */
    private static void validateTypes(TransDeclaration meta) {
        final TransResolver<?, ?> resolver = TransResolver.get(meta.resolver());
        final Class<?> keyType = wrap(resolver.keyType());
        final Class<?> valueType = wrap(resolver.valueType());
        if (meta.reverse()) {
            requireMatch("Origin", meta.originName(), meta.originType(), "value", resolver.valueType(),
                    meta.resolver(), meta.targetName(), valueType);
            requireMatch("Target", meta.targetName(), meta.targetType(), "key", resolver.keyType(),
                    meta.resolver(), meta.originName(), keyType);
        } else {
            requireMatch("Origin", meta.originName(), meta.originType(), "key", resolver.keyType(),
                    meta.resolver(), meta.targetName(), keyType);
            requireMatch("Target", meta.targetName(), meta.targetType(), "value", resolver.valueType(),
                    meta.resolver(), meta.originName(), valueType);
        }
    }

    private static void requireMatch(String role, String fieldName, Class<?> fieldType,
                                     String expectedRole, Class<?> expectedType,
                                     Class<? extends TransSource> resolverClass, String otherField,
                                     Class<?> normalizedExpected) {
        if (wrap(fieldType) != normalizedExpected) {
            throw new IllegalStateException(role + " field " + fieldName + " of type " + fieldType.getName()
                    + " does not match resolver " + expectedRole + " type " + expectedType.getName()
                    + " of " + resolverClass.getName() + " in " + otherField);
        }
    }

    /**
     * 归一化类型：基本类型映射为其包装类，其余原样返回；仅用于严格匹配，不改写字段元数据。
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
}
