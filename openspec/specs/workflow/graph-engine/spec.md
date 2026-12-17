# graph-engine Specification

## Purpose
定义工作流的图执行语义：节点按依赖关系推进，支持并行分支、汇合、循环与批处理，
并提供节点级错误处理、超时重试、取消与异步执行等运行时行为。

## Requirements
### Requirement: Graph-based execution
系统 SHALL 按画布连线以图的方式推进执行：一个节点的全部出边目标都将成为待执行节点，
入边来源全部成功完成的节点才会被执行，每个节点在同一迭代内至多执行一次。

#### Scenario: Parallel branches execute concurrently
- **WHEN** 节点 A 有两条出边分别指向 B 和 C，且 B、C 互不依赖
- **THEN** B 与 C 都被执行，且两者的执行记录都归属于同一实例

#### Scenario: Join waits for all predecessors
- **WHEN** 节点 D 有两条入边分别来自 B 和 C
- **THEN** D 只在 B 与 C 都成功完成后执行一次

#### Scenario: Condition node selects one branch
- **WHEN** 条件节点命中第 N 条分支
- **THEN** 只有该分支连线指向的后继节点被执行，其它分支的后继节点不执行

#### Scenario: Start node is the entry
- **WHEN** 实例开始运行
- **THEN** 系统从开始节点出发，开始节点的输出即流程入参

### Requirement: Legacy single-chain graphs remain valid
系统 SHALL 兼容升级前的单链路画布：无 `branch_N` 出口连线的旧条件节点仍按"命中分支 → 第一条出边"的既有规则走向。

#### Scenario: Old condition node without branch handles
- **WHEN** 条件节点命中分支但其出边没有 `sourceHandle` 标识
- **THEN** 流程走向该节点的第一条出边目标

### Requirement: Loop execution
系统 SHALL 支持循环节点：循环体内的子图反复执行，直到满足 break 条件或达到最大迭代次数。

#### Scenario: Loop breaks on condition
- **WHEN** 循环节点配置了 break 条件，且第 3 次迭代后条件成立
- **THEN** 循环体执行 3 次后退出，流程继续走向循环节点的出边

#### Scenario: Loop hits max iterations
- **WHEN** 循环达到配置的最大迭代次数仍未满足 break 条件
- **THEN** 循环正常退出并记录"达到最大迭代"标记，流程不视为失败

#### Scenario: Loop body failure
- **WHEN** 循环体内某节点在任一迭代中失败且该节点错误策略为中断
- **THEN** 整个实例失败，已完成的迭代记录保留

### Requirement: For-each batch execution
系统 SHALL 支持循环节点的批处理模式：对入参数组的每个元素并行或顺序执行循环体，并把每次迭代的输出聚合为数组。

#### Scenario: For-each over an array
- **WHEN** 循环节点为 forEach 模式，入参数组有 4 个元素，并发度配置为 2
- **THEN** 循环体执行 4 次，任意时刻最多 2 个迭代同时运行，输出为含 4 个元素的数组（顺序与输入一致）

#### Scenario: For-each with empty array
- **WHEN** forEach 模式的入参数组为空
- **THEN** 循环节点直接输出空数组，循环体不执行，流程继续

### Requirement: Node error handling policy
系统 SHALL 为每个节点提供错误处理策略：`fail`（中断流程）、`skip`（跳过并输出 null）、`fallbackValue`（输出配置的默认值后继续）。

#### Scenario: Default policy fails the run
- **WHEN** 节点执行抛出异常且未配置错误策略
- **THEN** 该节点记录为 FAILED，实例状态为 FAILED，后续节点不执行

#### Scenario: Skip policy continues
- **WHEN** 节点执行失败且策略为 `skip`
- **THEN** 该节点记录为 SKIPPED 状态并输出 null，后续节点继续执行

#### Scenario: Fallback value policy
- **WHEN** 节点执行失败且策略为 `fallbackValue`，配置了默认值 `"N/A"`
- **THEN** 该节点记录为 SUCCESS 并输出 `"N/A"`，后续节点继续执行

### Requirement: Node timeout and retry
系统 SHALL 允许为节点配置超时时长与重试策略（次数、间隔）；超时视为一次失败并参与重试。

#### Scenario: Retry succeeds on second attempt
- **WHEN** 节点配置重试 2 次，第一次执行超时，第二次成功
- **THEN** 节点最终状态为 SUCCESS，执行记录中重试次数为 1

#### Scenario: All retries exhausted
- **WHEN** 节点配置重试 2 次，三次执行均失败
- **THEN** 节点按其错误处理策略处理（默认中断流程），错误信息为最后一次失败原因

### Requirement: Cancellation
系统 SHALL 支持取消运行中的实例：在节点边界检查取消标志，取消后不再调度新节点，正在执行的节点被中断。

#### Scenario: Stop a running instance
- **WHEN** 用户对 RUNNING 状态的实例发起停止
- **THEN** 实例状态变为 STOPPED，已完成的节点记录保留，未开始的节点不再执行

#### Scenario: Stop a non-running instance
- **WHEN** 用户对已结束（SUCCESS/FAILED/STOPPED）的实例发起停止
- **THEN** 系统拒绝操作并提示"仅运行中的实例可以停止"

### Requirement: Asynchronous execution
系统 SHALL 支持异步启动工作流：调用立即返回实例 ID，执行在后台进行。

#### Scenario: Start async run
- **WHEN** 调用方以异步方式启动工作流
- **THEN** 调用在实例落库后立即返回实例 ID 与 RUNNING 状态，执行在后台线程完成

#### Scenario: Async run completes
- **WHEN** 异步实例执行完成
- **THEN** 可通过实例详情查询到最终状态、输出与节点执行记录

### Requirement: Execution event stream
系统 SHALL 为运行中的实例提供事件流，按发生顺序推送节点开始、节点完成、节点失败、实例完成等事件。

#### Scenario: Subscribe to instance events
- **WHEN** 客户端订阅一个 RUNNING 实例的事件流
- **THEN** 客户端按顺序收到该实例已发生与后续发生的节点事件，实例结束后流正常关闭

#### Scenario: Subscribe to finished instance
- **WHEN** 客户端订阅一个已结束实例的事件流
- **THEN** 系统立即推送实例结束事件并关闭流
