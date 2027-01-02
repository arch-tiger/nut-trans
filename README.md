# nut-trans

![version](https://img.shields.io/badge/version-1.1.0-2ea44f.svg) ![JDK 17+](https://img.shields.io/badge/JDK-17%2B-orange.svg) [![license](https://img.shields.io/badge/license-Apache%202.0-blue.svg)](./LICENSE)

**nut-trans** 是一个 Java 数据翻译库，按字段声明把业务对象中的码值解析为译文写入目标字段，也支持由译文反查码值。以
`Translatable` 与 `@TransBind` 描述翻译关系，由 `TransResolver` 批量预取并回填；字典枚举实现 `Dict` 即可作为解析器，支持对象图深度遍历与
Spring Boot 自动装配。

## 特性

- **声明式绑定**：类型实现 `Translatable`，在被写入的字段上用 `@TransBind` 指定来源与翻译器。
- **双向翻译**：码值 ↔ 译文，执行方向由声明端决定。
- **批量预取（消除 N+1）**：按解析器聚键并去重后，每个解析器每个方向只批量解析一次，一次任务共用结果表——同一码值在 N 个对象上重复出现只查一次数据源。
- **对象图遍历**：`applyDeep` 解包容器并穿透可钻类型，发现嵌套对象。
- **开箱即用**：字典枚举实现 `Dict` 无需注册；Spring Boot starter 自动装配解析器与 `@NutTrans` 方法级翻译。

## 环境要求

- JDK 17+。
- 仅用核心能力：引入 `trans-core`，无额外运行时要求。
- Spring Boot 集成：引入 `trans-spring-boot-starter`。starter 不传递 Spring Boot 版本，3.x / 4.x 均可使用；`@NutTrans` 通过标准
  Spring AOP `PointcutAdvisor` Bean 生效，classpath 需存在 AspectJ（Spring Boot 3.x 用 `spring-boot-starter-aop`，4.x 用
  `spring-boot-starter-aspectj`）。starter 不自行开启代理，是否开启 AOP 由 Spring 容器与应用决定：开启即生效，未开启即不生效；Spring
  AOP 固有拦截边界见「`@NutTrans`」一节。

基础使用：

```xml
<dependency>
    <groupId>io.github.arch-tiger</groupId>
    <artifactId>trans-core</artifactId>
    <version>1.1.0</version>
</dependency>
```

Spring Boot 自动装配：

```xml
<dependency>
    <groupId>io.github.arch-tiger</groupId>
    <artifactId>trans-spring-boot-starter</artifactId>
    <version>1.1.0</version>
</dependency>
```

## 快速上手

以 Spring Boot 应用为例：引入 starter 后，解析器 Bean 自动登记，`@NutTrans` 在方法边界触发深度翻译，无需手动调用 `TransKit`。

**1. Dict 配置**：字典数据来自固定枚举时，实现 `Dict` 即可作为解析器，无需声明 Bean，正向与反向解析开箱即用：

```java
public enum OrderStatusDict implements Dict<Integer, String, OrderStatusDict> {
    PAID(2, "已支付"),
    CANCELLED(3, "已取消");

    private final Integer code;
    private final String text;

    OrderStatusDict(Integer code, String text) {
        this.code = code;
        this.text = text;
    }

    @Override
    public Integer getKey() {
        return code;
    }

    @Override
    public String getValue() {
        return text;
    }
}
```

字典枚举还可直接按 key / value 反查枚举常量（命中返回常量，未命中返回 `null`）：`Dict.getByKey(OrderStatusDict.class, 2)`、
`Dict.getByValue(OrderStatusDict.class, "已支付")`；也可经 `TransResolver.get(OrderStatusDict.class)` 取解析器实例。

**2. 解析器配置**：字典数据来自数据库等外部来源时，实现 `TransResolver` 并声明为 Spring Bean，容器单例就绪后自动按原始类登记进全局注册表，无需手写
`TransResolver.register`。以 MyBatis-Plus 读取字典表为例（`DictItemMapper` 为 `BaseMapper<DictItem>`）：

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

该解析器仅实现正向 `resolveAll`；若需做反向翻译，还须覆盖 `reverseResolveAll`（字典枚举自带双向解析）。

**3. DTO 配置**：类型实现 `Translatable`，`@TransBind` 标在被写入的目标字段上，`from` 指向被读取的来源字段。普通非 final 字段直接用类型本身即可回填——框架经 ByteBean 直接写字段，无需 setter：

```java
public class Order {
    private Integer status;

    @TransBind(from = "status", resolver = OrderStatusResolver.class)
    private String statusText;
}
```

若 DTO 为 `record` 或字段为 `final`，字段不可直接写入，用 `MutableValue<T>` 容器——字段引用不变，翻译经 `set()` 原地更新内部值；此时
`resolver` 可直接指向字典枚举类：

```java
public record OrderRecord(
        Integer status,
        @TransBind(from = "status", resolver = OrderStatusDict.class)
        MutableValue<String> statusText
) implements Translatable {
}
```

构造时传入 `new MutableValue<>()`（空容器，内部值为 `null`）；容器字段为 `null` 时回填静默跳过：

```java
OrderRecord order = new OrderRecord(2, new MutableValue<>());
```

翻译后 `order.statusText().get()` 为 `"已支付"`。`MutableValue` 是装载单值的特殊容器而非集合容器，T 必须为具体单值类型（不得为
`Collection` / `Map` / 数组、raw 裸用、嵌套参数化类型或未实参化类型变量，显式 `Object` 允许）。

**4. Controller 方法配置**：在 Controller 方法上标注 `@NutTrans`，切面按翻译位置执行 `TransKit.applyDeep`，解包容器并穿透对象图，翻译其中的
`Translatable` 对象。

```java
@RestController
public class OrderController {

    @NutTrans // 默认 RETURN：方法正常返回后翻译返回值
    @GetMapping("/orders/{id}")
    public Order detail(@PathVariable Long id) {
        Order order = orderService.load(id); // order.getStatus() == 2
        return order;                        // "已支付".equals(order.getStatusText())
    }

    @NutTrans(TransPosition.PARAMETER) // 方法执行前翻译每个入参
    @PostMapping("/orders")
    public void save(@RequestBody Order order) { /* 方法体 */ }

    @NutTrans(TransPosition.BOTH)
    @PutMapping("/orders")
    public Order update(@RequestBody Order order) { /* 方法体 */ }
}
```

`@NutTrans` 独立使用：只直接标在方法上生效（`@Target(METHOD)`），不作为元注解标在其他注解上，也不通过其他注解间接生效；实现类方法未标注时，其接口或父类同签名方法上直接存在的
`@NutTrans` 同样生效；实现类覆写方法已标注时，**实现类注解优先**——子类覆写替换父类行为，注解值同样由实现类决定，与 Java
覆写语义一致。

`@NutTrans` 的生效前提是 Spring 容器已开启 AOP 代理（是否开启由应用决定，Spring 直接用法）；Spring AOP 固有边界：final
类、private / final 方法、同类内部自调用无法被拦截，静默不翻译。

纯核心用法（无 Spring Boot）须先经 `TransResolver.register(OrderStatusResolver.class, () -> new OrderStatusResolver(dictItemMapper))`
注册解析器（字典枚举无需手动注册，首次取用时按枚举类懒建并注册），再调用 `TransKit.apply(order)` 或 `TransKit.applyDeep(result)`。

**5. 业务场景参考：Excel 导入导出（普通 DTO）**：导出与导入用**两个独立 DTO**，不在同一 DTO 上切换方向——反向翻译会改写码值字段，与正常正向功能互相干扰。
`@TransBind` 恒标在被写入的字段上、`from` 恒指向被读取的字段：导出 DTO 写入译文字段、`from` 指向码值字段（`reverse` 默认
`false`）；导入 DTO 写入码值字段、`from` 指向译文字段（`reverse = true`）。

```java
// 导出 DTO：写入译文字段 statusText，from 指向码值字段 status
public class OrderExportDto {
    private Integer status;

    @TransBind(from = "status", resolver = OrderStatusDict.class)
    private String statusText;
}

// 导入 DTO：注解标在写入的码值字段 status 上，from 指向译文字段 statusText
public class OrderImportDto {
    @TransBind(from = "statusText", resolver = OrderStatusDict.class, reverse = true)
    private Integer status;

    private String statusText;
}
```

导出时对返回的 `List<OrderExportDto>` 执行 `TransKit.applyDeep`；导入时对解析得到的 `List<OrderImportDto>` 执行
`TransKit.applyDeep`，译文自动回填为码值入库。若导入使用自定义解析器，须覆盖 `reverseResolveAll`（字典枚举自带双向解析）；若 DTO
包在未实现 `Translatable` 的包装对象中，按第 6 步登记可钻类型。

**6. yml 配置**（可选）：`applyDeep`（含 `@NutTrans` 触发）自动解包数组、`Map`、`Iterable`（含其实现类与子类）并穿透 `Translatable`
实现类；单值包装（`Optional` / `AtomicReference` 等）不属于批量容器，不解包。若还需穿透未实现 `Translatable` 的中间类型，可在 yml
中登记类型或基础包名，省去手写 `TransTraversal.register` / `registerPackage`，且须在首次 `applyDeep`（含 `@NutTrans` 触发）之前完成：

```yaml
plant-zen:
  nut:
    trans:
      traversal:
        types:
          - com.example.api.ApiResult
          - com.example.api.ApiRequest
        packages:
          - com.example.dto
```

基础包名与 Spring `scanBasePackages` 一致：按包边界匹配该包及其子包，如 `com.daju.dms`
覆盖该包及所有子包、不命中 `com.daju.dms2.Foo`；参数按基础包名解析，不定义通配符语法。

完整 API 与行为边界见[使用说明](docs/使用说明.md#使用指南)、[翻译规则](#翻译规则)。

## 翻译规则

**总原则：配置错误由框架负责，立即抛异常；数据缺失由应用方负责，框架静默跳过不干预。**

- **配置错误（抛异常）**：声明、注册、登记与执行期的非法配置立即抛 `IllegalStateException`（个别为 `IllegalArgumentException` /
  `NullPointerException` / `UnsupportedOperationException`），不吞异常。
- **数据缺失（不处理）**：读取字段（`from`）为 null、容器为 null、解析结果未命中，均不调用解析器、不写字段，保留原值，不抛异常。

具体异常类型与消息见[使用说明](docs/使用说明.md#异常与边界)。

### 声明翻译关系

类型实现 `Translatable`，在被写入的字段（target）上用 `@TransBind` 声明读取字段 `from`（origin）、解析器 `resolver` 与方向
`reverse`（默认 `false` 正向）：正向写入译文字段、从码值字段读；反向写入码值字段、从译文字段读。写入字段（target）是 `@TransBind`
直接标注的字段本身；注解扫描沿当前类到父类收集全部带注解字段，带注解的同名字段子类在前、先到先得，子类无注解的同名普通字段不遮蔽父类声明。
`from` 以标注字段的声明类为起点，沿继承链向上（到 `Object` 前）查找来源字段，第一个命中即锁定、运行期按该声明 Field
精确取槽位读写，不下沉到子类（不支持由父类字段引用子类字段）。注解扫描与 `from` 查找均只针对实例字段，`static` 与合成字段直接排除——标在
`static` 字段上的注解不生效，也不遮蔽父类实例同名字段。翻译为一对一单值关系，读取字段（origin）与写入字段（target）的有效值类型不得为集合容器（
`Collection` / `Map` / 数组，含类型变量归一结果）；字段为 `MutableValue<T>` 时容器字段可声明为 `final`，`MutableValue`
是装载单值的特殊容器，其 T 同样不得为集合容器（`Collection` / `Map` / 数组）、raw type 裸用、嵌套参数化类型或未实参化的类型变量（显式
`Object` 允许），聚键读 `get()`、回填经 `set()` 原地更新，K/V 匹配按 T 判定。

- **抛异常**：
    - 扫描期：`from` 为空白或沿继承链找不到；读取字段、写入字段的有效值类型（含 `MutableValue<T>` 的 T 与类型变量归一结果）为集合容器（
      `Collection` / `Map` / 数组）；`MutableValue<T>` 的 T 不是具体单值类型（raw type
      裸用、嵌套参数化类型或未实参化的类型变量）；注解指定的解析器未注册且非字典枚举；字段有效类型与解析器 `K` / `V`
      不匹配：以解析器类型为主，按 `reverse` 方向校验——正向读取字段（origin）匹配 `K`、写入字段（target）匹配 `V`
      ，反向读取字段（origin）匹配 `V`、写入字段（target）匹配 `K`；仅基本类型与对应包装类互认，父子类型与跨宽数值均不匹配。
    - 执行计划构建期：写入字段为 final 不可直接写入（`MutableValue` 容器除外）；读取字段与写入字段为同一字段；某字段被一条声明写入又被另一条读取。
- **不处理**：对象未实现 `Translatable` 时，即使字段标注 `@TransBind` 也不参与扫描与翻译。

### 正向翻译（码值 → 译文）

`reverse = false`（默认）：`@TransBind` 标在译文字段上、`from` 指向码值字段；读取 `from` 字段的码值，任务内对每个解析器调用一次
`resolveAll` 预取，再查正向表写入标注字段。执行方向由声明决定，调用方不可在运行时切换。

- **抛异常**：`resolveAll` 内部抛出的异常归实现方；回填写值失败。
- **不处理**：读取字段（`from`）为 `null`，或 `MutableValue<T>` 容器为 `null` / `get()` 为 `null`
  时，不调用解析器、不写入；解析结果未命中该键时不写字段、保留原值。

### 反向翻译（译文 → 码值）

`reverse = true`：`@TransBind` 标在被写入的码值字段上、`from` 指向译文字段；读取 `from` 指向的译文，任务内调用一次
`reverseResolveAll` 预取，再查反向表写入标注字段。

- **抛异常**：解析器未覆盖 `reverseResolveAll` 时抛 `UnsupportedOperationException`；标注的写入字段不可写、类型与解析器 K/V
  不兼容（校验同正向构建期）；`reverseResolveAll` 内部异常归实现方；回填写值失败。
- **不处理**：读取字段（`from`）为 `null`，或 `MutableValue<T>` 容器为 `null` / `get()` 为 `null`
  时，不调用解析器、不写入；解析结果未命中该键时不写字段、保留原值。

### 解析器与字典

普通解析器实现 `TransResolver` 并经
`TransResolver.register(Class<? extends TransSource> key, Supplier<R> factory)` 注册（key 须为具体解析器实现类，接口与抽象类拒绝，`R extends TransResolver<?, ?>`
）；字典枚举类不可经本入口登记——字典槽位唯一由 `DictResolver.of` 内部创建（`DictResolver` 为 internal 类，外部无法提供其工厂），
`TransResolver.get(字典枚举类)` 懒建并注册，无需手动注册。同一 key 只登记一次：`register` 对已注册 key 直接抛
`IllegalStateException`（消息含 `already registered`），不执行工厂；`get` 幂等复用现有实例，解析器实现类未注册即配置错误，直接抛
`IllegalStateException`（消息含 `not registered`）。字典 key 恒为枚举声明类：带类体的枚举常量 `getClass()` 得到的匿名子类不是合法
key，`get`/`register` 直接报错。Spring Boot starter 自动把容器中 `TransResolver` 类型的 Bean 按 Spring AOP 去代理后的原始类（
`Advised` / CGLIB）登记。解析器的 `K` / `V` 由泛型实参确定；实参为具体 `Class` 时取该类型，raw 未参数化、或实参为非 `Class`
（参数化类型如 `List<Integer>`、通配符、未绑定类型变量）时按 `Object` 处理，此时只匹配 `Object` 类型的字段；需要其他类型时须明确参数化为具体
`Class` 或在解析器内部完成转换。匿名实现类可正常登记（泛型实参沿继承链解析）；lambda 与动态代理类的 `K` / `V` 擦除为
`Object`，仅当字段类型同为 `Object` 时匹配，否则声明期抛类型不匹配异常。

- **抛异常**：`get` 的 key 为 `null`（`NullPointerException`）、`register` 的类型或工厂为 `null`、`get`/`register` 的 key 既非合法字典声明类也非具体
  `TransResolver` 实现类（含接口、抽象类，消息含 `must be a Dict enum or a TransResolver implementation`）、`register`
  传合法字典声明类（字典槽位由 `DictResolver.of` 内部创建，消息含 `is bound internally by DictResolver`）、`register`
  的 key 已注册（`IllegalStateException`，消息含 `already registered`，手动注册与 starter 自动装配对同一 key 重复登记同样抛出）、工厂返回 `null`、`get`
  的解析器实现类未注册（`IllegalStateException`，消息含 `not registered`）；
  `resolveOne(null)` / `reverseResolveOne(null)` 入参为 `null`（`NullPointerException`，消息含 `code must not be null` /
  `value must not be null`）、`resolveAll` / `reverseResolveAll` 返回 `null`（`NullPointerException`，消息含
  `resolveAll must not return null` / `reverseResolveAll must not return null`）；`Dict.getByKey` / `Dict.getByValue` 的
  `clazz` 为 `null`（`NullPointerException`，消息 `clazz must not be null`）或非合法字典声明类（`IllegalStateException`，消息含
  `must be a Dict enum declaration class`）；字典枚举的 key 或 value 为 `null`、key 或 value 重复、枚举类声明非法。

### 对象图深度遍历

`applyDeep`（含 `@NutTrans` 触发）解包数组、`Map`、`Iterable`（含其实现类与子类）并穿透 `Translatable` 实现类。需穿透其他包装层时，须在首次
`applyDeep` 之前经 `TransTraversal` 登记类型或基础包名；Spring Boot 应用也可经 `plant-zen.nut.trans.traversal` yml
配置，见[使用说明](docs/使用说明.md#spring-boot-自动装配)。`Map` 只解包 `value`，其 `key` 一律不参与翻译——key 是 Map
的身份标识，翻译会改写其字段、破坏 `equals/hashCode` 稳定性导致条目无法定位，与 key 是否实现 `Translatable` 无关。单值包装（
`Optional` / `AtomicReference` 等）不属于批量容器，不解包。

- **抛异常**：递归深度超过 1000 层；穿透时实例字段不可读；`TransTraversal.register(null)`、登记数组类型、基础包名为 `null` /
  空或格式非法（前后空白、开头/末尾点、连续点、通配符）、登记 JDK 命名模块的类型或与 JDK 命名模块包重叠的基础包名（如 `com` /
  `org` 含 `com.sun.*` / `org.ietf.jgss`）、yml 类型名无法加载。
- **不处理**：未登记的非 `Translatable` 包装层不穿透，其内部的 `Translatable` 不会被发现；`@NutTrans` 标在类或字段上不生效；
  `Map` 的 key。
- **契约边界**：翻译执行期间（聚键到回填完成），被翻译对象的码值字段不得被并发或外部修改——回填阶段重读码值字段查表，若期间被改写，回填值可能与聚键值不一致导致漏写；该行为未定义，属调用方契约。

### 跳过不翻译

两类情形静默处理、不抛异常,但性质不同:

- **类型无任何 `@TransBind` 声明**:根本没有翻译动作可执行,执行器返回空,连分组都不进——这不是「跳过」,是自然结果。
- **有声明但数据缺失**:读取字段（`from`）为 `null`、`MutableValue<T>` 容器或其 `get()` 为 `null`
  、解析结果未命中该键——不调用解析器 / 不写字段、保留原值。这是数据层面的缺失,不是配置错误。

各功能的不处理情形见上,其余入口级零动作见[使用说明：零动作](docs/使用说明.md#零动作不抛异常)。

## License

本项目基于 [Apache License 2.0](LICENSE) 开源。
