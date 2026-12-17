# script-sandbox Specification

## Purpose
定义 Python 脚本的沙箱隔离规则：隔离模式启动、审计钩子、网络与子进程管控、资源限额、
并发配额与进程树终止，在保持易用的前提下防止脚本误用宿主机资源。

## Requirements
### Requirement: Isolated interpreter startup
脚本 SHALL 以 Python 隔离模式（`-I`）启动：忽略用户 site-packages、`PYTHON*` 环境变量与当前目录注入。

#### Scenario: Startup flags
- **WHEN** 执行任意脚本
- **THEN** 解释器以 `-I` 启动，用户目录下的 `sitecustomize` 与 `PYTHONPATH` 不生效

### Requirement: Environment variable allowlist
子进程 SHALL 只继承白名单内的环境变量（系统必需项与 `SKILL_*` 注入项），其余环境变量不传入。

#### Scenario: Sensitive env not leaked
- **WHEN** 服务端环境中存在 `AWS_SECRET_ACCESS_KEY`
- **THEN** 脚本内 `os.environ` 不包含该变量

### Requirement: Audit hook blocks dangerous operations
系统 SHALL 通过 `sitecustomize.py` 安装审计钩子，默认拦截 `socket`（网络）、`subprocess`/`os.system`/`os.fork`/`os.exec`（进程创建）等事件并抛出异常。

#### Scenario: Network access blocked
- **WHEN** 脚本尝试 `urllib.request.urlopen("http://example.com")`
- **THEN** 抛出带说明的 `PermissionError`，脚本失败

#### Scenario: Subprocess blocked
- **WHEN** 脚本尝试 `subprocess.run(["ls"])`
- **THEN** 抛出带说明的 `PermissionError`

#### Scenario: File IO allowed in work dir
- **WHEN** 脚本读写工作目录内的文件
- **THEN** 操作正常执行

### Requirement: Network allowlist
管理员 SHALL 可配置允许访问的域名白名单；命中白名单的网络请求放行，其余仍被拦截。

#### Scenario: Allowed domain
- **WHEN** 白名单包含 `api.example.com`，脚本请求该域名
- **THEN** 请求放行

#### Scenario: Non-allowed domain
- **WHEN** 白名单只有 `api.example.com`，脚本请求 `evil.com`
- **THEN** 请求被拦截

### Requirement: Resource limits
脚本 SHALL 受内存上限与 CPU 时间上限约束，超限进程被终止并返回明确错误。

#### Scenario: Memory exceeded
- **WHEN** 脚本分配内存超过配置上限
- **THEN** 进程被终止，节点/工具结果为失败并提示"超出内存限制"

#### Scenario: CPU time exceeded
- **WHEN** 脚本 CPU 时间超过配置上限
- **THEN** 进程被终止，结果为失败并提示"超出 CPU 时间限制"

### Requirement: Concurrency quota
系统 SHALL 限制全局并发脚本数与每用户并发数；超出的执行请求排队等待，等待超时则失败。

#### Scenario: Global limit reached
- **WHEN** 全局并发上限为 4，已有 4 个脚本在运行，第 5 个被提交
- **THEN** 第 5 个进入等待，直到有空位或等待超时

### Requirement: Process tree termination
超时或取消时，系统 SHALL 终止脚本进程及其全部子孙进程，不留孤儿进程。

#### Scenario: Script spawns a child then times out
- **WHEN** 脚本启动了一个子进程并超时
- **THEN** 脚本进程与子进程都被终止

### Requirement: Sandbox policy configurable
沙箱策略（是否启用审计钩子、白名单域名、内存/CPU 上限、并发数、等待超时）SHALL 可通过服务端配置调整，并提供默认安全值。

#### Scenario: Default policy is restrictive
- **WHEN** 服务端未做任何沙箱配置
- **THEN** 审计钩子启用、白名单为空、并发上限取默认安全值

### Requirement: Existing skill scripts migration
升级后，现有需要联网或子进程的技能脚本 SHALL 在首次执行时得到明确的拦截提示，便于作者按需申请放行。

#### Scenario: Legacy script hits block
- **WHEN** 升级前可联网的脚本在升级后首次执行
- **THEN** 脚本失败并提示"网络访问被沙箱拦截，请联系管理员将域名加入白名单"
