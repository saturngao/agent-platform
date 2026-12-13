# Step 2 — 嵌入模型选择与分级策略

> 任务书｜适用工具：Claude Code｜前置：[`README.md`](./README.md)、**A1 关卡已通过**
> 目标：为 Step 1 产出的代码块建立可切换、可降级、可观测成本的 embedding 管线。

---

## 0. 上下文（Context）

- Step 1 已产出 `code-rag/data/chunks.jsonl`（实测 ~2.9k 块，含 `content` 与丰富元数据）
- 待嵌入文本 ≈ 代码块总量；单块平均 20–40 行代码
- 项目现状参考（**只读，不得改动**）：`knowledge/search/EmbeddingClient.java` 是单实现类，批处理上限 16，endpoint 自动拼 `/embeddings`，**按返回数组长度动态建 `float[]`、不做维度补齐**；`VectorUtil.cosine` 做内存余弦
- 本项目要做的差异：Provider 可切换、**维度必须固定入表**（Step 3 建 `vector(N)` 列需要）

### 选型结论

> 代码专用嵌入模型显著优于通用文本模型。
> **Voyage Code 3 / Code 2** 是代码检索领域当前最优之一 —— 作为**推荐**项。
> 但默认必须能用 OpenAI 兼容接口跑起来（任何已配置的 OpenAI 兼容网关均可），保证零门槛启动。

因此采用**分级策略（tiered policy）**，由 `config.yaml` 单一开关切换。

---

## 1. 前置条件（Preconditions）

- [ ] Step 1 的 A1 关卡已通过，`data/chunks.jsonl` 存在且行数 ≥ 2,500（实测基线 2,871）
- [ ] Python 3.11+，已安装 `openai`（OpenAI 兼容）、可选 `voyageai`
- [ ] 环境变量二选一或都配：
  - `OPENAI_API_KEY` + `OPENAI_EMBEDDING_BASE_URL`（默认走 OpenAI 兼容）
  - `VOYAGE_API_KEY`（推荐，走 Voyage Code 3）
- [ ] 已决定本次使用的**模型别名与维度**，并确认与 Step 3 的 `vector(N)` 列一致

> ❗密钥只允许出现在环境变量或 `.env`（并且必须确认 `.gitignore` 覆盖 `.env`），禁止写进 `config.yaml` 明文。

---

## 2. 目标（Objectives）

1. 定义稳定的 `Embedder` 抽象接口，实现 OpenAI 兼容 Provider 与 Voyage Provider
2. 用 `config.yaml` 的 `embedding.provider` 一键切换，失败可自动降级
3. 具备批处理能力、限流重试、缓存、成本/耗时观测
4. 产出 `data/embeddings.jsonl`（`block_id` → `vector`），供 Step 3 导入

---

## 3. 红线（Constraints）

- ❌ 不得修改 `server/src/main/java/com/aip/platform/knowledge/**`，不得「复用」Java 侧 `EmbeddingClient`
- ❌ 不得把密钥写入任何文件、日志或测试用例
- ❌ 换 embedding 模型**必须**触发重建提示：不同模型的向量空间与维度不可混用，**禁止**在同一张表里混存两种模型的向量
- ❌ 不得对注释/空行占比 > 90% 的块做无效嵌入（应跳过并打标记）

---

## 4. 实现要点（Implementation Guide）

### 4.1 目录与文件

```
code-rag/
├── src/code_rag/embedders/
│   ├── base.py            # ★ Embedder ABC + EmbedResult 数据结构
│   ├── openai_compat.py   # OpenAI 兼容 Provider（默认）
│   ├── voyage.py          # Voyage Code 3 / Code 2 Provider（推荐）
│   ├── factory.py         # 按 config 构造；provider 不可用时自动降级
│   ├── text_build.py      # ★ 待嵌入文本的拼装策略（关键，见 §4.3）
│   ├── batch.py           # 分批 / 并发 / 重试 / 限流
│   └── cache.py           # 基于 content_hash 的磁盘缓存
├── pipeline/embed.py      # 读 chunks.jsonl → 写 embeddings.jsonl
├── data/embeddings.jsonl
├── data/embed_meta.json   # provider / model / dim / count / cost / 起止时间
└── tests/test_embedders.py
```

### 4.2 Provider 接口与分级配置

```python
# src/code_rag/embedders/base.py —— 接口签名（契约，允许扩充不得破坏）
from dataclasses import dataclass

@dataclass(frozen=True)
class EmbedSpec:
    provider: str      # "openai" | "voyage"
    model: str         # e.g. "text-embedding-3-small" | "voyage-code-3"
    dim: int           # 必须与实际返回一致
    max_batch: int
    max_tokens_per_input: int = 8000

class Embedder:
    spec: EmbedSpec
    def embed(self, texts: list[str]) -> list[list[float]]: ...   # 单批，顺序对齐
    def embed_all(self, texts: list[str]) -> list[list[float]]: ... # 交由 batch.py 驱动
```

```yaml
# config.yaml —— embedding 段（分级策略）
embedding:
  # tier-1 默认：任何 OpenAI 兼容网关都能跑
  default_provider: openai
  fallback_provider: null        # openai 不可用时是否降级（一般留空）
  tiers:
    openai:
      provider: openai
      model: text-embedding-3-small
      base_url_env: OPENAI_EMBEDDING_BASE_URL   # 缺省 https://api.openai.com/v1
      api_key_env: OPENAI_API_KEY
      dim: 1536
      max_batch: 64
    voyage:
      provider: voyage
      model: voyage-code-3       # 备选 voyage-code-2
      api_key_env: VOYAGE_API_KEY
      dim: 1024                  # ★ 以实际返回为准，首次运行必须断言校验
      max_batch: 128
      input_type: document       # 检索文档侧；查询侧用 "query"
  batch:
    concurrency: 4
    max_retries: 5
    backoff_base: 1.5            # 指数退避秒
    timeout_s: 60
  cache:
    enabled: true
    dir: data/embed_cache
```

切换方式：

```bash
make embed PROVIDER=voyage MODEL=voyage-code-3
# 或
export CODE_RAG_EMBEDDING__PROVIDER=voyage
```

### 4.3 ★ 待嵌入文本拼装策略（`text_build.py`）

纯代码文本对语义检索不友好，必须拼结构化前缀。**这是效果差异最大的一环**：

```
路径：server/src/main/java/com/aip/platform/llm/client/LlmClient.java
语言：Java
类：public class LlmClient
符号：LlmClient.chat
类型：method
---- 代码 ----
<content>
```

要点：
- 前缀放在**前面**（LLM/embedding 的位置偏置），长度控制在 ≤ 120 token
- `content` 超长时按**行边界**（不做跨字符截断）裁剪到前 N 个 token，并追加 `[TRUNCATED]` 标注
- 查询侧（Step 4）必须用**同一套拼装策略的简化版**（只有自然语言问句 + 可选符号提示），并与 provider 的 `input_type=query`（Voyage）保持一致
- 与 Step 1 的 `content_prefix` 字段约定保持一致

### 4.4 批处理、重试与降级

- 分批：`max_batch` 上限 + **token 感知**（按字符数预估，超过则自动拆批），不要只看条数
- 重试：仅对 `429 / 5xx / Timeout` 做指数退避重试（最多 `max_retries` 次），4xx 参数错误立即失败
- 限流：并发 ≤ `concurrency`；遇到 `429` 时全局降速（半并发）持续 30s
- 降级链：`voyage` 不可用（无 key / 配额耗尽）→ 自动切 `openai` + 在 `embed_meta.json` 记录 `degraded: true`
- 缓存：以 `sha1(prefix + content)` 为 key 存 `data/embed_cache/`，命中则跳过请求（重跑必须 0 请求、结果一致）
- 断点续跑：`embeddings.jsonl` 已存在 `block_id` 则跳过；中断后重跑不重复计费

### 4.5 维度与模型变更保护

启动时必须执行一次 **probe**：嵌入 1 条样本文本，断言 `len(vec) == spec.dim`，不符则：
1. 以实际维度为准，`data/embed_meta.json` 记录 `dim_actual`
2. **若库表已建且维度不同 → 立即中止**，提示用户先执行 `make db-reset-vector` 或换库（Step 3 会给出重建命令）

---

## 5. 验证命令（A2 关卡）

```bash
cd code-rag

# 1) 维度探测（两 Provider 都必须跑）
python3 -m code_rag.cli embed-probe --provider openai
python3 -m code_rag.cli embed-probe --provider voyage   # 无 key 时允许跳过并记录

# 2) 小样本试跑：只嵌 50 个 Java 方法块
python3 -m code_rag.cli embed --limit 50 --lang java --out data/embeddings.sample.jsonl

# 3) 质量抽检：同类方法应当彼此更近 —— 用已知相似对验证
python3 - <<'PY'
import json, itertools, math
rows=[json.loads(l) for l in open('data/embeddings.sample.jsonl')]
v={r['block_id']:r['vector'] for r in rows}
def cos(a,b):
    s=sum(x*y for x,y in zip(a,b))
    return s/(math.sqrt(sum(x*x for x in a))*math.sqrt(sum(y*y for y in b)))
pairs=list(itertools.combinations(list(v)[:30],2))
sims=sorted(((cos(v[a],v[b]),a,b) for a,b in pairs),reverse=True)
for s,a,b in sims[:5]: print(round(s,4),'|',a.split('#')[-1],'<->',b.split('#')[-1])
print('avg top5 sim:',round(sum(s for s,_,_ in sims[:5])/5,4))
PY

# 4) 缓存命中（第二次跑应当几乎无网络请求）
python3 -m code_rag.cli embed --limit 50 --lang java --out data/embeddings.sample.jsonl
python3 -c "import json;m=json.load(open('data/embed_meta.json'));print('requests:',m.get('request_count'),'cache_hit:',m.get('cache_hit'))"

# 5) 重试/降级演练：把 key 置为非法，期望 5 次退避后降级或明确报错（不得静默）
python3 -m pytest tests/test_embedders.py -q -k "retry or fallback or probe"

# 6) 全量嵌入（确认无误后）
make embed

# 7) 一致性：embedding 条数与 chunks 条数对齐
python3 -c "
import json
c=[json.loads(l)['block_id'] for l in open('data/chunks.jsonl')]
e=[json.loads(l)['block_id'] for l in open('data/embeddings.jsonl')]
print('chunks:',len(c),'embeddings:',len(e),'missing:',len(set(c)-set(e)))
"
```

### 通过标准（全部满足才进入 Step 3）

| # | 标准 | 阈值 |
|---|---|---|
| 1 | 双 Provider 探测 | `openai` 必须通过；`voyage` 无 key 时须明确报告 SKIP（不得伪装成功） |
| 2 | 维度断言 | 实际返回维度 == `spec.dim`，否则已按中止/重建流程处理 |
| 3 | 相似对抽检 | 同一类内方法相似度 top5 均值 ≥ 0.55（Voyage Code 3 预期更高） |
| 4 | 缓存有效性 | 二次同参运行 `request_count` ≈ 0，`cache_hit` ≈ 100% |
| 5 | 错误处理 | 非法 key 触发指数退避并最终降级或抛出可读异常，**无静默成功** |
| 6 | 断点续跑 | 中断后重跑不重复请求已完成的块 |
| 7 | 覆盖率 | `missing = 0`（跳过注释型块的例外须计入 `embed_meta.json.skipped`） |
| 8 | 密钥安全 | `grep -R "sk-" config.yaml Makefile src/ | grep -v _ENV` 无结果 |

---

## 6. 交付物清单

- [ ] `src/code_rag/embedders/{base,openai_compat,voyage,factory,text_build,batch,cache}.py`
- [ ] `config.yaml` 的 `embedding` 分级配置段
- [ ] `pipeline/embed.py` + `make embed` / `make embed-probe` 目标
- [ ] `data/embeddings.jsonl` + `data/embed_meta.json`（含 provider/model/dim/count/cost/耗时）
- [ ] `tests/test_embedders.py`（≥ 8 个用例：probe / batch / retry / fallback / cache / skip-empty）
- [ ] **A2 验证报告**（含相似对抽检结果与实际 token 成本估算）

完成后：**把 A2 报告贴给用户，等待确认再进入 `step3-vector-store.md`。**
