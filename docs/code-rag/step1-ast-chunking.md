# Step 1 — 代码解析与 AST 感知分块

> 任务书｜适用工具：Claude Code｜前置：[`README.md`](./README.md)
> 目标：用**两条管线**把 `agent-platform` 切成带统一 ID 的可检索代码块，并产出结构化图谱数据。

---

## 0. 上下文（Context）

被索引仓库：`/Users/mac/WorkBuddy/开发相关/agent-platform`

- Java 193 / JS 56 / Vue SFC 31 / CSS 15 / XML 8 / SQL 8 / HTML 3，**无 JSP、无 TS**
- 后端 Spring Boot 3.2.5 + MyBatis-Plus 3.5.7 + Spring Security + JWT，Java 17
- 前端 Vue 3.4 + Vite 5 + Vue Flow + ECharts 5
- 预计代码块规模：**实测 ~2,900 块**（Java 按方法/类成员切，前端按函数/组件块切）
  > 实测基线（`2026-10-15` 首次全量跑）：**2,871 块** —— Java 2,148 / Vue 331 / Vue-template 162 / JS 230，
  > 覆盖 **245** 个文件（含 Java 193 个全覆盖）。若你的分块规则调细（如二次行窗口切分），数量会更高。

设计取舍：单靠 embedding 的纯文本分块会丢失符号边界；单靠 JavaParser 则覆盖不了 Vue/JS 且跑全量很慢。因此采用**深度 + 广度双管线**，在「块 ID + 路径 + 行号」上对齐。

---

## 1. 前置条件（Preconditions）

Claude Code 启动前必须逐项自检，任一不满足**立即停下并报告**，不要臆造解决：

- [ ] `python3 --version` ≥ 3.11
- [ ] `java -version` ≥ 17 且 `mvn -version` ≥ 3.9（深度管线需要）
- [ ] 能执行 `git -C <repo> rev-parse HEAD`（增量依赖 git）
- [ ] 仓库可被读取：`ls /Users/mac/WorkBuddy/开发相关/agent-platform/server/src/main/java/com/aip/platform`
- [ ] 已创建 `code-rag/` 目录（本阶段的产物根目录）

**关键前置操作 —— 生成完整 classpath**（决定 SymbolSolver 成败）：

```bash
cd /Users/mac/WorkBuddy/开发相关/agent-platform/server
mvn -q -DskipTests dependency:build-classpath -Dmdep.outputFile=target/classpath.txt
wc -c target/classpath.txt   # 应远大于 0；为空则深度管线的跨类解析置信度会大幅下降
```

若该命令失败（离线/依赖未下载），**不要跳过**，按 §5.1 降级路径处理并记录到交付报告。

---

## 2. 目标（Objectives）

1. **深度管线（低频全量）**：JavaParser + JavaSymbolSolver 产出三张结构化图 —— 方法级调用链、类继承图、模块依赖图
2. **广度管线（高频增量）**：tree-sitter Query 把 Java / Vue / JS 统一切成代码块，输出带元数据的 JSONL
3. **统一契约**：两管线共用同一个「代码块 ID」生成器与元数据 schema，可用三元组互相 join
4. **增量能力**：基于 tree-sitter `changed_ranges` + `git diff` 做最小成本重切块

---

## 3. 红线（Constraints）

- ❌ 不得修改 `server/src/main/java/com/aip/platform/**` 任何文件，不得修改 `pom.xml`
- ❌ 不得把 runtime 代码写进 `docs/code-rag/`（只允许 MD）
- ❌ 不得对 `web/node_modules`、`web/dist`、`target/`、`.git/`、`data/` 建立索引
- ❌ 不得使用可能被 shell 误解的中文文件名；路径常量统一落在 `config.yaml`
- ⚠️ Maven 构建产物（`server/target/`）属于临时物，用完可清理，但需先确认 `.gitignore` 已覆盖

---

## 4. 实现要点（Implementation Guide）

### 4.1 目录与文件

```
code-rag/
├── config.yaml
├── Makefile                       # make Java-graph / make chunks / make incremental / make test
├── requirements.txt
├── src/code_rag/
│   ├── common/
│   │   ├── config.py              # 读取 config.yaml（路径、排除规则、repo_id）
│   │   ├── block_id.py            # ★ 统一块 ID 生成器（两管线共用，见 §4.3）
│   │   ├── hashing.py             # 内容 hash（sha1，用于判重/失效）
│   │   └── logging.py
│   ├── parsers/
│   │   ├── languages.py           # tree-sitter language 装载：java / javascript / vue
│   │   ├── queries/
│   │   │   ├── java.scm           # class / interface / method / constructor / field / enum
│   │   │   ├── js.scm             # function / arrow / class method / export
│   │   │   └── vue.scm            # SFC 分段：<script> 走 js.scm，<template> 按行窗口
│   │   ├── ts_chunker.py          # ★ 广度管线：切块 + 元数据
│   │   ├── vue_splitter.py        # SFC → script/template/style 三段
│   │   └── java_graph_reader.py   # 读取 JavaParser 模块输出的 JSON/JSONL
│   ├── pipeline/
│   │   ├── scan.py                # 文件发现 + 排除规则 + git HEAD 采集
│   │   ├── index_chunks.py        # 全量切块 → data/chunks.jsonl
│   │   └── incremental.py         # diff → changed_ranges → 最小重切
│   └── tests/
│       ├── test_block_id.py
│       ├── test_chunker_java.py
│       ├── test_chunker_vue.py
│       └── test_incremental.py
├── parser-java/                   # JavaParser + SymbolSolver 侧车 Maven 模块
│   ├── pom.xml                    # 依赖 com.github.javaparser:javaparser-symbol-solver-core
│   └── src/main/java/com/aip/coderag/parser/
│       ├── Main.java              # CLI：--repo --out --classfile
│       ├── GraphCollector.java    # 遍历 CompilationUnit，收集节点与边
│       └── model/NodeRecord.java, EdgeRecord.java
└── data/
    ├── chunks.jsonl               # 广度管线产出
    ├── graph_nodes.jsonl          # 深度管线产出
    ├── graph_edges.jsonl
    └── index_meta.json            # repo_id / commit_id / 统计
```

### 4.2 两条管线的分工与产出

**A. 深度管线 —— JavaParser + SymbolSolver（`parser-java/`，低频全量）**

对 `server/src/main/java` 全量解析，产出：

| 产出 | 内容 |
|---|---|
| `graph_nodes.jsonl` | package / class / interface / enum / method / field，含 `symbol`、`kind`、路径、行区间 |
| `graph_edges.jsonl` | `CALL`（方法→方法）、`EXTENDS`/`IMPLEMENTS`（类→类）、`DEPENDS_ON`（包→包/模块）、`DECLARES`（类→成员）、`ANNOTATED_BY`（可选） |

执行入口（文档规定，由 Claude Code 实现）：

```bash
cd code-rag/parser-java
mvn -q compile exec:java -Dexec.mainClass=com.aip.coderag.parser.Main \
  -Dexec.args="--repo /Users/mac/WorkBuddy/开发相关/agent-platform/server/src/main/java \
               --classpath /Users/mac/WorkBuddy/开发相关/agent-platform/server/target/classpath.txt \
               --out ../data"
```

实现要求：
- `JavaSymbolSolver` 必须注入 `CombinedTypeSolver`（`JavaParserTypeSolver` 指向源码根 + `ReflectionTypeSolver` + 从 `classpath.txt` 构造的 `JarTypeSolver`），否则跨类引用会 `UnsolvedSymbolException`
- 解析失败的文件**不得中断整体任务**：写入 `data/parse_errors.jsonl`（路径 + 异常摘要），并在验收时统计失败率
- `CALL` 边的 `source_line` 必须落在调用语句所在行的**宿主方法区间内**，这是后续和 tree-sitter 块对齐的基础

**B. 广度管线 —— tree-sitter（`src/code_rag/parsers/ts_chunker.py`，高频增量）**

用 Query 把 Java / JS / Vue-SFC 切成代码块。粒度原则：

| 语言 | 首选切块粒度 | 兜底 |
|---|---|---|
| Java | 方法 / 构造方法 / 内部类 / 枚举常量 | 超长方法（> 150 行）按 60 行 + 15 行重叠二次切分，保留父 symbol 引用 |
| JS | 命名函数 / 箭头函数常量 / class 方法 / `export default` 对象体 | 同上 |
| Vue SFC | `<script setup>` 内的函数为单位；`<template>` 按 40 行窗口（保留组件归属）；`<style>` 可跳过 | 单块上限 120 行 |

> **注意**：切块时不要把 `import` / Lombok 注解 / MyBatis `@Select` 等上下文丢掉 —— 每个块建议保留**所属类的签名头**（class 声明行 + 字段名），作为 `content_prefix` 参与 embedding（具体拼接在 Step 2 定义），本 Step 只需把 `class_signature` 字段填好。

### 4.3 ★ 统一代码块 ID 契约（两条管线必须共用）

```python
# src/code_rag/common/block_id.py
def make_block_id(repo_id: str, rel_path: str, symbol: str,
                  start_line: int, end_line: int) -> str:
    """格式: <repo_id>:<rel_path>#<symbol>@<start_line>-<end_line>
    rel_path 统一用 POSIX 相对路径（相对仓库根），不含前导 ./
    symbol 为空时用 __file__ 占位
    """
```

配套字段：
- `content_hash`：`sha1(normalized_text)`，用于判重与行号漂移后的失效判定
- `symbol_kind`：`class | interface | method | constructor | field | enum | function | component | block`
- `structural_id`：来自 JavaParser 的稳定签名（如 `com.aip.platform.llm.client.LlmClient#chat(java.util.List,...)`），**有则填**，作为符号重命名时的追踪键

一致性要求：
- **同一的 block_id 生成器**必须被两管线 import 同一个模块（`common/block_id.py`），禁止各自实现
- JavaParser 侧输出时也要吐出同样格式的 `block_id`（由 Python 侧在读取时按同一算法重算校验，不一致则记入 `data/alignment_errors.jsonl`）

### 4.4 元数据 schema（`data/chunks.jsonl` 每行一个 JSON）

```jsonc
{
  "block_id":   "agent-platform:server/src/main/java/com/aip/platform/llm/client/LlmClient.java#chat@93-136",
  "repo_id":    "agent-platform",
  "rel_path":   "server/src/main/java/com/aip/platform/llm/client/LlmClient.java",
  "lang":       "java",              // java | javascript | vue | vue-template | xml | sql
  "module":     "server",            // server | web | sql | root
  "symbol":     "LlmClient.chat",
  "symbol_kind": "method",
  "class_signature": "public class LlmClient",
  "structural_id": "com.aip.platform.llm.client.LlmClient#chat(java.util.List<com.aip.platform.llm.client.LlmMessage>,com.aip.platform.llm.entity.LlmModel)",
  "start_line": 93,
  "end_line": 136,
  "content":   "/* 原始代码文本 */",
  "content_hash": "sha1:...",
  "commit_id": "HEAD 的 sha",
  "updated_at": "2026-10-14T12:00:00+08:00"
}
```

### 4.5 增量更新策略（Step 1 的难点）

流程：

1. `git -C <repo> diff --name-status <last_commit> HEAD` → 变更文件集合
   - `A`/`M` → 重切片该文件
   - `D` → 生成**墓碑**（tombstone）记录，不物理删除，Step 3 落库时标记失效
   - `R`/`C`（重命名）→ 按 `<score>` 判定，路径变更时更新 `rel_path`，保留 `structural_id` 追踪
2. 对 `M` 类型文件：优先用 tree-sitter 的 `tree.changed_ranges(old_tree, new_tree)` 拿到受影响字节区间，映射到行号区间，**只重算与这些区间相交的块**
   - 需要为每文件缓存上一次的语法树状态（放 `cache/trees/<hash>.bin`）
   - 无法加载旧树时，退化为整文件重切
3. 行号漂移：同一文件内块的行号整体位移时，以 `content_hash` 判定「未变」，仅更新 `start_line/end_line`（保留 `block_id` 中的符号部分稳定）
4. **幂等兜底**：`make index-full` 必须能在任何时刻重跑并得到相同结果（除 `commit_id`/时间戳字段外）

---

## 5. 降级与故障处理

### 5.1 SymbolSolver classpath 不可得

降级顺序（必须在报告中说明用了哪一级）：

1. 只用 `JavaParserTypeSolver`（仅本仓库源码）→ 仓内调用链仍可得，三方库调用解析为 `unsolved`，打标记 `edge_confidence=low`
2. 完全放弃 JVM 侧车 → 用 tree-sitter 结果近似构造调用图（方法名匹配 + `this.` / 限定名前缀），`CALL` 边打 `source="approx"`
3. 若 1、2 都不行 → **停在 Step 1 报告**，不要伪造图谱数据进入 Step 3

### 5.2 tree-sitter grammar 缺失

`requirements.txt` 锁定：`tree-sitter>=0.23`、`tree-sitter-java`、`tree-sitter-javascript`。
Vue 无官方 grammar → 用 **SFC 分段**策略（`<script>` 交给 JS grammar，`<template>` 按行窗口），不要尝试找 `tree-sitter-vue`。

---

## 6. 验证命令（A1 关卡）

> 全部在 `code-rag/` 下执行。Claude Code 必须逐条运行并把真实输出贴回。

```bash
# 0) 环境
python3 --version && java -version 2>&1 | head -1

# 1) 全量切块
make index-full

# 2) 规模检查（期望：Java 块数显著高于文件数；实测基线 ~2,900，允许 ±30%）
python3 -c "
import json,collections
rows=[json.loads(l) for l in open('data/chunks.jsonl')]
c=collections.Counter(r['lang'] for r in rows)
print('total blocks:', len(rows), dict(c))
print('unique files:', len({r['rel_path'] for r in rows}))
"

# 3) 块 ID 唯一性
python3 -c "
import json,collections
ids=[json.loads(l)['block_id'] for l in open('data/chunks.jsonl')]
d=[k for k,v in collections.Counter(ids).items() if v>1]
print('duplicated block_id:', len(d)); print('OK' if not d else d[:5])
"

# 4) 覆盖率：193 个 Java 文件是否都被产出了块
python3 -c "
import json,subprocess,os
files=set()
for root,d,fs in os.walk('/Users/mac/WorkBuddy/开发相关/agent-platform/server/src/main/java'):
    files|={os.path.join(root,f) for f in fs if f.endswith('.java')}
covered={r['rel_path'] for r in map(json.loads,open('data/chunks.jsonl')) if r['lang']=='java'}
abs_cov={'/Users/mac/WorkBuddy/开发相关/agent-platform/'+p for p in covered}
print('java files:',len(files),'covered:',len(files & abs_cov))
"

# 5) 排除目录检查：不得出现 node_modules / dist / target
grep -c "node_modules\|/dist/\|/target/" data/chunks.jsonl || echo "OK: 无污染路径"

# 6) 两管线对齐：随机抽样 20 个 Java 方法块，确认能在图谱节点里找到
python3 -c "
import json,random
chunks=[json.loads(l) for l in open('data/chunks.jsonl') if json.loads(l)['lang']=='java']
nodes={json.loads(l)['block_id'] for l in open('data/graph_nodes.jsonl')}
sample=random.sample(chunks,20)
hit=sum(1 for s in sample if s['block_id'] in nodes)
print('alignment hit:',hit,'/20')
"

# 7) 图谱边数量（预期 CALL 边 >= 500）
python3 -c "
import json,collections
edges=[json.loads(l) for l in open('data/graph_edges.jsonl')]
print(collections.Counter(e['type'] for e in edges))
"

# 8) 单项测试
python3 -m pytest tests/test_block_id.py tests/test_chunker_java.py tests/test_chunker_vue.py -q

# 9) 增量一致性：模拟改动一个文件后重切，比对结果
git -C /Users/mac/WorkBuddy/开发相关/agent-platform diff --name-only HEAD~1 HEAD | head -5
make incremental COMMIT_FROM=HEAD~1
python3 -c "
import json
a={json.loads(l)['block_id'] for l in open('data/chunks.jsonl')}
b={json.loads(l)['block_id'] for l in open('data/chunks.full-ref.jsonl')}
print('diff after incremental:', len(a ^ b))
"
```

### 通过标准（全部满足才可进入 Step 2）

| # | 标准 | 阈值 |
|---|---|---|
| 1 | 代码块总量 | **≥ 2,500**（实测基线 2,871；低于 2,000 需检查是否漏走了整类文件或排除误伤） |
| 2 | Java 文件覆盖率 | ≥ 98%（193 个中最多漏 3 个，且必须出现在 `parse_errors.jsonl`） |
| 3 | `block_id` 唯一性 | 重复数 = 0 |
| 4 | 污染路径（node_modules/dist/target/.git） | 出现次数 = 0 |
| 5 | 抽样对齐率（chunk ↔ graph node） | ≥ 18/20 |
| 6 | 图谱 `CALL` 边数 | ≥ 500 条；`EXTENDS`/`IMPLEMENTS` 边合计 ≥ 100 条 |
| 7 | 单元测试 | 全部通过 |
| 8 | 增量一致性（对比全量参照） | 差异块数 ≤ 变更文件涉及的块数 + 5 |
| 9 | 未修改仓库任何既有文件 | `git -C <repo> status` 除 `docs/code-rag` 与 `code-rag/` 外无变更 |

---

## 7. 交付物清单

- [ ] `code-rag/requirements.txt`（tree-sitter / tree-sitter-java / tree-sitter-javascript / pyyaml / pytest）
- [ ] `code-rag/config.yaml`（repo 路径、repo_id、排除规则、增量参数）
- [ ] `code-rag/Makefile`（`index-full` / `java-graph` / `incremental` / `clean` / `test`）
- [ ] `code-rag/src/code_rag/common/{config,block_id,hashing}.py`
- [ ] `code-rag/src/code_rag/parsers/`（含 `*.scm` 查询文件与 Vue 分段）
- [ ] `code-rag/src/code_rag/pipeline/{scan,index_chunks,incremental}.py`
- [ ] `code-rag/parser-java/`（Maven 模块，可跑出 graph jsonl）
- [ ] `code-rag/tests/` 单元测试（≥ 10 个用例）
- [ ] `code-rag/data/{chunks,graph_nodes,graph_edges}.jsonl` + `index_meta.json`
- [ ] **A1 验证报告**（上面的命令输出汇总 + 未达标项说明）

完成后：**把 A1 报告贴给用户，等待确认再进入 `step2-embedding.md`。**
