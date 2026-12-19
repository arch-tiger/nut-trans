# `TransKit#apply(Collection<Translatable>)` 解耦评审

> 范围：只做设计分析，未修改任何生产代码，未执行 git 写操作。
> 方法：静态阅读 `trans-core/src/main/java` 全部 16 个源文件 + `README.md` + `AGENTS.md` + `docs/`（索引、设计规范、ai-翻译执行路径、算法、场景）。本机无 JDK / Maven（`java: command not found`），且仓库无 `src/test`，结论全部来自代码与契约文本，未做编译或运行验证。

## 0. 结论

**部分解耦。**

数据流方向解耦得不错：入口收敛到 `apply(Collection)`，发现（walker）、执行（executor/action）、解析（resolver）三层边界明确，生产方与消费方只通过 `TransContext` 传递信息，`TransKit` 自身不持有缓存与实例状态。

耦合集中在**装配方向**：门面与执行链全部通过静态方法 + 静态 `ClassValue` 缓存互相触达，没有可注入的接缝；扩展点里只有 `TransResolver` 真正可替换，`policy`、`executor`、`context` 是封闭实现，`dict` 被绑死在枚举与全局缓存上；`Hutool` 类型出现在公开签名中。

一句判断：**运行期数据解耦，装配期完全耦合；扩展点名字齐全，但只有一个是真接口。**

## 1. 逐项判定

| # | 问题 | 判定 |
| :--- | :--- | :--- |
| 1 | 依赖具体实现类 / 静态全局状态 / 单例 | **耦合**：对 4 个具体类型静态调用 + 5 处全局静态缓存 + 1 个显式单例 |
| 2 | 执行期经注册表或上下文隐式查找 | **是**：`TransRegistry` 懒查询、`TransResolverCache` 全局查找、`Dict` 每次查找；调用方需感知装配时序 |
| 3 | 集合遍历 / 单对象翻译 / 执行器调度是否同层 | **部分混层**：入口分层清晰，但门面兼任"预取器 + 分发器"，预取抽象缺失 |
| 4 | ByteBean / Hutool 依赖是否限制在边界内 | **一半**：ByteBean 干净；Hutool 泄漏到公开签名 |
| 5 | resolver / policy / dict / executor 可替换性 | **仅 resolver 可替换**（来源仍是全局）；policy / executor / context 封闭，dict 绑枚举 |
| 6 | 线程安全与上下文生命周期隐含约束 | **任务内安全**，但存在 4 条未声明的隐含约束 |

## 2. 证据

### 2.1 问题 1：对具体实现、静态状态、单例的依赖

`TransKit` 自身无字段、构造器私有（[TransKit.java](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/TransKit.java#L21-L24)），但编排体里全是静态调用：

| 位置 | 依赖 | 性质 |
| :--- | :--- | :--- |
| [TransKit.java#L69](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/TransKit.java#L69) | `TransContext.of()` | 具体 `final` 类，无接口；无法替换为自定义上下文 |
| [TransKit.java#L71](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/TransKit.java#L71) | `TransExecutor.collect(...)` | 静态方法，绑定具体执行器 |
| [TransKit.java#L77](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/TransKit.java#L77) | `TransExecutor.get(type).apply(...)` | 静态服务定位 + 逐元素分发 |
| [TransKit.java#L38](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/TransKit.java#L38) | `TransObjectWalker.INSTANCE` | 显式单例（[TransObjectWalker.java#L27](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/walker/TransObjectWalker.java#L27)） |

全局静态状态共 5 处，均无清理入口、无注入点：

- `TransRegistry.CACHE`（[TransRegistry.java#L16-L21](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/TransRegistry.java#L16-L21)）
- `TransExecutor.CACHE`（[TransExecutor.java#L20-L26](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/executor/TransExecutor.java#L20-L26)）
- `TransObjectWalker.DESCENDABLE` / `OPAQUE_ARRAY_COMPONENTS` / `PLANS`（[TransObjectWalker.java#L40-L75](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/walker/TransObjectWalker.java#L40-L75)）
- `TransResolverCache.CACHE`（[TransResolverCache.java#L15-L20](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/resolver/TransResolverCache.java#L15-L20)）

正面之处：全部用 `ClassValue` 而非 `static Map`，键生命周期跟随类，不会造成 classloader 泄漏，并发读无锁。代价是**不可重置**：同一 JVM 内不同测试/租户无法各自装配一套元数据与解析器。

判定：`TransKit` 是"无状态但硬编码"的门面——状态外置到静态缓存，耦合以编译期静态调用的形式存在，不是以字段持有的形式存在。

### 2.2 问题 2：隐式查找与装配时序

三处隐式查找，调用方看不到，但必须遵守先后顺序：

1. **元数据懒查询**：`TransExecutor.build` 在首次翻译某类型时才 `TransRegistry.get(type)`（[TransExecutor.java#L76](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/executor/TransExecutor.java#L76)）。缓存不失效（README 第 183 行、`docs/设计规范.md` 第 27 行），故"注册必须先于该类型第一次翻译"是全局时序约束。
2. **解析器实例全局查找**：`@TransBinding.resolver = X.class` 只携带 `Class`（[TransBinding.java#L29](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/TransBinding.java#L29)），执行前必须由应用侧 `TransResolver.register` 把实例放进全局缓存（[TransResolver.java#L36-L38](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/resolver/TransResolver.java#L36-L38)），再用 `TransResolver.of` 取回实例交给 `TransMeta.of(Field, resolver)`（[TransMeta.java#L62-L73](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/TransMeta.java#L62-L73)）。核心不扫描注解，装配模块必须自己完成"Class → 已注册实例 → TransMeta → register"的三步，缺一步在运行期才抛 `IllegalStateException`。
3. **字典每次查找**：`Dict.resolver()` 每次解析都走 `TransResolver.of(enumClass)` 的全局查找（[Dict.java#L41-L44](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/dict/Dict.java#L41-L44)）——字典能力被绑在全局缓存上，无法按任务注入字典源。

另有一处隐式协议：`TransContext` 声称"命名空间与键/值的含义由调用方决定，本类只负责存储"（[TransContext.java#L8-L9](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/TransContext.java#L8-L9)），但门面把命名空间裸强转为解析器：

```java
final TransResolver resolver = (TransResolver) namespace;   // TransKit.java#L95
```

命名空间的领域语义只存活在这个未检查强转里，没有编译期约束，也没有类型化的收窄。README 第 90 行"业务代码不直接调用上下文方法"同样只能靠约定——`TransContext` 的 `load/putAll/get/namespaces/keysOf` 全部 public（[TransContext.java#L39-L80](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/TransContext.java#L39-L80)）。

判定：是，执行期存在服务定位器式隐式查找；调用方不需要写装配代码，但**必须感知装配顺序与完整性**，这与 README 第 46-49 行"core 只提供能力、不负责装配"的分工自洽，却与"门面唯一入口、调用方无需感知内部"的直觉不符。

### 2.3 问题 3：分层是否混在一起

**入口层是干净的**：

- `apply(Translatable)` 只做判空 + 包装，不重复实现任何流程（[TransKit.java#L49-L54](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/TransKit.java#L49-L54)）；
- `applyDeep(Object)` 只做判空 + 收集 + 委托（[TransKit.java#L34-L39](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/TransKit.java#L34-L39)）；
- 集合遍历本身没有和单对象翻译纠缠：单对象是集合的特例，方向正确。

**门面内部混了三件事**（[TransKit.java#L65-L98](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/TransKit.java#L65-L98)）：

1. 任务生命周期（建上下文、`finally` 释放）；
2. 阶段编排（收集 → 预取 → 回填）；
3. 预取实现（遍历命名空间、调 `resolveAll`、写快照）——这是**领域语义**，不是编排语义。

第 3 点有直接的反证：`TransAction` 的类注释写着"码值收集与预取由**预取器**负责"（[TransAction.java#L17](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/executor/TransAction.java#L17)），但代码里不存在"预取器"这个类型，实际是门面的私有方法 `prefetch`（[TransKit.java#L88-L98](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/TransKit.java#L88-L98)）。文档承诺的组件没有落地，门面替它承担了职责。

另有一处真实的正确性边界来自分层方式：集合被迭代两遍——`collect` 内一遍（[TransExecutor.java#L42-L55](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/executor/TransExecutor.java#L42-L55)），回填循环一遍（[TransKit.java#L73-L78](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/TransKit.java#L73-L78)）。若入参是并发集合、一次性视图，或两遍之间集合被修改，两遍看到的元素集不同，结果是静默漏翻译，README 未声明"集合必须可重复迭代且两遍稳定"。

判定：入口与遍历分层正确；"预取 + 分发"与门面同层，属于编排层过薄导致的职责堆积。

### 2.4 问题 4：第三方依赖边界

**ByteBean —— 边界干净。** `FieldAccessors` 只出现在三个地方，且都不进 `TransKit` / `TransMeta` / `TransResolver` / `TransBinding` 的公开签名：

- `TransExecutor` 字段与构建（[TransExecutor.java#L28-L34](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/executor/TransExecutor.java#L28-L34)、[#L81-L100](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/executor/TransExecutor.java#L81-L100)）
- `TransAction`（包内 record，[TransAction.java#L22-L26](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/executor/TransAction.java#L22-L26)）
- `TransObjectWalker` 的私有 `FieldTraversalPlan`（[TransObjectWalker.java#L238-L239](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/walker/TransObjectWalker.java#L238-L239)）

也就是说 ByteBean 被限制在 executor 与 walker 两个适配层，方向是"内部实现依赖外部库"，符合依赖倒置。唯一小瑕疵：`TransExecutor` 公开、`TransAction` 包内，但 `TransAction.apply(FieldAccessors, ...)` 把 ByteBean 类型带进了包内签名；跨包不可见，风险可控。

**Hutool —— 泄漏到公开契约。** `TransMeta.of(Func1, Func1, ...)` 直接暴露 `cn.hutool.core.lang.func.Func1`（[TransMeta.java#L3-L4](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/TransMeta.java#L3-L4)、[#L37-L54](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/TransMeta.java#L37-L54)），并由 `LambdaUtil.getFieldName` 反射取名（[TransMeta.java#L51-L52](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/TransMeta.java#L51-L52)）。后果：

- 任何使用者都必须传递依赖 Hutool，且版本被锁在 `5.8.48`（根 `pom.xml` 第 21 行）；
- `LambdaUtil` 只能从**方法引用**提取字段名，传普通 lambda 会在运行期失败——这条约束没有写进 README 也没有写进 javadoc；
- README 规则 7 明确"除 `Supplier` 外不得直接暴露 JDK 泛型函数式类型"，于是用 Hutool 类型绕开了禁令，但代价是把第三方类型写进了对外契约。

判定：ByteBean 边界合格；Hutool 边界不合格。

### 2.5 问题 5：扩展点可替换性与签名泄漏

| 扩展点 | 是否可替换 | 证据 |
| :--- | :--- | :--- |
| `TransResolver` | **是**（唯一真接口） | 接口 + 默认方法（[TransResolver.java#L16-L65](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/resolver/TransResolver.java#L16-L65)），执行链只按接口调用 |
| `TransPolicy` | **否**，封闭枚举 | 枚举只有两个常量（[TransPolicy.java#L9-L16](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/policy/TransPolicy.java#L9-L16)），执行端以 `if (forward()) ... else ...` 硬分支（[TransAction.java#L35-L59](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/executor/TransAction.java#L35-L59)），新增策略必须改执行器；而 javadoc 却承诺"后续可扩展数据源策略等"（[TransPolicy.java#L4](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/policy/TransPolicy.java#L4)） |
| `Dict` | **否**，绑死枚举 + 全局缓存 | 只能读 `getEnumConstants` 且键/值非空唯一（[DictResolver.java#L16-L33](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/dict/DictResolver.java#L16-L33)）；解析委托经全局缓存查找（[Dict.java#L41-L44](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/dict/Dict.java#L41-L44)）。数据库字典只能另写 resolver，复不了这层 |
| `TransExecutor` | **否**，final + 静态缓存 | 类 final（[TransExecutor.java#L18](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/executor/TransExecutor.java#L18)），收集/取用均为静态（[#L40](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/executor/TransExecutor.java#L40)、[#L71](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/executor/TransExecutor.java#L71)），无法装饰（埋点、批量上限、降级） |
| `TransContext` | **否**，final 具体类 | [TransContext.java#L15](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/TransContext.java#L15) |

签名泄漏（内部类型出现在公开面）：

- `TransExecutor.collect(Collection<Translatable>)` 与 `get(Class<? extends Translatable>)` 是 public，且 `get` 内部对入参做强转（[TransExecutor.java#L23-L25](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/executor/TransExecutor.java#L23-L25)）；`apply(Translatable, TransContext)` 也 public（[#L62](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/executor/TransExecutor.java#L62)）。README 第 180 行说它们"不属于独立对外执行入口"，只能靠文档约束，可见性没有兜住。
- `TransResolver` 接口同时是**能力接口**（`resolveAll` / `resolveOne`）和**服务定位器**（静态 `of` / `register`，[TransResolver.java#L24-L38](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/resolver/TransResolver.java#L24-L38)）。实现类被迫与全局缓存同生共死，无法做到"一个任务一套解析器实例"。
- `TransContext` 的写接口（`load` / `putAll`）对包外公开，README 第 90 行"业务代码不直接调用"无机制保障。
- `TransExecutor` 存在隐式不变量 `accessors == null ⇔ actions.length == 0`（[TransExecutor.java#L78](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/executor/TransExecutor.java#L78) 与 `collect` 第 49 行直接使用 `accessors`），靠构造路径保证，没有类型保证。

判定：扩展点是"名义齐全、实质单一"。`resolver` 可替换但来源全局；`policy` / `executor` / `context` 是封闭实现；`dict` 退化为枚举专用捷径。

### 2.6 问题 6：线程安全与上下文生命周期

**做对的部分：**

- 上下文一次调用一个实例，`finally` 显式释放（[TransKit.java#L69-L81](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/TransKit.java#L69-L81)），含异常路径；
- 上下文非线程安全已被 javadoc 与 README 第 96 行明确声明（[TransContext.java#L10](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/TransContext.java#L10)），任务内单线程使用，`namespaces()` 遍历与 `putAll` 写的是两个不同 Map，无 CME 风险；
- 执行器与动作构建后不可变（`final` 字段 + record），`ClassValue` 保证单次构建与安全发布。

**未声明的隐含约束（按风险排序）：**

1. **解析器必须线程安全。** 实例全局共享（`TransResolverCache`），必然被多线程并发调用 `resolveAll` / `reverseResolveOne`；`TransResolver` 接口注释未提，README 第 294 行还明确把"翻译器注册表的线程安全"划在契约之外。这等于把线程安全责任隐式推给使用者。
2. **入参集合必须可重复迭代且两遍稳定。** 见 2.3；并发集合或惰性视图会静默漏翻译，无检测。
3. **注册必须先于同类型首次翻译，且缓存永不失效。** README 第 183 行有声明，但属于**全局生命周期**约束：热更新、租户隔离、测试间隔离都不可能，同一 JVM 内两次装配无法共存。
4. **解析器实例可能被多建。** 并发首次 `register` 时"可能多建实例，最终只缓存一个"（[TransResolverCache.java#L37-L48](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/resolver/TransResolverCache.java#L37-L48)）；持有连接/本地缓存的解析器会泄漏多余实例，且不同线程可能各自持有不同实例（`TransMeta` 存的是实例而非类型）。

附带两点并发-可见性瑕疵（不构成 bug，但削弱一致性）：

- `TransRegistry.get` 返回的是 `ConcurrentHashMap` 的 **live 视图**而非快照（[TransRegistry.java#L39-L41](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/TransRegistry.java#L39-L41)），执行器构建与并发注册交错时，动作集取决于遍历时刻；
- `REVERSE` 路径逐条 `reverseResolveOne`（[TransAction.java#L57](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/executor/TransAction.java#L57)），默认实现又退化为单元素 `singleton` + `reverseResolveAll`（[TransResolver.java#L55-L65](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/resolver/TransResolver.java#L55-L65)）——每元素一次 Map 分配、一次查找，与 FORWARD 的批量预取不对称，是"策略混在动作里"的连带性能代价。

判定：任务级生命周期管理合格；跨任务共享部分（解析器实例、类型缓存）没有任何并发契约。

## 3. 最小改进建议

按"改动量 / 收益"排序。前两条是纯内部改动，不动对外契约；第 3、4 条修改公开 API，须先改 `README.md`（对外契约唯一来源），属于需你决策的项，此处只列方案。

### 建议 1（内部，3 行）：入参快照，消除双遍迭代约束

在门面入口一次性拷贝成 `List`，收集与回填共用同一副本：

```java
public static void apply(Collection<? extends Translatable> source) {
    if (source == null || source.isEmpty()) {
        return;
    }
    final List<Translatable> instances = new ArrayList<>(source.size());
    for (Translatable instance : source) {
        if (instance != null) {
            instances.add(instance);
        }
    }
    if (instances.isEmpty()) {
        return;
    }
    final TransContext context = TransContext.of();
    try {
        context.load(TransExecutor.collect(instances));
        prefetch(context);
        for (Translatable instance : instances) {
            TransExecutor.get(instance.getClass()).apply(instance, context);
        }
    } finally {
        context.release();
    }
}
```

同时把 `Collection<Translatable>` 放宽为 `Collection<? extends Translatable>`：现状下 README 第 171 行的 `TransKit.apply(orders)`（`List<Order>`）无法编译，因为泛型不协变。`TransExecutor.collect` 的形参同步放宽。

### 建议 2（内部，1 行）：去掉未检查强转

用 `instanceof` 模式匹配替代裸强转，把"命名空间即解析器"这条隐式协议收进一处可读判断：

```java
@SuppressWarnings({"unchecked", "rawtypes"})
private static void prefetch(TransContext context) {
    for (Object namespace : context.namespaces()) {
        if (!(namespace instanceof TransResolver resolver)) {
            continue;
        }
        final Set<Object> keys = context.keysOf(namespace);
        if (keys.isEmpty()) {
            continue;
        }
        context.putAll(namespace, resolver.resolveAll(keys));
    }
}
```

（`@SuppressWarnings` 移到方法级别即可；`resolveAll` 的原始类型调用仍需压制。）

### 建议 3（内部，1 行）：注册表返回快照

`TransRegistry.get` 改为 `Map.copyOf(CACHE.get(type))`，让执行器构建看到一致的动作集，代价是一次小 Map 拷贝（每类一次）。

### 建议 4（公开 API，须先改 README）：切断 Hutool 泄漏

保留 record 主构造器 `(String originName, String targetName, TransResolver, TransPolicy)`，把 `Func1` 重载整体迁到扩展模块（`trans-mybatis-plus` 或新建 `trans-hutool`），核心只保留：

```java
public static <T extends Translatable, K, V> TransMeta<K, V> of(
        String originName, String targetName, TransResolver<K, V> resolver) {
    return of(originName, targetName, resolver, TransPolicy.FORWARD);
}
```

这样核心库对外不需要 Hutool；`pom.xml` 中 `hutool-core` 可降到 `provided` 或移除。**注意**：这会改变 README 第 130-147 行声明的公开 API，属于对外契约变更，需你确认后再动。

### 建议 5（公开契约，须先改 README）：`TransPolicy` 二选一

- 若短期不扩展：删除 `TransPolicy` javadoc 中"后续可扩展数据源策略等"的承诺（[TransPolicy.java#L4](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/policy/TransPolicy.java#L4)），并把 `TransAction` 的 `if/else` 写成穷举 switch，新增常量即编译失败；
- 若确要扩展：把方向改成策略对象（`TransPolicy` 接口 + 两个实现 + `Map<TransPolicy, ActionHandler>`），由 `TransMeta` 持有策略实例而非枚举。这是结构性改动，建议列为下一版本议题，不在本次落地。

### 建议 6（结构性，暂不做）：把装配收成可注入的一条缝

现状的问题是"门面 → 静态缓存"这条边不可替换。若将来要做测试隔离、多租户或埋点，最小值是一个包内装配入口，而不是把整套依赖注入引入：

```java
// 包内可见，TransKit 默认使用 STANDARD；测试可替换为隔离装配
interface TransAssembly {
    TransContext newContext();
    TransExecutor executorOf(Class<? extends Translatable> type);
    Map<Object, Set<Object>> collect(Collection<? extends Translatable> instances);
    List<Translatable> walk(Object root);
}
```

不引入 Spring、不改公开 API，但能把 5 处静态缓存收敛为一个可替换点。建议留到有明确需求时再做，避免过早抽象。

## 4. 顺带发现的契约/文档缺口（只上报，未修改）

按 `AGENTS.md` 3.2 "缺失即暂停"，以下不在本次改动范围，需你裁决：

1. **包路径与 README 不一致**：README 第 51 行称核心 API 在 `io.github.archtiger.nut.trans`、字典在 `io.github.archtiger.nut.trans.dict`，实际为 `...nut.trans.core` 与 `...nut.trans.core.dict`。
2. **`TransResolver` javadoc 有半句残文**："或用 `register(Class, Supplier)` 按需创建。"（[TransResolver.java#L11](file:///workspace/nut-trans-qnq2490g/trans-core/src/main/java/io/github/archtiger/nut/trans/core/resolver/TransResolver.java#L11)）缺主语，前半句在 `Dict` 与 README 里，可判定为无效注释。
3. **`ai-翻译执行路径.md` 第 188 行**称元数据缓存在 `TransRegistry.transMetaCache`，实际字段名是 `CACHE`。
4. **`TransAction` 注释引用了不存在的"预取器"**（见 2.3）。
5. **`docs/文档索引.md` 第 22-64 行**有 6 个标题完全相同的 `### ../trans-core/.../core` 分组，职责区分只在表内容里；分组标题不带子包名，与索引"按路径分组"的规则不符。
6. **仓库无 `src/test`**：`docs/测试规范.md` 已定义测试规则，但核心零测试，上述线程安全与缓存语义均无可执行证据。
