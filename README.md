# nut-trans

![version](https://img.shields.io/badge/version-1.0.0--SNAPSHOT-2ea44f.svg) ![JDK 17+](https://img.shields.io/badge/JDK-17%2B-orange.svg) [![license](https://img.shields.io/badge/license-Apache%202.0-blue.svg)](./LICENSE)

**nut-trans** 是一个 Java 数据翻译库，按字段声明把业务对象中的码值解析为译文写入目标字段，也支持由译文反查码值。以 `Translatable` 与 `@TransBind` 描述翻译关系，由 `TransResolver` 批量预取并回填；字典枚举实现 `Dict` 即可作为解析器，支持对象图深度遍历与 Spring Boot 自动装配。

## 特性

- **声明式绑定**：类型实现 `Translatable`，在被写入的字段上用 `@TransBind` 指定来源与翻译器。
- **双向翻译**：码值 ↔ 译文，执行方向由声明端决定。
- **批量预取**：按解析器聚键后各批量解析一次，一次任务共用结果表。
- **对象图遍历**：`applyDeep` 解包容器并穿透可钻类型，发现嵌套对象。
- **开箱即用**：字典枚举实现 `Dict` 无需注册；Spring Boot starter 自动装配解析器与 `@NutTrans` 方法级翻译。

## 环境要求

- JDK 17+。
- 仅用核心能力：引入 `trans-core`，无额外运行时要求。
- Spring Boot 集成：引入 `trans-spring-boot-starter`。starter 不传递 Spring Boot 版本，3.x / 4.x 均可使用；`@NutTrans` 由 AOP 切面生效，classpath 需存在 AspectJ（Spring Boot 3.x 用 `spring-boot-starter-aop`，4.x 用 `spring-boot-starter-aspectj`）。

基础使用：

```xml
<dependency>
    <groupId>io.github.arch-tiger</groupId>
    <artifactId>trans-core</artifactId>
    <version>1.0.0-SNAPSHOT</version>
</dependency>
```

Spring Boot 自动装配：

```xml
<dependency>
    <groupId>io.github.arch-tiger</groupId>
    <artifactId>trans-spring-boot-starter</artifactId>
    <version>1.0.0-SNAPSHOT</version>
</dependency>
```

## 快速上手

以 Spring Boot 应用为例：引入 starter 后，解析器 Bean 自动登记，`@NutTrans` 在方法边界触发深度翻译，无需手动调用 `TransKit`。

**1. 定义解析器**：声明为 Spring Bean，容器单例就绪后自动按原始类登记进全局注册表，无需手写 `TransResolver.register`。以 MyBatis-Plus 读取字典表为例（`DictItemMapper` 为 `BaseMapper<DictItem>`）：

```java
@Component
public class OrderStatusResolver implements TransResolver<Integer, String> {

    private final DictItemMapper dictItemMapper;

    public OrderStatusResolver(DictItemMapper dictItemMapper) {
        this.dictItemMapper = dictItemMapper;
    }

    @Override
    public Map<Integer, String> resolveAll(Collection<Integer> codes) {
        if (codes.isEmpty()) return Collections.emptyMap();
        return dictItemMapper.selectList(
                        new LambdaQueryWrapper<DictItem>()
                                .eq(DictItem::getDictType, "order_status")
                                .in(DictItem::getCode, codes))
                .stream()
                .collect(Collectors.toMap(
                        DictItem::getCode, DictItem::getLabel, (a, b) -> a)); // 未命中的码值不出现在结果中
    }
}
```

若字典数据来自固定枚举，实现 `Dict` 即可作为解析器，无需声明 Bean，正向与反向解析开箱即用：

```java
public enum OrderStatusDict implements Dict<Integer, String, OrderStatusDict> {
    PAID(2, "已支付"),
    CANCELLED(3, "已取消");

    private final Integer code;
    private final String text;

    OrderStatusDict(Integer code, String text) { this.code = code; this.text = text; }

    @Override public Integer getKey() { return code; }
    @Override public String getValue() { return text; }
}
```

**2. 声明翻译关系**：类型实现 `Translatable`，`@TransBind` 标在被写入的目标字段上。

```java
public class Order implements Translatable {

    private Integer status;

    @TransBind(from = "status", resolver = OrderStatusResolver.class)
    private String statusText;

    // getter / setter
}
```

使用字典枚举时，`resolver` 直接指向枚举类：`@TransBind(from = "status", resolver = OrderStatusDict.class)`。

**3. 在 Service 方法上标注 `@NutTrans`**：切面按翻译位置执行 `TransKit.applyDeep`，解包容器并穿透对象图，翻译其中的 `Translatable` 对象。

```java
@Service
public class OrderService {

    @NutTrans // 默认 RETURN：方法正常返回后翻译返回值
    public Order detail(Long id) {
        Order order = loadOrder(id); // order.getStatus() == 2
        return order;                // order.getStatusText() == "已支付"
    }

    @NutTrans(TransPosition.PARAMETER) // 方法执行前翻译每个入参
    public void save(Order order) { /* 方法体 */ }

    @NutTrans(TransPosition.BOTH)
    public Order update(Order order) { /* 方法体 */ }
}
```

深度遍历会自动解包数组、`Map`、`Iterable`、`Optional` 并穿透 `Translatable` 实现类；若还需穿透未实现 `Translatable` 的中间类型，须在首次 `applyDeep`（含 `@NutTrans` 触发）之前登记该类型或其包前缀：

```yaml
plant-zen:
  nut:
    trans:
      traversal:
        types:
          - com.example.dto.OrderWrapper
        packages:
          - com.example.dto
```

反向翻译（译文 → 码值）时，把 `@TransBind` 标在被写入的码值字段上并设置 `forward = false`，同时解析器需覆盖 `reverseResolveAll`。完整 API 与行为边界见[使用说明](docs/使用说明.md#使用指南)、[翻译规则](#翻译规则)。

## 翻译规则

**总原则：框架配置错误由框架负责，抛异常；数据问题由应用方负责，框架不干预。** 声明、注册、登记及执行期框架自身的非法配置立即抛异常，不吞异常、不静默跳过；解析器在 `resolveAll` / `reverseResolveAll` 内部抛出的异常归实现方，数据缺失或零动作按「不处理」静默跳过。具体异常类型与消息见[使用说明](docs/使用说明.md#异常与边界)。

以下按功能列出正常行为、**抛异常**（框架配置错误）与**不处理**（数据缺失或零动作）的边界。

### 声明翻译关系

类型实现 `io.github.archtiger.nut.trans.base.Translatable`，在被写入的目标字段上用 `@TransBind` 声明来源 `from`、解析器 `resolver` 与方向 `forward`（默认 `true`）。`from` 沿继承链向上查找；子类同名字段遮蔽父类同名字段时以子类为准。字段类型为 `io.github.archtiger.nut.trans.base.MutableValue<T>` 时，容器字段本身允许 `final`，聚键读 `get()`、回填经 `set()` 原地更新，K/V 兼容性按 `T` 判定。

- **抛异常**（首次扫描类型时校验）：`from` 为空（空字符串或空白）或来源字段沿继承链找不到；标注字段（反向时的 `from` 字段同样）非声明类 declared 字段，或 `static`、`final`、不可写（`MutableValue<T>` 容器除外）；`from` 与标注字段为同一字段；同一字段被多条声明写入（正反都计入），或标注字段同时作为另一条声明的 `from` 字段；origin 字段类型不能赋值给解析器 `K`、target 字段类型不能赋值给解析器 `V`；注解指定的解析器未注册且非字典枚举。
- **不处理**：对象未实现 `Translatable` 时，即使字段标注 `@TransBind`，也不参与声明扫描与翻译。

### 正向翻译（码值 → 译文）

`forward = true`：读取 `from` 字段中的码值，任务内调用一次 `resolveAll` 预取，再查正向表写入标注字段。方向由声明端决定，调用方不可在执行时切换。

- **抛异常**：`resolveAll` 内部抛出的异常归实现方；回填写值失败。
- **不处理**：`from` 字段为 `null`，或 `MutableValue<T>` 容器为 `null` / `get()` 为 `null` 时，不调用解析器、不写入；解析结果未命中该键时不写字段、保留原值，需要清空字段由调用方自行写入 `null`，库不代为清空。

### 反向翻译（译文 → 码值）

`forward = false`：把 `@TransBind` 标在被写入的码值字段上，读取标注字段中的译文，任务内调用一次 `reverseResolveAll` 预取，再查反向表写入 `from` 字段。

- **抛异常**：解析器未覆盖 `reverseResolveAll` 时抛 `UnsupportedOperationException`；`from` 指向的码值字段非 declared，或 `static`、`final`、不可写；字段类型与解析器 K/V 不兼容；`reverseResolveAll` 内部抛出的异常归实现方；回填写值失败。
- **不处理**：标注字段为 `null`，或 `MutableValue<T>` 容器为 `null` / `get()` 为 `null` 时，不调用解析器、不写入；解析结果未命中该键时不写字段、保留原值。

### 解析器与字典

普通解析器实现 `TransResolver` 并经 `TransResolver.register` 注册；字典枚举实现 `Dict` 无需注册，正反向解析开箱即用。Spring Boot starter 自动把容器中 `TransResolver` 类型的 Bean 按原始类登记。

- **抛异常**：`TransResolver.get(null)`、注册类型为 `null`、工厂为 `null` 或返回 `null`；字典枚举的 key 或 value 为 `null`、重复 key 或 value、非 enum 声明类。

### 对象图深度遍历与可钻类型登记

`applyDeep`（含 `@NutTrans` 触发）解包数组、`Map`、`Iterable`、`Optional` 并穿透 `Translatable` 实现类；需要穿透其他包装层时，须在首次 `applyDeep` 之前通过 `TransTraversal` 登记类型或包前缀，Spring Boot 应用也可通过 `plant-zen.nut.trans.traversal` yml 配置，见[使用说明：Spring Boot 自动装配](docs/使用说明.md#spring-boot-自动装配)。

- **抛异常**：遍历深度超过 1000 层；穿透字段时反射读值被模块规则拒绝；`TransTraversal.register(null)` 或包前缀为 `null` / 空、yml 类型名无法加载。
- **不处理**：未登记的非 `Translatable` 包装层不穿透，其内部的 `Translatable` 不会被发现；`@NutTrans` 标在类或字段上不生效。

### 跳过不翻译（不抛异常）

数据层面的缺失或零动作不是框架配置错误，按契约静默处理；各功能的不处理情形见上，其余入口级零动作见[使用说明：零动作](docs/使用说明.md#零动作不抛异常)。

## License

本项目基于 [Apache License 2.0](LICENSE) 开源。
