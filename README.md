# nut-trans

## 项目简介

**nut-trans** 是一个 Java 数据翻译库：把业务对象里的码值翻译成可读译文，写入你指定的字段。

只需在字段上声明一次翻译关系，再也不用为每个字段手写查询、缓存和空值处理。

### 特性

- **声明式绑定**：类型实现 `Translatable`，在被写入的字段上用 `@TransBind` 指定来源与翻译器。
- **双向翻译**：码值 ↔ 译文，执行方向由声明端决定。
- **批量预取**：按解析器聚键后各批量解析一次，一次任务共用结果表。
- **对象图遍历**：`applyDeep` 解包容器并穿透可钻类型，发现嵌套对象。
- **开箱即用**：字典枚举实现 `Dict` 无需注册；Spring Boot starter 自动装配解析器与 `@NutTrans` 方法级翻译。

## 快速上手

下面以字典枚举为例，无需手写解析器。依赖坐标见[依赖与环境](#依赖与环境)。

**1. 定义字典**：枚举实现 `Dict`，自动具备正向和反向解析能力。

```java
public enum OrderStatusDict implements Dict<Integer, String, OrderStatusDict> {
    PAID(2, "已支付"),
    CANCELLED(3, "已取消");

    private final int code;
    private final String text;

    OrderStatusDict(int code, String text) { this.code = code; this.text = text; }

    @Override public Integer getKey() { return code; }
    @Override public String getValue() { return text; }
}
```

**2. 声明翻译关系**：类型实现 `Translatable`，`@TransBind` 标在被写入的目标字段上。

```java
public class Order implements Translatable {

    private Integer status;

    @TransBind(from = "status", resolver = OrderStatusDict.class)
    private String statusText;

    // getter / setter
}
```

**3. 执行翻译**：

```java
Order order = new Order();
order.setStatus(2);

TransKit.apply(order);
// order.getStatusText() == "已支付"
```

反向翻译（译文 → 码值）时，把注解标在被写入的码值字段上，并设置 `forward = false`：

```java
public class ReverseOrder implements Translatable {

    private String statusText;

    @TransBind(from = "statusText", resolver = OrderStatusDict.class, forward = false)
    private Integer code;
}
```

批量集合使用 `TransKit.applyAll(orders)`，嵌套对象图使用 `TransKit.applyDeep(result)`；Spring Boot 应用还可以通过 `@NutTrans` 在方法入参或返回值处自动触发深度翻译。API 见[使用与 API](#使用与-api)，完整行为边界见[翻译规则](#翻译规则)。

## 依赖与环境

- JDK 17+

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

## 核心概念

| 概念 | 职责 |
|:---|:---|
| `Translatable` | 类型级标记接口。只有实现它的对象才会作为翻译对象处理；`applyDeep` 可从任意根对象中发现其实现类。 |
| `@TransBind` | 字段级声明，标在**被写入的目标字段**上，通过 `from` 指定来源字段，通过 `resolver` 指定解析器，通过 `forward` 指定方向。 |
| `TransResolver<K, V>` | 码值与译文的批量解析契约；普通解析器由应用实现并注册。 |
| `Dict<K, V, E>` | 字典枚举专用契约。枚举实现后无需手写解析器，正向和反向解析开箱即用。 |
| `TransKit` | 手动翻译入口，提供单对象、集合和对象图三个执行方法。 |
| `@NutTrans` | Spring 方法级翻译开关，由 starter 的 AOP 切面在方法前或返回后触发 `TransKit.applyDeep`。 |

> **方向不能在运行时切换。** `forward = true` 表示从 `from` 字段的码值翻译到标注字段；`forward = false` 表示从标注字段的译文反查到 `from` 字段的码值。

## 使用与 API

### 模块职责

| 模块 | 作用与定位 |
|:---|:---|
| `trans-base` | 基础 API 层：定义翻译标识、解析器接口与字典契约，不参与翻译执行。 |
| `trans-core` | 核心执行层：扫描声明、遍历对象图并批量执行翻译；只提供能力，不决定何时调用 `TransKit`，上层无需装配声明。 |
| `trans-spring-boot-starter` | Spring Boot 集成层：把 `trans-core` 接入容器，自动注册解析器并拦截 `@NutTrans` 方法触发翻译。 |

### trans-base

#### TransResolver<K, V>

翻译解析器接口，负责码值 ↔ 译文解析：

| 方法 | 方向 | 说明 |
|:---|:---|:---|
| `resolveOne(K code)` | 正向 | 解析单个码值，无译文返回 `null`。 |
| `resolveAll(Collection<K>)` | 正向 | 批量解析，未命中的键不出现在结果中。 |
| `reverseResolveOne(V value)` | 反向 | 反查单个译文，无码值返回 `null`；默认抛 `UnsupportedOperationException`。 |
| `reverseResolveAll(Collection<V>)` | 反向 | 批量反查；默认抛 `UnsupportedOperationException`。 |
| `keyType()` | — | default 方法：解析器 `K` 的运行时真实类型，沿接口泛型实参解析，未参数化返回 `Object`。 |
| `valueType()` | — | default 方法：解析器 `V` 的运行时真实类型，语义同 `keyType()`。 |

静态入口：

```java
// 注册解析器：已注册时直接返回现有实例，未注册时用工厂创建并缓存
UserResolver resolver = TransResolver.register(UserResolver.class, UserResolver::new);

// 获取已注册实例
UserResolver cached = TransResolver.get(UserResolver.class);
```

注册要求与方向支持见[翻译规则](#翻译规则)。

#### Dict<K, V, E>

字典枚举专用解析器。枚举实现 `Dict<K, V, E>`（继承 `TransResolver`），其中 `E` 必须是枚举自身类型，普通类无法通过编译。解析委托给按枚举类缓存的 `DictResolver` 索引，**正向和反向翻译开箱即用**，不需要额外实现。

```java
public enum OrderStatusDict implements Dict<Integer, String, OrderStatusDict> {
    PAID(2, "已支付"),
    CANCELLED(3, "已取消");

    private final int code;
    private final String text;

    OrderStatusDict(int code, String text) { this.code = code; this.text = text; }

    @Override public Integer getKey() { return code; }
    @Override public String getValue() { return text; }
}
```

使用：

```java
// 首次取解析器时自动注册并缓存
TransResolver<Integer, String> resolver = TransResolver.get(OrderStatusDict.class);

String translated = resolver.resolveOne(2);           // "已支付"
Integer reversed = resolver.reverseResolveOne("已支付"); // 2
```

#### @TransBind

翻译意图声明在字段上，**执行方向在此确定**：

```java
// 正向：读取 userId，写入 userName
@TransBind(from = "userId", resolver = UserResolver.class)
private String userName;

// 反向：读取 statusText，写入 code
@TransBind(from = "statusText", resolver = OrderStatusDict.class, forward = false)
private Integer code;
```

`resolver` 是解析器实现类 `Class<? extends TransSource>`。执行期按该类取唯一实例，同一解析器不会因声明来源不同而生成多个实例。`forward` 默认为 `true`（正向）。

方向在声明时确定后，执行端只按声明执行，调用方不可切换；完整声明与方向规则见[翻译规则](#翻译规则)。

#### MutableValue&lt;T&gt;

可变值容器：在不可变字段上提供可写槽位，供翻译回填原地更新。纯值载体，不含翻译语义。

- 创建：`new MutableValue<>()`（空容器，内部值为 `null`），写入值用 `set(value)`。
- 读写：`get()` / `set(value)`；聚键读取 `get()`，回填通过 `set()` 原地更新，不替换字段引用。
- JSON 拉平：字段上标注了 Jackson 的 `@JsonValue` / `@JsonCreator`，classpath 存在 Jackson 时序列化直接输出内部值（字段名由宿主类声明决定），反序列化按宿主字段泛型实参解析标量值并包回容器；classpath 无 Jackson 或使用其他序列化框架（Gson 等）时零影响。
- 示例：字段 `MutableValue<String> statusText` 内部值为 `"已支付"` 时，JSON 输出 `"statusText":"已支付"`，而非 `{"value":"已支付"}`。

### trans-core

#### TransKit.apply / applyAll / applyDeep

`TransKit` 是唯一对外执行入口，只暴露 `apply`、`applyAll`、`applyDeep`，并负责入参判空与包装。内部按声明分组、聚键、批量解析，再按解析器组回填。

```java
TransKit.apply(order);        // 只翻译当前 Order 对象
TransKit.applyAll(orders);    // 批量翻译集合，一次任务共用结果表
TransKit.applyDeep(result);   // 先收集对象图，再分组批量翻译
```

**入口选择**

| 入口 | 输入 | 处理范围 |
|:---|:---|:---|
| `apply` | 单个 `Translatable` | 只处理当前对象，不解包容器，不遍历嵌套字段。 |
| `applyAll` | `Collection<? extends Translatable>` | 处理集合中的元素，不进入元素内部字段，不收集嵌套对象。 |
| `applyDeep` | 任意根对象 | 先遍历对象图，发现容器和可钻包装层中的全部 `Translatable`，再批量翻译。 |

**`apply(Translatable)`**

- 参数必须是 `Translatable`，内部包装为单元素集合后走批量路径，同样执行批量解析与回填。
- 不解包容器，也不遍历嵌套字段。
- 入参为 `null` 时零动作。

**`applyAll(Collection<? extends Translatable>)`**

一次任务共用正向、反向两张结果表，执行过程分为四步：

1. 按声明把每个实例登记到其涉及的解析器；同一实例对同一解析器只出现一次。
2. 按解析器组收集待解析键，正向码值与反向译文分别归组。
3. 批量解析：只有某个方向聚到非空键时，才调用对应解析器的 `resolveAll` 或 `reverseResolveAll`；每个解析器的每个方向最多调用一次。
4. 按解析器组回填字段，每组只处理该解析器名下的动作。

边界与顺序：

- 不解包元素内部字段，也不收集嵌套对象。
- 集合为 `null` 或空时零动作；元素为 `null` 时跳过。
- 元素按集合迭代顺序处理；同一元素重复出现时会重复分组与回填。
- 元素类型没有翻译声明时不翻译、不抛异常。
- 同一任务只按本批开始前的字段值翻译，不基于本次写入结果再次翻译。
- 批量入口不重载为 `apply(Collection)`，因为同时实现 `Translatable` 与 `Collection<? extends Translatable>` 的类型会让两个重载无法区分。

**`applyDeep(Object root)`**

- 先由 `ObjectWalker` 收集对象图中的全部 `Translatable` 对象并返回列表；依次解包 `Iterable`、数组、`Map` 值和 `Optional`，再穿透**可钻类型**的实例字段。
- 收集完成后交给 `TranslationTask` 按声明分组，与 `applyAll` 共用后续聚键、批量解析和回填链路。
- 收集阶段只发现对象，不分组、不翻译；翻译阶段写出的对象不再进入本次收集。
- 同一对象与同一容器在一次遍历中只处理一次，共享容器不重复解包。
- 容器自身实现 `Translatable` 时（仅业务自定义的 `Map` / `Iterable` 可能出现），先收集容器自身再解包；容器自身字段不参与下钻。
- 根对象不必实现 `Translatable`。类型选择按运行时类进行，泛型包装、接口或抽象类的实际实现都会按运行时对象继续发现，不解析泛型类型实参。

**内部组件边界**

- `Executor`、`Action`、`ObjectWalker`、`TranslationTask` 不是独立对外执行入口，外部统一通过 `TransKit` 执行。
- 字段访问计划、声明扫描结果与执行器缓存按运行时类型各自维护且不失效，首次使用后的注解变化不生效。

#### 可钻类型配置：TransTraversal

`applyDeep` 的字段穿透范围由 `TransTraversal` 配置。默认只穿透四类容器与 `Translatable` 实现类；其余类型判为标量，不读取其字段。需要穿透的包装层由应用显式登记：

| 方法 | 作用 |
|:---|:---|
| `TransTraversal.register(Class<?>)` | 登记单个可钻类型，按运行时类精确匹配。 |
| `TransTraversal.registerPackage(String)` | 登记业务包前缀，该前缀下的类可钻。 |

规则：

- 可钻类型 = `Translatable` 实现类 ∪ 已登记类 ∪ 已登记包前缀下的类。
- 四类容器（数组、`Map`、`Iterable`、`Optional`）始终解包，不参与登记。
- 未登记的非 `Translatable` 包装层不会被穿透，其内部的 `Translatable` 不会被发现；这是静默行为，不抛异常。
- 登记按类型和包前缀累积，不提供移除；必须在首次 `applyDeep` 之前完成。节点元数据按运行时类用 `ClassValue` 缓存且不失效，晚到的登记对已缓存类型不生效。
- 登记仅影响遍历穿透范围，不改变翻译声明的执行；未被发现的对象即使有声明也不参与翻译。
- 字段穿透跳过标量字段与 JDK 模块声明的字段：标量指基本类型，或 JDK 模块中 `final` 且非容器（`Map` / `Iterable` / `Optional`）的类型（如 `String`、`Integer`、`Date`）；JDK 模块类声明的字段（如 `Throwable.backtrace`）同样跳过，模块规则下不可读且承载不了翻译声明。数组元素为标量时整支判为标量，其余数组逐元素解包。
- 登记入口非线程安全，应在装配期单线程调用。classpath 下模块描述符被忽略，`exports` 不生效；module path 下业务模型所在包需要 `opens <包> to io.github.archtiger.bytebean.core`，否则字段访问器无法生成。

### trans-spring-boot-starter

#### @NutTrans

方法级翻译开关。starter 拦截标注方法后，对指定翻译位置执行 `TransKit.applyDeep`：解包容器并遍历对象图，翻译其中全部 `Translatable` 对象。注解只声明翻译位置，方向与解析器仍由字段声明决定。

| 参数 | 类型 | 默认值 | 说明 |
|:---|:---|:---|:---|
| `value` | `TransPosition` | `RETURN` | 翻译位置。 |

位置含义：

- `RETURN`：方法正常返回后翻译返回值。
- `PARAMETER`：方法执行前翻译每个参数。
- `BOTH`：方法执行前翻译每个参数，返回后翻译返回值，即 `PARAMETER` + `RETURN` 的组合。
- 位置值为 `null` 时零动作。
- 根对象不必实现 `Translatable`；可钻包装层与嵌套对象图中的 `Translatable` 都会被翻译。

```java
@NutTrans
Order detail(Long id);

@NutTrans(TransPosition.PARAMETER)
void save(Order order);

@NutTrans(TransPosition.PARAMETER)
void batchSave(SaveRequest request);

@NutTrans(TransPosition.BOTH)
Order update(Order order);
```

#### Spring Boot 自动装配

引入依赖后会自动装配以下三部分，无需应用方手写配置。

**解析器自动注册**

容器单例全部就绪后，把容器中所有 `TransResolver` 类型的 Bean 批量登记进全局注册表，省去手写 `TransResolver.register`。

- Resolver 只要声明为 Spring Bean（如 `@Component` 或 `@Bean` 方法）即可被识别。
- 注册 key 为去除 CGLIB 代理后的原始类，与 `@TransBind(resolver = XxxResolver.class)` 指定的类型匹配。
- 已注册的类型幂等复用。

**`@NutTrans` 方法拦截**

自动装配一个 AOP 切面，拦截标注 `@NutTrans` 的方法：

- 注解只支持方法级；标在类或字段上不生效。
- `RETURN`：方法正常返回后，对返回值执行 `TransKit.applyDeep`；返回值为 `null` 时零动作。方法抛出异常时不执行翻译。
- `PARAMETER`：方法执行前，对每个参数执行 `TransKit.applyDeep`；参数为 `null` 时跳过。
- `BOTH`：方法执行前翻译每个参数，返回后翻译返回值；两条规则分别适用。
- 翻译过程中抛出的异常直接向上抛出，不静默吞掉；此时方法本身若已执行完毕，返回的是带翻译异常的调用结果。
- starter 不传递 Spring Boot 版本：编译期以 Spring Boot 3.x API 为基线，运行期由应用方 classpath 决定实际版本，Spring Boot 3.x 与 4.x 均可使用。

**可钻类型 yml 登记**

通过 yml 配置 `TransTraversal` 的可钻类型登记，省去手写 `TransTraversal.register` / `registerPackage`：

| 属性 | 类型 | 说明 |
|:---|:---|:---|
| `plant-zen.nut.trans.traversal.types` | `List<Class<?>>` | 可钻类型全限定名，逐个按运行时类精确登记。 |
| `plant-zen.nut.trans.traversal.packages` | `List<String>` | 可钻类型包前缀，按类名前缀匹配。 |

```yaml
plant-zen:
  nut:
    trans:
      traversal:
        types:
          - com.example.dto.Wrapper
        packages:
          - com.example.dto
```

- 容器单例全部就绪后单线程登记，须早于首次 `applyDeep`；未配置时零动作。
- 逐项转发给 `TransTraversal.register` / `TransTraversal.registerPackage`，累积登记、不移除；非法项按[注册与登记期](#注册与登记期)的规则抛异常，不静默跳过。
- 登记仅影响遍历穿透范围，不改变翻译声明的执行；未登记包装层静默跳过，规则见「可钻类型配置：TransTraversal」一节。

## 翻译规则

翻译标识由类型级标记接口 `io.github.archtiger.nut.trans.base.Translatable` 与字段级注解 `@TransBind` 组成。执行结果分为三类：正常翻译、跳过不翻译、无法翻译（抛异常）。

### 正常翻译

**对象、字段与声明**

- 执行对象必须实现 `Translatable`。
- `@TransBind` 标在被写入的字段上，必须给出 `from`（非空的来源字段名，沿继承链向上查找；空字符串或空白视为声明非法）与 `resolver`（解析器实现类）；`forward` 默认为 `true`。
- 子类同名字段遮蔽父类同名字段时，以子类为准。
- 标注字段必须是声明类的 declared 字段，非 `static`、非 `final`、可写。
- 反向翻译时，`from` 指向的码值字段同样必须非 `static`、非 `final`、可写。
- 字段类型为 `io.github.archtiger.nut.trans.base.MutableValue<T>` 时，容器字段本身允许 `final`；聚键读取 `get()`，回填通过 `set()` 原地更新，不替换字段引用。K/V 兼容性按 `T` 判定；`T` 未解析为具体类时按 `Object` 放行。
- origin 字段类型必须可赋值给解析器 `K`，target 字段类型必须可赋值给解析器 `V`。解析器未参数化时，K/V 按 `Object` 处理，任意字段类型均放行。

**冲突约束**

- `from` 与标注字段不能是同一字段。
- 同一字段只允许被一条声明写入，正向和反向声明都计入。
- 标注字段不得同时作为另一条声明的 `from` 字段，否则结果会依赖动作顺序。

**解析器与执行方向**

- 解析器必须已通过 `TransResolver.register` 注册，或者是字典枚举；字典枚举首次获取解析器时按枚举类建索引并注册，同一枚举类只建一份。
- 反向翻译要求解析器覆盖 `reverseResolveAll`。
- `forward = true`：读取 `from` 字段中的码值，任务内调用一次 `resolveAll` 预取，再查正向表写入标注字段。
- `forward = false`：读取标注字段中的译文，任务内调用一次 `reverseResolveAll` 预取，再查反向表写入 `from` 字段。
- 方向由声明端决定，调用方不可在执行时切换。

**深度遍历**

- 需要穿透非 `Translatable` 包装层时，必须在首次 `applyDeep` 之前通过 `TransTraversal` 登记类型或包前缀；Spring Boot 应用也可通过 `plant-zen.nut.trans.traversal` yml 配置登记，见[Spring Boot 自动装配](#spring-boot-自动装配)。

### 跳过不翻译（不抛异常）

- 对象未实现 `Translatable` 时，即使字段标注 `@TransBind`，也不参与声明扫描与翻译。
- 正向 `from` 字段为 `null`、反向标注字段为 `null`，或 `MutableValue<T>` 为 `null` / `get()` 为 `null` 时：不调用解析器、不写入。
- 解析结果未命中该键时不写字段，保留原值；需要清空字段由调用方自行写入 `null`，库不代为清空。
- 其余零动作情形见[零动作](#零动作不抛异常)。

### 无法翻译（抛异常）

**边界原则：框架配置异常由框架负责，数据异常由应用方负责。** 声明、注册、登记及执行期框架自身的非法配置由框架立即抛异常，不吞异常、不静默跳过；解析器实现方在 `resolveAll` / `reverseResolveAll` 内部抛出的异常归实现方，取值未命中或为空按[跳过不翻译（不抛异常）](#跳过不翻译不抛异常)处理。具体异常类型与消息见[异常与边界](#异常与边界)。

- **声明非法**（首次扫描类型时触发）：`@TransBind` 标在 `static` 字段；`from` 为空（空字符串或空白）或沿继承链向上（到 `Object` 前）仍找不到；`from` 与标注字段相同；同一字段被多条声明写入或读写交叉；标注字段不可写，或反向时 `from` 字段不可写；origin / target 字段类型与解析器 K / V 不兼容；注解指定的解析器未注册且非字典枚举（不存在）。
- **字典枚举非法**：key 或 value 为 `null`、重复 key 或 value、非 enum 声明类。
- **注册与登记非法**：`TransResolver.get(null)`、注册类型为 `null`、工厂为 `null` 或返回 `null`、`TransTraversal.register(null)`、包前缀为 `null` 或空。
- **执行期失败**：反向翻译时解析器未覆盖 `reverseResolveAll`；对象图遍历深度超过 1000 层；`applyDeep` 穿透字段时反射读值被模块规则拒绝；回填写值失败。

## 异常与边界

以下只列框架主动抛出的配置异常，按触发时机分组；解析器实现方内部抛出的数据异常不在本清单内。

### 声明扫描期（首次 `Executor.get(type)` 触发，结果按类缓存不失效）

| 触发场景 | 异常类型 | 消息 |
|:---|:---|:---|
| 标了 `@TransBind` 的字段是 static | `IllegalStateException` | `io.github.archtiger.nut.trans.base.TransBind field <字段名> in <声明类> must not be static` |
| `from` 为空（空字符串或空白） | `IllegalStateException` | `io.github.archtiger.nut.trans.base.TransBind from must not be blank in <标注字段名> of <声明类>` |
| `from` 指定的来源字段沿继承链向上（到 Object 前）仍找不到 | `IllegalStateException` | `Origin field <字段名> not reachable from <声明类> (checked up to Object)` |
| 同一目标字段被多条 `@TransBind` 声明写入 | `IllegalStateException` | `Field <目标字段名> has more than one translation declaration in <类>` |
| 声明类没有任何可访问字段（`FieldAccessors.of` 返回空） | `IllegalStateException` | `No accessible field in <类>` |
| 来源字段（正向 origin / 反向 target）的 getter 索引不可用 | `IllegalStateException` | `<Origin\|Target> field <字段名> not found in <类>` |
| 目标字段（正向 target / 反向 origin）的 setter 索引不可用 | `IllegalStateException` | `<Target\|Origin> field <字段名> not writable in <类>` |
| 来源字段与目标字段是同一字段 | `IllegalStateException` | `Origin and target must differ: <origin 字段> in <类>` |
| 同一写字段被多条声明写入 | `IllegalStateException` | `Field <字段名> written by more than one declaration in <类>` |
| 某字段被一条声明写入、同时被另一条声明读取（读写交叉） | `IllegalStateException` | `Field <字段名> written by one declaration and read by another, so the result depends on action order: <类>` |
| origin 字段类型不能赋值给解析器 K（码值类型） | `IllegalStateException` | `Origin field <origin 字段> of type <字段类型> is not assignable to resolver key type <K 类型> of <解析器类> in <target 字段>` |
| target 字段类型不能赋值给解析器 V（译文类型） | `IllegalStateException` | `Target field <target 字段> of type <字段类型> is not assignable to resolver value type <V 类型> of <解析器类> in <origin 字段>` |
| 注解指定的解析器类型未注册且非字典枚举 | `IllegalStateException` | `Resolver <解析器类全名> not registered` |
| 字典枚举的 key 为 null | `NullPointerException` | （`Objects.requireNonNull` 默认消息，`dict.getKey()` 不能为 null） |
| 字典枚举的 value 为 null | `NullPointerException` | （`Objects.requireNonNull` 默认消息，`dict.getValue()` 不能为 null） |
| 字典枚举不是 enum 声明类（如普通类实现 Dict，编译期已被自类型上界拒绝，运行期兜底） | `IllegalStateException` | `Dict implementation <类> must be an enum declaration class` |
| 字典枚举存在重复 key | `IllegalStateException` | `Duplicate key <key> in <枚举类>` |
| 字典枚举存在重复 value | `IllegalStateException` | `Duplicate value <value> in <枚举类>` |

### 注册与登记期

| 触发场景 | 异常类型 | 消息 |
|:---|:---|:---|
| `TransResolver.get(null)` | `NullPointerException` | `key must not be null` |
| `TransResolver.register(null, factory)` | `NullPointerException` | `key must not be null` |
| `TransResolver.register(type, null)` | `NullPointerException` | `factory must not be null` |
| `TransResolver.register(type, factory)` 的工厂返回 null | `NullPointerException` | `factory returned null` |
| `TransTraversal.register(null)` | `NullPointerException` | `type must not be null` |
| `TransTraversal.registerPackage(null \| "")` | `IllegalArgumentException` | `package prefix must not be null or empty` |

yml 配置中的类型名无法加载或登记项非法时，按同样规则在容器启动期失败。

### 执行期（`TransKit.apply / applyAll / applyDeep`）

| 触发场景 | 异常类型 | 消息 |
|:---|:---|:---|
| 反向翻译时解析器未覆盖 `reverseResolveAll`（用了默认实现） | `UnsupportedOperationException` | `<解析器类全名> does not support reverse translation` |
| 对象图遍历深度超过 1000 层 | `IllegalStateException` | `Object graph traversal exceeds max depth 1000` |
| `applyDeep` 穿透字段时反射读值被模块规则拒绝（`IllegalAccessException`） | `IllegalStateException` | `Field <字段名> not readable in <运行时类>` |
| 回填时反射写值失败（如类型不兼容） | `IllegalStateException` | `Failed to write field <字段名> of <运行时类>: <底层异常消息>` |

### 失败边界

- 字段不可读或声明非法时立即抛出，不静默跳过。
- 不保证原子性：正反两个方向的批量解析都在回填前完成，解析器异常时本次任务零写入；回填按解析器组逐实例推进，字段访问或写入抛异常时，异常带字段名，已写入的字段不回滚，本次任务剩余动作与对象不再执行。

### 零动作（不抛异常）

以下行为按契约静默处理：`apply / applyAll / applyDeep` 入参为 `null` 或空集合；元素为 `null` 时跳过；实例无翻译声明时零动作；origin（正向）/ target（反向）字段为 `null` 时跳过；`MutableValue` 容器字段为 `null` 或 `get()` 为 `null` 时跳过；解析结果未命中该键时不写字段；`applyDeep` 根对象不实现 `Translatable`；可钻类型未登记的非 `Translatable` 包装层不穿透；`@NutTrans` 注解标在类或字段上不生效。

### 尚未纳入契约的范围

事务与回滚、跨任务译文缓存、翻译器注册表的线程安全、批量预取的分批大小上限尚未定义，不属于本契约。

## 执行流程

```mermaid
flowchart TD
    A1[TransKit.apply 单对象] --> S1[包装为单元素集合]
    S1 --> G[按声明分组：TranslationTask 按执行器的解析器集合登记实例<br/>同一实例对同一解析器只出现一次]
    A2[TransKit.applyAll Collection] --> G
    A3[TransKit.applyDeep] --> W[ObjectWalker 收集]
    W --> B{发现 Translatable 实例?}
    B -- 否 --> W
    B -- 是 --> L[加入返回列表]
    L --> W
    W -->|收集完成| G
    G --> COL[阶段1 按解析器组聚键：Action.readKey 返回本动作的输入键<br/>每组只处理该解析器的动作<br/>产出按 resolver 分组、按方向分开的待解析键]
    COL --> LOAD[阶段2 批量解析<br/>某方向聚到非空键才调用：resolveAll / reverseResolveAll 各自最多一次<br/>结果非空才建成正/反两张私有结果表]
    LOAD --> AP[阶段3 按解析器组只读回填：Action.apply<br/>正向查正向表<br/>反向查反向表]
    AP --> Z[结束]
```

统一执行链路：

- `apply(Translatable)` 包装为单元素集合后走同一批量路径。
- `applyAll` 直接进入分组、聚键、解析和回填。
- `applyDeep` 先收集完整对象图，再按声明分组并走同一执行链；翻译阶段写出的对象不进入本次收集。

运行时结构：

- 执行期只按构建期解析的字段索引读写，不反射、不查注册表；方向在构建期编码进动作分组。
- 执行器计划由 `Executor` 按类缓存；深度遍历的字段访问计划由 `NodeClassifier` 按运行时类用 `ClassValue` 持有，`ObjectWalker` 经 `NodeClassifier.get` 取用；`TransKit` 不持有缓存与任务状态。
- `Executor.get(type)` 首次调用时按运行时类型构建计划：读取 `TransDeclarationRegistry` 元数据，用 `FieldAccessors` 解析字段索引，之后由 `ClassValue` 缓存且不失效。
- 分组、收集与回填复用同一份计划：按解析器组把待解析键并入正、反两组聚合表，由 `TranslationTask` 按方向批量解析，建成任务内私有的正、反两张结果表；回填阶段只读两张表写字段，生产方与消费方只通过这两张表传递信息。
- `ObjectWalker` 不按声明类型预剪枝；同一实例只收集一次，按 DFS 先序返回 `List<Translatable>`，不分组。

## License

本项目基于 [Apache License 2.0](LICENSE) 开源。
