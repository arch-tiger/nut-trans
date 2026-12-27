package io.github.archtiger.nut.trans.base;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * 验证 {@link MutableValue} 上 {@code @JsonValue} / {@code @JsonCreator} 注解的拉平行为。
 * <p>
 * 只验证注解生效后的 JSON 形状与泛型推断；翻译框架本身（聚键、回填）不受这些注解影响。
 */
class MutableValueJsonTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * 序列化时直接输出内部值，字段名为宿主类声明的属性名，不输出 {"value": ...} 嵌套对象。
     */
    // TC-DICT-025: 序列化拉平为宿主字段名
    @Test
    void serializerFlattensToHostFieldName() throws Exception {
        Order order = new Order();
        order.status = 2;
        order.statusText = new MutableValue<>();
        order.statusText.set("已支付");

        String json = objectMapper.writeValueAsString(order);

        assertEquals("{\"status\":2,\"statusText\":\"已支付\"}", json);
    }

    /**
     * 内部值为 null 时输出 null 字段，不抛异常。
     */
    // TC-DICT-026: 内部值为 null 时序列化输出 null
    @Test
    void serializerWritesNullWhenInnerValueIsNull() throws Exception {
        Order order = new Order();
        order.status = 2;
        order.statusText = new MutableValue<>();

        String json = objectMapper.writeValueAsString(order);

        assertEquals("{\"status\":2,\"statusText\":null}", json);
    }

    /**
     * 反序列化时按宿主字段泛型实参解析标量值并包回容器；字符串类型正确推断。
     */
    // TC-DICT-027: 反序列化按宿主字段泛型推断 String
    @Test
    void deserializerInfersStringGenericFromHostField() throws Exception {
        String json = "{\"status\":2,\"statusText\":\"已支付\"}";

        Order order = objectMapper.readValue(json, Order.class);

        assertEquals(2, order.status);
        assertNotNull(order.statusText);
        assertEquals("已支付", order.statusText.get());
    }

    /**
     * 反序列化时数值类型泛型也能正确推断（MutableValue<Integer> 与 MutableValue<Double>）。
     */
    // TC-DICT-028: 反序列化按宿主字段泛型推断数值类型
    @Test
    void deserializerInfersNumericGenericFromHostField() throws Exception {
        Product product = new Product();
        product.name = "苹果";
        product.price = new MutableValue<>();
        product.price.set(12);
        product.tax = new MutableValue<>();
        product.tax.set(0.13);

        String json = objectMapper.writeValueAsString(product);
        Product restored = objectMapper.readValue(json, Product.class);

        assertEquals(12, restored.price.get());
        assertEquals(0.13, restored.tax.get());
    }

    // TC-DICT-050: toString 输出内部值，空容器输出 "null"
    @Test
    void toStringOutputsInnerValue() {
        assertEquals("已支付", new MutableValue<>("已支付").toString());
        assertEquals("null", new MutableValue<>().toString());
    }

    /**
     * 测试用载体类：public 字段简化断言。
     */
    static class Order {
        public Integer status;
        public MutableValue<String> statusText;
    }

    /**
     * 测试用载体类：多种泛型类型。
     */
    static class Product {
        public String name;
        public MutableValue<Integer> price;
        public MutableValue<Double> tax;
    }
}
