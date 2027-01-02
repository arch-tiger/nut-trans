# 基础 API 设计

本文按当前源码说明 `trans-base` 的类型分工、实例缓存与索引实现；对外契约以 [README.md](../../../README.md) 为准。

## 1. 类型分工

| 类型 | 职责 | 实现要点 |
| :--- | :--- | :--- |
| `TransSource` | 解析器定位 key 的密封上界 | 仅允许 `TransResolver` 与 `Dict` 继承，使 `@TransBind(resolver = ...)` 的类型约束在编译期成立。 |
| `Translatable` | 类型级标记接口 | 不声明方法，作为扫描与对象发现的唯一类型判据。 |
| `TransBind` | 字段级声明入口 | `@Retention(RUNTIME)` / `@Target(FIELD)`，承载 `from`、`resolver`、`reverse`；自身无行为，由 `trans-core` 解释。 |
| `TransResolver<K, V>` | 解析契约与实例门面 | 静态 `get` / `register` 维护全局实例表：字典懒建，解析器实现类未注册即配置错误、`get` 直接抛异常；默认方法提供单条解析、反向不支持与 K/V 运行时类型读取。 |
| `Dict<K, V, E>` | 字典枚举契约 | 自类型上界 `E extends Enum<E> & Dict<K, V, E>` 把实现类约束为枚举声明类；`getKey` / `getValue` 由枚举实现，`getByKey` / `getByValue` 在入口校验 `clazz` 后委托 `DictResolver`，`DictResolver` 构造器保留 `Dict.isDict` 兜底防止绕过入口。 |
| `NutTrans` / `TransPosition` | 方法级翻译位置开关 | `@Target(METHOD)`，默认值 `RETURN`；base 只声明，拦截由 starter 切面完成。 |
| `MutableValue<T>` | 值容器 | 引用语义的可变单值槽位，不重写 `equals` / `hashCode`，不含翻译语义；`get()` 标 `@JsonValue`、带参构造器标 `@JsonCreator(mode = DELEGATING)`，使 classpath 存在 Jackson 时 JSON 拉平为内部值。 |

## 2. 实例缓存

`TransResolverCache` 用 `ClassValue<Holder>` 按 `Class<? extends TransSource>` 持有槽位，槽位内的 `volatile ref` 存唯一 `R extends TransResolver<?, ?>` 实例；`get` 读 `ref`，槽位写入收敛于 `register`（get-or-create）：槽位为空时执行工厂建实例并返回，已存在时直接复用。`register` 向调用方保证三条不变量：**注册最终生效**（登记后槽位即持有实例，任何线程都能取到）、**全进程唯一实例**（同一 key 恒为首个工厂产物，不存在第二份）、**工厂至多执行一次**（并发首建时只有第一个进入槽位锁的线程执行工厂）；可见性由 `volatile ref` 保证，写入后快路径与锁内检查都能看到已注册实例。本类不做重复报错——并发窗口内重复调用复用首个实例（真重复与竞态不可区分，按复用处理），「顺序重复登记视为配置错误」的严格语义由门面 `register` 在调用前自查承担。`register` 在真正建实例时经 `CallerOriginUtil` 采集首个非框架调用点存入槽位（origin，写入先于 `ref`），门面报重复登记错时附首次注册来源与本次重复调用点；缓存命中不采集，无额外开销。key 与实例类型允许不对称：字典枚举类以自身作 key，由 `DictResolver.of` 构造 `DictResolver` 实例并直接登记缓存（绕过门面 `register`），因为字典枚举无法直接构造解析器。`Dict.isDict` 判定合法 key（实现 `Dict` 的枚举声明类），`TransResolver.get` / `register` 与 `Dict.getByKey` / `getByValue` 四个公开入口均在入口判空并共用该判定：匿名枚举子类、普通类及非具体实现类（接口、抽象类）一律报错，不做归一化；`DictResolver` 构造器与 `TransResolverCache` 只保留不变量兜底，校验分层见[设计规范「入参校验分层」](../../设计规范.md#入参校验分层)。门面 `register` 额外拒绝字典枚举 key 的外部 factory 登记（消息含 `is bound internally by DictResolver`）——字典槽位唯一由 `DictResolver.of` 内部创建，保证 `Dict.getByKey` / `Dict.getByValue` 取到的恒为 `DictResolver`。字典懒建即一行委托：`DictResolver.of` 直接 `register`，`Dict.getByKey`/`getByValue` 每次调用触达 `of` 亦复用既有实例、不重复建索引。对外契约见[README.md「翻译规则」](../../../README.md#翻译规则)。

## 3. 字典索引与泛型实参

- `DictResolver` 按枚举声明类懒建 `keyToDict` 与 `valueToDict` 两份不可变索引。`getEnumConstants` 返回的是枚举声明类实例，索引只在首次取用时构建一次。
- `GenericTypes` 沿类与接口继承链定位 `TransResolver<K, V>`（或 `Dict<K, V, E>`）的参数化位置，绑定表以 `TypeVariable` 身份为键并逐级递归替换，支持多层桥接与同名变量；`ResolverTypeCache` 按实现类 `ClassValue` 缓存 `{keyType, valueType}`，解不出时按 `Object.class` 处理（按严格匹配规则只与 `Object` 字段匹配）。
- `DictResolver` 同时实现 `resolveAll` / `resolveOne` / `reverseResolveAll` / `reverseResolveOne`，正向与反向都查索引，未命中不出现在结果 Map 中。

## 4. 包边界与可选依赖

`base.internal` 与 `base.internal.type` 仅供库内调用，跨子包调用的类为 `public`，包约定见[设计规范](../../设计规范.md)。`jackson-annotations` 与 `jspecify` 编译期可选（optional 不传递），运行期不依赖。
