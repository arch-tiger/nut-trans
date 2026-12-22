# 翻译执行路径

本文按当前源码说明 `TransKit` 从入口到字段读写、解析器调用的执行过程。`@Trans` 的拦截和参数选择由上层模块负责，本文从 `TransKit` 开始。

## 1. 调用链

```text
TransKit.apply(instance)
└─ 包装为单元素集合 → TransKit.applyAll(collection)

TransKit.apply(instance) / applyAll(collection)
└─ new TranslationTask(collection).run()

TransKit.applyDeep(root)
└─ ObjectWalker.apply(root)            ← 只发现，不分组、不聚键
   └─ visit / walk 递归遍历运行时对象图
      ├─ 遇到 Translatable：加入返回列表，不执行翻译
      └─ 按节点元数据 NODES 读取实例字段，继续 visit
   └─ 返回 List<Translatable> → new TranslationTask(list).run()

TranslationTask.run(collection)
├─ 分组：按实例声明分组，复用 Executor.get(type) 构建期按解析器分好的动作
├─ 阶段1 聚键：Action.collectKeys(instance, keysOfDirection)
│  └─ 并入该解析器该方向的 Set<键>，调用方按解析器建表（方向分表）
├─ 阶段2 createContext 解析并建表                        ← 一次任务一个上下文，返回即密封
│  ├─ 每个解析器正向一次 resolveAll、反向一次 reverseResolveAll
│  └─ Context.of(forward, reverse) 只装载：不解析、不拷贝
└─ 阶段3 只读回填：Action.apply(instance, tableOfDirection)
   ├─ 每动作查调用方传入的结果表
   ├─ 正向：读 origin → 表取值 → 写 target
   └─ 反向：读 target → 表取值 → 写 origin

首次遍历到某类型时 Executor.get(type) 触发 build(type)，分组、聚键与回填共用这份计划：
├─ 该类未手动注册时 BindingScanner.scanIfNeeded(type)：收集 @TransBinding 成列表后一次注册
├─ TransDeclarationRegistry.get(type)
└─ FieldAccessors 解析读/写索引并封装为 FieldBinding（含 bytebean 读写与写字段名），读恒取 getter 索引、写恒取 setter 索引；按声明的类解析解析器实例作为分组键、按方向把 Action 分入正/反两组，构建按解析器分组的动作表并缓存
```

| 组件 | 执行职责 |
| :--- | :--- |
| `TransKit` | 对外只暴露 `apply` / `applyAll` / `applyDeep` 三个入口：判空、单对象包装、把发现列表或给定集合交给一次 `TranslationTask`，不持有缓存与任务状态 |
| `TranslationTask` | 一次任务一个实例：按解析器分组并复用执行器构建好的动作表，按构建期编码的方向把聚键集合与结果表交给 `Action` 消费；生产 `Context`、驱动 `Action.collectKeys` 聚键与 `Action.apply` 回填，自持任务内聚合表 |
| `Context` | 按解析器分组的正/反两张解析结果表；由 `TranslationTask.createContext` 解析后装载，`of` 不解析、不拷贝，返回即密封；只提供 `forwardTable` / `reverseTable`；位于不导出的 `internal` 包，外部不可见 |
| `ObjectWalker` | 唯一入口输入 root：解包容器（同一容器只解包一次，容器自身实现 `Translatable` 时一并收集）、遍历实例字段、去重，返回 `Translatable` 列表，不分组、不执行翻译、不聚键 |
| `Executor` | 按运行时类型缓存按解析器身份分组、组内按方向分开的 `Action` 表，供 `TranslationTask` 取用；不参与任务编排 |
| `FieldBinding` | 字段绑定：封装 bytebean 字段读写——该类型的 `FieldAccessors`、单条声明的输入 getter 索引、输出 setter 索引与写字段名；`read` 供聚键与回填共用，`write` 带字段名异常；不持有解析器、不认识方向 |
| `Action` | 只持有 `FieldBinding`，纯编排：`collectKeys` 把读出的输入并入调用方传入的聚合集合，`apply` 查调用方传入的结果表后写回，两方法共用 `FieldBinding.read`；不持有解析器、不认识方向、不碰 bytebean 细节、不解析、不登记、不分组、不判方向 |
| `TransDeclarationRegistry` | 类级注册：一次注册完整声明列表并锁定，列表内重复或同类二次注册即抛；`get` 返回锁定的不可变 Map |
| `BindingScanner` | 类未手动注册时，首次构建收集注解声明成列表后一次注册；沿继承链、同名字段取子类声明 |
| `TransDeclaration` | 提供字段名、解析器类型和 `forward` 方向（true 正向 / false 反向） |

## 2. 总体流程

```mermaid
flowchart TD
    Start(["调用方"]) --> Kit{"TransKit 入口"}

    Kit -->|"apply(instance)"| A0{"instance == null?"}
    A0 -->|"是"| End0(["直接返回"])
    A0 -->|"否"| Wrap["包装为单元素集合"]
    Wrap --> Group

    Kit -->|"applyAll(collection)"| L0{"集合 == null 或空?"}
    L0 -->|"是"| End0
    L0 -->|"否"| Group["分组：TranslationTask 按实例声明<br/>把实例登记到每个解析器（身份去重）<br/>跳过 null 元素与无声明实例"]
    Group --> Collect

    Kit -->|"applyDeep(root)"| D0{"root == null?"}
    D0 -->|"是"| End0
    D0 -->|"否"| DApply["ObjectWalker.apply(root) 返回可翻译对象列表<br/>由 TranslationTask.group 分组"]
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

    VKind -->|"标量（未登记非容器类型）"| Skip["直接返回"]
    VKind -->|"OBJECT（Translatable 或已登记可钻）"| Walk["walk(instance, node, depth)"]
    Walk --> DTrans{"节点可翻译?"}
    DTrans -->|"是"| Seen{"首次写入身份集合?"}
    Seen -->|"false"| VReturn
    Seen -->|"true"| DFound["加入 found，不分组、不执行"]
    DFound --> DPlan
    DTrans -->|"否"| DEdges{"edges 为空?"}
    DEdges -->|"是"| VReturn
    DEdges -->|"否"| Seen2{"首次写入身份集合?"}
    Seen2 -->|"false"| VReturn
    Seen2 -->|"true"| DPlan["按节点 edges 读取字段值"]
    DPlan --> DNext{"还有未处理字段?"}
    DNext -->|"是"| DRead["按 edgeIndex 读取字段值"]
    DRead --> Visit
    DNext -->|"否"| DCollected["发现列表完成"]
    DCollected --> Group

    Collect["阶段1：对每个解析器组，Action.collectKeys(instance, keys)<br/>只处理该解析器的动作，调用方按方向选定 keys<br/>正向读 origin、反向读 target，并入聚合表"]
    Collect --> Load["阶段2：TranslationTask.createContext<br/>每个 resolver 正向一次 resolveAll、反向一次 reverseResolveAll<br/>Context.of(forward, reverse) 只装载<br/>返回即密封，只读"]
    Load --> Backfill["阶段3：只读回填<br/>对每个解析器组逐实例，Action.apply 只执行该解析器动作<br/>调用方按方向传入结果表，每动作查表命中才写"]
    Backfill --> LEnd(["apply 返回"])
```

`apply(Translatable)` 不读取嵌套字段。`applyDeep` 先收集列表，再由 `TranslationTask.group` 按声明分组；`applyAll` 对给定实例直接分组，两者产出同构的「解析器 → 可翻译对象列表」表，随后走同一执行链：按组聚键、批量解析、按组回填。发现阶段对非容器对象先去重；首次访问时若对象实现 `Translatable`，加入返回列表，不分组、不执行翻译、不聚键；分组后同一实例涉及多个解析器时分别进入各组，各组只处理自己解析器的动作。容器只负责拆值，不进入 `walk`：`Map` / `Iterable` 自身实现 `Translatable`（仅业务自定义实现可能，数组与 `Optional` 语义上不可能）时先收集自身再解包，其自身字段不参与下钻。

去重集合在每次 `walker.apply` 内独立创建，不跨调用复用；`walk` 与容器分支都按对象身份去重（含数组、Map、Iterable），不使用业务对象的 `equals` / `hashCode`：直接对 `IdentityHashMap` 写入占位常量，返回非 null 即已访问（比 `Set` 包装层少一次不可内联的调用）。容器在拆值前写入身份集合，同一容器被多处引用时只解包一次，自引用容器第二次进入即返回。不可翻译且无出边的对象不进集合：既收集不到也没有出边，重复访问无副作用，省掉一次身份写入。`visit` 按递归深度计数，超过 `MAX_DEPTH = 1000` 时抛 `IllegalStateException`；该阈值只防栈溢出，正常业务图不触及。

`visit` 按运行时类查 `NODES` 一次得到节点元数据（分发类别 + 是否 `Translatable` + 字段穿透计划），不再逐值做接口 `instanceof`：标量直接返回，不进入去重与字段下钻；可翻译判定随之变成一次字段读取。节点类别为 OBJECT 的前提是运行时类可钻——即 `Translatable` 实现类，或经 `TransTraversal` 登记的类型 / 包前缀；未登记的非容器类型判为标量。数组元素沿维度下钻到叶子后，若为基本类型或 JDK 命名模块中的 final 非容器类型，该数组类整体记为标量，其余逐个 `Array.get` 解包。字段计划同样跳过声明类型可证明不可承载的字段（基本类型、JDK 模块 final 非容器类型）与声明类位于 JDK 命名模块的字段，`Object`、接口与非 final 的业务字段照常穿透。

遍历列表按 DFS 先序排列，同一实例只出现一次；`TranslationTask.group` 再按声明把每个实例登记到各解析器，同一实例在每个解析器名下只出现一次。`applyAll(collection)` 与 `applyDeep` 共用同一套上下文构造与回填：元素为 null 时跳过，同一元素重复出现时会重复登记与回填。分组时按实例类型查一次执行器，复用其构建期按解析器分好的动作表，聚键与回填复用同一任务条目。

## 3. 节点元数据

`ObjectWalker.NODES` 是 `ClassValue<Node>`，键为对象的运行时类。首次处理某个类时构建元数据：

1. 数组类型的元素沿维度下钻到叶子；不可承载（`isOpaque`）时直接记为标量类别。
2. `Map` / `Iterable` / `Optional` 按接口可赋值性记为对应容器类别。
3. 非可钻类型记为标量类别：可钻 = `Translatable` 实现类 ∪ `TraversalConfig` 登记的运行时类 ∪ 登记包前缀下的类；四类容器已在第 2 步单独归类，不参与可钻判定。
4. 可钻类型由 `instanceFields` 沿继承链收集实例字段；ByteBean `ReflectUtil` 收集时已尝试开放访问，保留的字段直接作为 `edges`——遍历不生成字节码访问器，访问器只由 `Executor` 在构建执行计划时生成。
5. 跳过 `static` 和合成字段；声明类位于 JDK 命名模块的字段（如 `Throwable.backtrace`，模块规则下不可读且承载不了翻译声明）与声明类型可证明不可承载的字段（基本类型、JDK 模块 final 非容器类型）一并跳过。
6. 字段读取失败时由遍历器抛出 `IllegalStateException`，不静默跳过。
7. `Translatable.class.isAssignableFrom(type)` 记为 `translatable`，`walk` 据此分流，不再逐值 `instanceof`。

`walk` 按 `edges` 调用 `Field.get` 读取字段值，把每个值交给 `visit`；访问检查已在构建期完成。元数据只决定分发与需要穿透哪些字段，不读取 `TransDeclarationRegistry`，也不判断字段最终能否到达翻译对象。

## 4. 执行器构建与缓存

```mermaid
flowchart TD
    Get["Executor.get(type)"] --> Cache{"CACHE 已有该类型?"}
    Cache -->|"是"| ReturnExecutor["返回缓存的执行器"]
    Cache -->|"否"| Build["build(type)"]
    Build --> Scan["BindingScanner.scanIfNeeded(type)"]
    Scan --> Metas["TransDeclarationRegistry.get(type)"]
    Metas --> Empty{"metas.isEmpty()?"}
    Empty -->|"是"| EmptyExecutor["accessors = null<br/>actions = 空数组"]
    Empty -->|"否"| Accessors["FieldAccessors.of(type)"]
    Accessors --> HolderEmpty{"holder.isEmpty()?"}
    HolderEmpty -->|"是"| Fail1["抛出 IllegalStateException"]
    HolderEmpty -->|"否"| Each["遍历 metas.values()"]
    Each --> Direction["按 forward 定读字段与写字段<br/>正向读 origin 写 target、反向读 target 写 origin"]
    Direction --> ReadIdx["读索引 = getterIndexOfName(读字段)"]
    ReadIdx --> ReadCheck{"readIndex < 0?"}
    ReadCheck -->|"是"| Fail2["抛出 IllegalStateException<br/>读字段不可读"]
    ReadCheck -->|"否"| WriteIdx["写索引 = setterIndexOfName(写字段)"]
    WriteIdx --> WriteCheck{"writeIndex < 0?"}
    WriteCheck -->|"是"| Fail3["抛出 IllegalStateException<br/>写字段不可写"]
    WriteCheck -->|"否"| Same{"readIndex == writeIndex?"}
    Same -->|"是"| Fail4["抛出 IllegalStateException<br/>origin 与 target 是同一字段"]
    Same -->|"否"| Unique{"写索引已登记?"}
    Unique -->|"是"| Fail5["抛出 IllegalStateException<br/>同一字段被多条声明写入"]
    Unique -->|"否"| Register["登记读索引 reads.put(readIndex, 读字段名)"]
    Register --> Action["创建 FieldBinding(accessors, readIndex, writeIndex, writeName) → Action<br/>按 meta.resolver 类取解析器实例，作为动作分组键"]
    Action --> More{"还有 meta?"}
    More -->|"是"| Each
    More -->|"否"| Cross{"写索引与另一条声明的读索引重合?"}
    Cross -->|"是"| Fail6["抛出 IllegalStateException<br/>写入字段被另一条声明读取，结果依赖动作顺序"]
    Cross -->|"否"| NewExecutor["创建 Executor"]
    EmptyExecutor --> Cached["写入 ClassValue 并返回"]
    NewExecutor --> Cached
```

`Executor.CACHE` 按 `Translatable` 的实际类型缓存执行器。没有元数据的类型也会得到空动作执行器，调用时只进行一次空循环。

动作顺序来自注册表 Map 的值遍历，不保证按字段声明顺序排列；同组内的动作保持该顺序。读索引恒取读字段的 getter 索引、写索引恒取写字段的 setter 索引，各自只按 bytebean 的 get/set 场景负责，不混用；索引为 -1 即该场景不可用，直接据此判不可读/不可写，不另加校验层。构建期校验全部集中在此、执行期不重复判断：读字段与写字段不得是同一槽位；写索引不得重复，也不得与另一条声明的读索引重合；写字段必须可写。违反任一项均抛 `IllegalStateException`。执行器及其按解析器分组的动作表构建后不再读取注册表；缓存不失效，因此某类型首次构建后新增的 `TransDeclaration` 不会进入已有执行器。

## 5. 单个翻译动作

方向在构建期编码进动作分组，执行期由生产方 `TranslationTask` 路由：`Action` 不持有解析器、不认识方向、不分组，只按调用方传入的集合与表做读写。收集阶段对每个解析器组按正/反两组分别推进，正向动作读码值并入 codes、反向动作读译文并入 values；`TranslationTask.createContext` 对每个解析器各批量解析一次后由 `Context.of(forward, reverse)` 装载；回填阶段正向动作收正向表、反向动作收反向表，`Action.apply` 只做单实例写入。聚键不接触上下文，生产方与消费方只通过上下文传递信息。

```mermaid
flowchart TD
    Collect["对每个解析器组的每个实例：<br/>Action.collectKeys(instance, keys)"] --> Split["按构建期方向分组取动作"]
    Split -->|"正向"| CRead["按 readIndex 读码值（origin）"]
    Split -->|"反向"| TRead0["按 readIndex 读译文（target）"]
    CRead --> CNull{"code == null?"}
    TRead0 --> VNull{"value == null?"}
    CNull -->|"是"| CSkip["跳过登记"]
    VNull -->|"是"| CSkip
    CNull -->|"否"| Register["并入该 resolver 的 codes 集合"]
    VNull -->|"否"| RegisterRev["并入该 resolver 的 values 集合"]
    Register --> Load["TranslationTask.createContext 对每个 resolver 分方向批量解析<br/>再交 Context.of(forward, reverse) 装载"]
    RegisterRev --> Load

    Apply["对每个解析器组的每个实例：<br/>Action.apply(instance, table)"] --> ASplit["按构建期方向分组取动作与表"]
    ASplit -->|"正向"| ORead["按 readIndex 读 origin 码值"]
    ORead --> ONull{"code == null?"}
    ONull -->|"是"| Skip["跳过：不查表、不写入"]
    ONull -->|"否"| Lookup["查正向表"]
    Lookup --> TWrite["按 writeIndex 写 target<br/>未命中不写入，保留原值"]

    ASplit -->|"反向"| TRead["按 readIndex 读 target 译文"]
    TRead --> TNull{"value == null?"}
    TNull -->|"是"| Skip
    TNull -->|"否"| Reverse["查反向表"]
    Reverse --> OWrite["按 writeIndex 写 origin<br/>未命中不写入，保留原值"]
```

批量解析在 `TranslationTask.createContext` 内完成：对每个解析器正向调用一次 `resolveAll`、反向调用一次 `reverseResolveAll`，结果表按解析器实例放进 `forward`/`reverse`，再交给 `Context.of(forward, reverse)` 装载——`of` 不解析、不拷贝。命名空间按实例身份区分，不用 `equals` 合并；同一枚举的不同 `Dict` 常量各占一组。上下文因此只在类型上依赖 `TransResolver`（作为命名空间），不调用其方法、也不认识方向。`of` 返回后上下文密封：装载、解析与内部集合全部私有，对外只剩按解析器取整张结果表，回填阶段无法再改动结果。

两个方向的解析输入都来自任务内的工作集，回填期不访问解析器：正向查正向表，反向查反向表。未实现 `reverseResolveAll` 的解析器在构造期抛 `UnsupportedOperationException`，因早于任何写入，不会留下部分写入。

字典解析的底层是 `DictResolver`：`resolveAll` 按键索引取枚举值，`reverseResolveAll` 按值索引取枚举键。`TransDeclaration` 与 `@TransBinding` 一样持有解析器类，构建期统一由 `TransResolver.get(类)` 取实例：字典枚举按枚举类建索引并注册，自定义解析器取已注册实例。同一解析器因此只有一个实例参与执行，不会因声明来源不同而分裂成多组。

## 6. 缓存、异常与中断

| 状态 | 归属与生命周期 |
| :--- | :--- |
| 类型元数据 | `TransDeclarationRegistry.CACHE`，按业务类型保存注册时锁定的不可变 Map（码值字段名 → `TransDeclaration`）；手动注册与注解扫描共用，但同一类只由一方注册：已手动注册的类不再扫描，未注册的类由 `BindingScanner` 首次构建时收集注册 |
| 执行器 | `Executor.CACHE`，按运行时类型保存按解析器身份分组、组内按方向分开的动作表（字段访问器封装在 `Action` 的 `FieldBinding` 中），首次 `get` 时构建，不失效；分组时按实例类型取用，聚键与回填复用任务条目 |
| 节点元数据 | `ObjectWalker.NODES`，按运行时类保存（分发类别、是否可翻译、字段穿透计划），首次处理该类时构建，不失效 |
| 实例去重集合 | `ObjectWalker.apply` 内每次调用独立创建，对象与容器共用，调用结束随栈回收，不跨调用复用 |
| 执行上下文 | `TranslationTask.createContext` 在收集之后创建：先对每个解析器分方向各批量解析一次，再由 `Context.of(forward, reverse)` 装载；一次任务一个实例，返回后只读；随任务结束由 GC 回收，不清理解析器返回的表；解析器接口不接收它。未收集到任何待解析键时直接结束，不创建上下文、不回填 |
| 解析器实例 | `TransResolverCache` 按解析器类型保存；字典解析路径会读取，普通动作不直接读取 |

调用链不捕获解析器或字段访问异常。两个方向的批量解析都在上下文构造时、任何字段写入之前完成，解析异常导致本次任务零写入；回填按解析器组逐实例推进，字段访问或写入异常会中断当前任务，已经完成的写入不回滚，本次任务剩余动作与对象不再执行。执行器构建时读字段的 getter 索引或写字段的 setter 索引为 -1（字段不可读/不可写），以及遍历期字段读取失败，都会抛出 `IllegalStateException`。
