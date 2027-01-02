package io.github.archtiger.nut.trans.base;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/**
 * 可变值容器：在不可变字段上提供可写槽位，供翻译回填原地更新。
 * <p>
 * 引用语义的可变单值槽位，不重写 {@code equals} / {@code hashCode}，不含翻译语义；
 * 翻译声明由 {@link TransBind} 驱动，本容器只是被写入的字段类型。
 * <p>
 * JSON 拉平：{@link JsonValue} 标注 {@link #get()}，序列化时直接输出内部值；
 * {@link JsonCreator} 标注带参构造器，反序列化时按宿主字段泛型实参包回容器。
 * 仅在 classpath 存在 Jackson 时生效，其他序列化框架不受影响。
 *
 * @param <T> 内部值类型；翻译场景下须为具体单值类型，不得为集合容器（{@code Collection} / {@code Map} / 数组）
 * @author : LiXin
 * @since : 2026/12/23
 */
public final class MutableValue<T> {

    private T value;

    /**
     * 创建空容器，内部值为 null。
     */
    public MutableValue() {
    }

    /**
     * 按内部值创建容器：Jackson 反序列化的委托入口，泛型由宿主字段声明推断。
     */
    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public MutableValue(T value) {
        this.value = value;
    }

    /**
     * 读取当前值；Jackson 序列化的输出值也走这里。
     */
    @JsonValue
    public T get() {
        return value;
    }

    /**
     * 写入新值。
     */
    public void set(T value) {
        this.value = value;
    }

    /**
     * 输出内部值，供日志与调试读取。
     */
    @Override
    public String toString() {
        return String.valueOf(value);
    }
}
