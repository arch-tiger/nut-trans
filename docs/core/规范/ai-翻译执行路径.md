# 翻译执行路径

本文按当前源码说明 `TransKit` 从入口到字段读写、解析器调用的执行过程。`@Trans` 的拦截和参数选择由上层模块负责，本文从 `TransKit` 开始。

## 1. 调用链

```text
TransKit.apply(instance)
└─ 包装为单元素集合 → TransKit.applyAll(collection)

TransKit.applyAll(collection)
├─ 阶段1 聚键：切成同类连续段，段内按动作主序（动作外层、对象内层）
│  │  ├─ 每段取一次执行器与动作元数据，段内按动作主序
│  │  └─ 每个动作取一次解析器与聚合集合，逐对象读字段后并入 Map<resolver, Set<键>>
│  ├─ 阶段2 createContext 解析并建表                        ← 一次任务一个上下文，返回即密封
│  │  ├─ 每个解析器正向一次 resolveAll、反向一次 reverseResolveAll
│  │  └─ TransContext.of(forward, reverse) 只装载：不解析、不拷贝（lookup 私有）
│  └─ 阶段3 只读回填：同样切段，段内按动作主序
│     └─ TransAction.applySegment(accessors, segment, context)
│        ├─ 每动作取一次结果表（forwardTable / reverseTable），段内复用
│        ├─ FORWARD：逐对象读 origin → 表取值 → 写 target
│        └─ REVERSE：逐对象读 target → 表取值 → 写 origin

首次遍历到某类型时 TransExecutor.get(type) 触发 build(type)，聚键与回填共用这份计划：
├─ TransBindingScanner.scan(type) 扫描字段上的 @TransBinding 补注册（只补缺，手动注册在先）
├─ TransRegistry.get(type)
└─ FieldAccessors 解析 origin / target 字段索引，构建 TransAction 数组并缓存

TransKit.applyDeep(root)
└─ TransObjectWalker.apply(root)            ← 只收集，不聚键
   └─ visit / walk 递归遍历运行时对象图
      ├─ 遇到 Translatable：加入返回列表，不执行翻译
      └─ 按节点元数据 NODES 读取实例字段，继续 visit
   └─ 返回 List<Translatable> → TransKit.applyAll(collection) 走阶段1~3
```

| 组件 | 执行职责 |
| :--- | :--- |
| `TransKit` | 对外只暴露 `apply` / `applyAll` / `applyDeep` 三个入口：判空、把单对象包装为集合、创建上下文并向下传递，不持有缓存、不做字段读写 |
| `TransBatch` | 把集合切成同类连续段（按下标切片，不复制元素），逐段调用执行器聚键与回填；null 作段边界跳过 |
| `TransContext` | 按解析器分组的正/反两张解析结果表；由 `TransKit.createContext` 解析后装载，`of` 不解析、不拷贝，返回即密封；只在类型上依赖解析器作命名空间；位于不导出的 `internal` 包，外部不可见 |
| `TransObjectWalker` | 解包容器（同一容器只解包一次，容器自身实现 `Translatable` 时一并收集）、遍历实例字段、去重，返回 `Translatable` 列表并可逐个回调调用方，不执行翻译 |
| `TransExecutor` | 按运行时类型缓存一组 `TransAction`，收集阶段按方向产出待解析键（不接触上下文），回填阶段执行动作 |
| `TransAction` | 只做查表回填：FORWARD 查正向表写 target，REVERSE 查反向表写 origin；不收集、不登记 |
| `TransRegistry` | 提供类型已注册的 `TransMeta`，执行器构建时读取；同码值字段先到先得 |
| `TransBindingScanner` | 执行器首次构建时扫描字段注解补注册，沿继承链、子类先于父类，只补缺 |
| `TransMeta` | 提供字段名、解析器实例和 `FORWARD` / `REVERSE` 策略 |

## 2. 总体流程

```mermaid
flowchart TD
    Start(["调用方"]) --> Kit{"TransKit 入口"}

    Kit -->|"apply(instance)"| A0{"instance == null?"}
    A0 -->|"是"| End0(["直接返回"])
    A0 -->|"否"| Wrap["包装为单元素集合"]
    Wrap --> Ctx

    Kit -->|"applyAll(collection)"| L0{"集合 == null 或空?"}
    L0 -->|"是"| End0
    L0 -->|"否"| Collect["阶段1：executor.collectSegment(段, forward, reverse)<br/>复用执行计划、跳过 null<br/>FORWARD 读 origin、REVERSE 读 target，直接并入聚合表"]
    Collect --> Load["阶段2：TransKit.createContext<br/>每个 resolver 正向一次 resolveAll、反向一次 reverseResolveAll<br/>TransContext.of(forward, reverse) 只装载<br/>返回即密封，只读"]
    Load --> Backfill["阶段3：只读回填<br/>切同类连续段，段内按动作主序；每动作取一次结果表"]
    Backfill --> LEnd(["apply 返回"])

    Kit -->|"applyDeep(root)"| D0{"root == null?"}
    D0 -->|"是"| End0
    D0 -->|"否"| DApply["TransObjectWalker.apply(root) 返回列表<br/>再按同类连续段聚键"]
    DApply --> Visit["visit(root, 0)<br/>depth > 1000 抛 IllegalStateException"]

    Visit --> VNull{"value == null?"}
    VNull -->|"是"| VReturn["结束当前分支"]
    VNull -->|"否"| VKind{"NODES.get(运行时类) 的类别"}
    VKind -->|"数组"| VArray["元素类型不可承载翻译声明时该类记为标量<br/>否则身份去重后按 (Object[]) 下标逐个取元素"]
    VKind -->|"Map"| VMap["自身是 Translatable 时先收集自身<br/>再遍历 map.values()"]
    VKind -->|"Iterable"| VIterable["自身是 Translatable 时先收集自身<br/>再逐个取元素"]
    VKind -->|"Optional"| VOptional["有值时取出"]
    VArray --> Visit
    VMap --> Visit
    VIterable --> Visit
    VOptional --> Visit

    VKind -->|"JDK 标量"| Skip["直接返回"]
    VKind -->|"其他对象"| Walk["walk(instance, node, depth)"]
    Walk --> DTrans{"节点可翻译?"}
    DTrans -->|"是"| Seen{"首次写入身份集合?"}
    Seen -->|"false"| VReturn
    Seen -->|"true"| Collect["加入 found，不执行"]
    Collect --> DPlan
    DTrans -->|"否"| DEdges{"edges 为空?"}
    DEdges -->|"是"| VReturn
    DEdges -->|"否"| Seen2{"首次写入身份集合?"}
    Seen2 -->|"false"| VReturn
    Seen2 -->|"true"| DPlan["按节点 edges 读取字段值"]
    DPlan --> DNext{"还有未处理字段?"}
    DNext -->|"是"| DRead["按 edgeIndex 读取字段值"]
    DRead --> Visit
    DNext -->|"否"| VReturn
```

`apply(Translatable)` 不读取嵌套字段。`applyDeep` 对每个非容器对象先去重；首次访问时，若对象实现 `Translatable`，加入返回列表，不执行翻译、不聚键；收集完成后交给 `applyAll` 按同类连续段批量执行。容器只负责拆值，不进入 `walk`：`Map` / `Iterable` 自身实现 `Translatable`（仅业务自定义实现可能，数组与 `Optional` 语义上不可能）时先收集自身再解包，其自身字段不参与下钻。

去重集合在每次 `walker.apply` 内独立创建，不跨调用复用；`walk` 与容器分支都按对象身份去重（含数组、Map、Iterable），不使用业务对象的 `equals` / `hashCode`：直接对 `IdentityHashMap` 写入占位常量，返回非 null 即已访问（比 `Set` 包装层少一次不可内联的调用）。容器在拆值前写入身份集合，同一容器被多处引用时只解包一次，自引用容器第二次进入即返回。不可翻译且无出边的对象不进集合：既收集不到也没有出边，重复访问无副作用，省掉一次身份写入。`visit` 按递归深度计数，超过 `MAX_DEPTH = 1000` 时抛 `IllegalStateException`；该阈值只防栈溢出，正常业务图不触及。

`visit` 按运行时类查 `NODES` 一次得到节点元数据（分发类别 + 是否 `Translatable` + 字段穿透索引），不再逐值做接口 `instanceof`：标量直接返回，不进入去重与字段下钻；可翻译判定随之变成一次字段读取。数组元素沿维度下钻到叶子后，若为基本类型或 JDK final 非容器类型，该数组类整体记为标量，其余逐个 `Array.get` 解包。字段计划同样跳过声明类型可证明不可承载的字段（基本类型、JDK final 非容器类型），`Object`、接口与非 final 类型照常穿透。

收集列表按 DFS 先序排列，同一实例只出现一次；`applyAll(collection)` 与 `applyDeep` 共用同一套上下文构造与回填，元素为 null 时跳过，同一元素重复出现会重复收集与回填。两个入口的收集与回填循环都缓存上一个运行时类型的执行器，连续同类对象只查一次 `ClassValue`。

## 3. 节点元数据

`TransObjectWalker.NODES` 是 `ClassValue<Node>`，键为对象的运行时类。首次处理某个类时构建元数据：

1. 数组类型的元素沿维度下钻到叶子；不可承载（`isOpaque`）时直接记为标量类别。
2. `Map` / `Iterable` / `Optional` 按接口可赋值性记为对应容器类别。
3. 类名以 `java.`、`javax.`、`jakarta.` 开头的类型记为标量类别。
4. 其余类型由 `FieldAccessors.of(type)` 获取字段访问器，结果为空时得到无出边的节点。
5. `instanceFields` 从当前类向父类收集字段，直到 `Object`，跳过 `static` 和合成字段。
6. 对每个保留字段调用 `getterIndexOfField`；索引小于 0 时抛出 `IllegalStateException`，否则收集为 `edges`。
7. `Translatable.class.isAssignableFrom(type)` 记为 `translatable`，`walk` 据此分流，不再逐值 `instanceof`。

`walk` 按 `edges` 调用 `accessors.get`，把每个字段值交给 `visit`。元数据只决定分发与需要穿透哪些字段，不读取 `TransRegistry`，也不判断字段最终能否到达翻译对象。

## 4. 执行器构建与缓存

```mermaid
flowchart TD
    Get["TransExecutor.get(type)"] --> Cache{"CACHE 已有该类型?"}
    Cache -->|"是"| ReturnExecutor["返回缓存的执行器"]
    Cache -->|"否"| Build["build(type)"]
    Build --> Scan["TransBindingScanner.scan(type)"]
    Scan --> Metas["TransRegistry.get(type)"]
    Metas --> Empty{"metas.isEmpty()?"}
    Empty -->|"是"| EmptyExecutor["accessors = null<br/>actions = 空数组"]
    Empty -->|"否"| Accessors["FieldAccessors.of(type)"]
    Accessors --> HolderEmpty{"holder.isEmpty()?"}
    HolderEmpty -->|"是"| Fail1["抛出 IllegalStateException"]
    HolderEmpty -->|"否"| Each["遍历 metas.values()"]
    Each --> Origin["getterIndexOfName(originName)"]
    Origin --> OriginCheck{"originIndex < 0?"}
    OriginCheck -->|"是"| Fail2["抛出 IllegalStateException"]
    OriginCheck -->|"否"| Target["setterIndexOfName(targetName)"]
    Target --> TargetCheck{"targetIndex < 0?"}
    TargetCheck -->|"是"| Fail3["抛出 IllegalStateException"]
    TargetCheck -->|"否"| Same{"originIndex == targetIndex?"}
    Same -->|"是"| Fail4["抛出 IllegalStateException<br/>origin 与 target 是同一字段"]
    Same -->|"否"| Write["确定写索引<br/>FORWARD 取 targetIndex、REVERSE 取 origin 的 setter 索引<br/>REVERSE 时该索引不可写即抛异常"]
    Write --> Unique{"写索引已登记?"}
    Unique -->|"是"| Fail5["抛出 IllegalStateException<br/>同一字段被多条声明写入"]
    Unique -->|"否"| Read["登记读索引<br/>FORWARD 读 originIndex、REVERSE 读 targetIndex"]
    Read --> Action["创建 TransAction<br/>originIndex + targetIndex + meta"]
    Action --> More{"还有 meta?"}
    More -->|"是"| Each
    More -->|"否"| Cross{"写索引与另一条声明的读索引重合?"}
    Cross -->|"是"| Fail6["抛出 IllegalStateException<br/>写入字段被另一条声明读取，结果依赖动作顺序"]
    Cross -->|"否"| NewExecutor["创建 TransExecutor"]
    EmptyExecutor --> Cached["写入 ClassValue 并返回"]
    NewExecutor --> Cached
```

`TransExecutor.CACHE` 按 `Translatable` 的实际类型缓存执行器。没有元数据的类型也会得到空动作执行器，调用时只进行一次空循环。

动作顺序来自注册表 Map 的值遍历，不保证按字段声明顺序排列。构建期校验全部集中在此、执行期不重复判断：origin 与 target 不得是同一字段；写入索引（FORWARD 的 target、REVERSE 的 origin）不得重复，且不得与另一条声明的读取索引（FORWARD 的 origin、REVERSE 的 target）重合；REVERSE 的 origin 必须可写。违反任一项均抛 `IllegalStateException`。执行器及其动作数组构建后不再读取注册表；缓存不失效，因此某类型首次构建后新增的 `TransMeta` 不会进入已有执行器。

## 5. 单个翻译动作

收集由执行器的 `collectSegment` 在段内按动作主序把待解析键直接并入聚合表，`TransKit.createContext` 对每个解析器各批量解析一次后由 `TransContext.of(forward, reverse)` 装载，`TransAction` 只做查表写入。聚键不接触上下文，生产方与消费方只通过上下文传递信息。

```mermaid
flowchart TD
    Collect["executor.collectSegment(段, forward, reverse)"] --> Inst["同类连续对象成段，段内跳过 null 元素"]
    Inst --> Each["按类型取执行计划，遍历全部动作"]
    Each --> Policy{"action.forward()"}
    Policy -->|"是"| CRead["按 originIndex 读码值"]
    Policy -->|"否"| TRead0["按 targetIndex 读译文"]
    CRead --> CNull{"code == null?"}
    TRead0 --> VNull{"value == null?"}
    CNull -->|"是"| CSkip["跳过登记"]
    VNull -->|"是"| CSkip
    CNull -->|"否"| Register["并入 Map&lt;resolver, Set&lt;code&gt;&gt;"]
    VNull -->|"否"| RegisterRev["并入 Map&lt;resolver, Set&lt;value&gt;&gt;"]
    Register --> Load["TransKit.createContext 对每个 resolver 分方向批量解析<br/>再交 TransContext.of(forward, reverse) 装载"]
    RegisterRev --> Load

    Apply["TransAction.applySegment(accessors, 段, context)"] --> APolicy{"meta.policy()"}
    APolicy -->|"FORWARD"| ORead["读取 originIndex"]
    ORead --> ONull{"code == null?"}
    ONull -->|"是"| Skip["跳过：不查表、不写入"]
    ONull -->|"否"| Lookup["context.get(resolver, code)"]
    Lookup --> TWrite["将正向表的值写入 targetIndex<br/>未命中不写入，保留原值"]

    APolicy -->|"REVERSE"| TRead["读取 targetIndex"]
    TRead --> TNull{"value == null?"}
    TNull -->|"是"| Skip
    TNull -->|"否"| Reverse["context.getReverse(resolver, value)"]
    Reverse --> OWrite["将反向表的值写入 originIndex<br/>未命中不写入，保留原值"]
```

批量解析在 `TransKit.createContext` 内完成：对每个解析器正向调用一次 `resolveAll`、反向调用一次 `reverseResolveAll`，结果表按解析器实例放进 `forward`/`reverse`，再交给 `TransContext.of(forward, reverse)` 装载——`of` 不解析、不拷贝。命名空间按实例身份区分，不用 `equals` 合并；同一枚举的不同 `Dict` 常量各占一组。上下文因此只在类型上依赖 `TransResolver`（作为命名空间），不调用其方法、也不认识策略。`of` 返回后上下文密封：装载、解析与内部集合全部私有，对外只剩取值与关闭，回填阶段无法再改动结果。

两个方向的解析输入都来自任务内的工作集，回填期不访问解析器：FORWARD 查 `get`，REVERSE 查 `getReverse`。未实现 `reverseResolveAll` 的解析器在构造期抛 `UnsupportedOperationException`，因早于任何写入，不会留下部分写入。

字典解析的底层是 `DictResolver`：`resolveAll` 按键索引取枚举值，`reverseResolveAll` 按值索引取枚举键。若 `TransMeta` 持有的是 `Dict` 枚举常量，批量方法先经 `Dict.resolver()` 和 `TransResolver.of(enumClass)` 从 `TransResolverCache` 取得 `DictResolver`。自定义解析器是否经过 `TransResolverCache` 取决于其自身实现，不是执行链的统一行为。

## 6. 缓存、异常与中断

| 状态 | 归属与生命周期 |
| :--- | :--- |
| 类型元数据 | `TransRegistry.CACHE`，按业务类型保存码值字段名 → `TransMeta`，手动注册与注解扫描都写入；同码值字段先到先得（`putIfAbsent`），注解由 `TransBindingScanner` 在首次构建执行器时补注册，沿继承链、子类先于父类 |
| 执行器 | `TransExecutor.CACHE`，按运行时类型保存，首次 `get` 时构建，不失效；聚键与回填都按同类连续段推进，每段只取一次 |
| 节点元数据 | `TransObjectWalker.NODES`，按运行时类保存（分发类别、是否可翻译、字段穿透索引），首次处理该类时构建，不失效 |
| 实例去重集合 | `TransObjectWalker.apply` 内每次调用独立创建，对象与容器共用，调用结束随栈回收，不跨调用复用 |
| 执行上下文 | `TransKit.createContext` 在收集之后创建：先对每个解析器分方向各批量解析一次，再由 `TransContext.of(forward, reverse)` 装载；一次任务一个实例，返回后只读；`close()` 只丢弃对两张结果表的引用，不清理解析器返回的表；解析器接口不接收它。未收集到任何待解析键时直接结束，不创建上下文、不回填 |
| 解析器实例 | `TransResolverCache` 按解析器类型保存；字典解析路径会读取，普通动作不直接读取 |

调用链不捕获解析器或字段访问异常。两个方向的批量解析都在上下文构造时、任何字段写入之前完成，解析异常导致本次任务零写入；回填按动作推进，字段访问或写入异常会中断当前段，已经完成的写入不回滚，本次任务剩余动作与对象不再执行。执行器构建时找不到 origin 的 getter 或 target 的 setter，以及遍历计划构建时找不到字段 getter，都会抛出 `IllegalStateException`。
