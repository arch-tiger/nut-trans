package io.github.archtiger.nut.trans.base;

/**
 * 可变值容器：在不可变字段上提供可写槽位，供翻译回填原地更新。
 * <p>
 * 纯可变值载体，不含任何翻译语义：不引用解析器、不记录方向、不标识 origin/target 角色。
 * 翻译声明仍由 {@link TransBind} 注解驱动，本容器只是被写入的字段类型。
 *
 * @param <T> 内部值类型，与翻译字段的原始类型一致
 * @author : LiXin
 * @date : 2026/12/23
 */
public final class MutableValue<T> {

    /**
     * 当前值：正向翻译前为码值，回填后为译文；反向翻译时角色对调
     */
    private T value;

    private MutableValue(T value) {
        this.value = value;
    }

    /**
     * 创建空容器：译文字段构造时调用，翻译回填前为 null
     */
    public static <T> MutableValue<T> empty() {
        return new MutableValue<>(null);
    }

    /**
     * 读取当前值：聚键与回填阶段都走这里
     */
    public T get() {
        return value;
    }

    /**
     * 写入新值：翻译回填的唯一入口
     */
    public void set(T value) {
        this.value = value;
    }
}
