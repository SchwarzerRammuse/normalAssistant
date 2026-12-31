# normalAssistant 核心数据模型

数据库：MySQL 5.7，`utf8mb4`；库名暂定 `normal_assistant`。所有表使用 InnoDB。

## 1. 关系概览

```text
app_user 1──N document (owner_user_id, 预留私有文档)
document 1──N document_version 1──N document_chunk
document.active_version_id ──> document_version.id（仅该版本参与检索）
document_chunk ──(qdrant_point_id)──> Qdrant point
app_user 1──N conversation 1──N chat_message
evaluation_question 1──N evaluation_expected_chunk
```

## 2. 表设计

### 2.1 `app_user`

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `id` | BIGINT UNSIGNED PK AUTO_INCREMENT | 用户 ID |
| `username` | VARCHAR(64) UNIQUE | 登录名 |
| `password_hash` | VARCHAR(100) | PBKDF2 哈希 |
| `role` | VARCHAR(16) | `admin` / `normal` |
| `status` | TINYINT | 1 启用，0 禁用 |
| `created_at` / `updated_at` | DATETIME | 时间戳 |

### 2.2 `document`（逻辑文档）

代表“一篇文档”，跨版本保持不变。

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `id` | BIGINT UNSIGNED PK AUTO_INCREMENT | 文档 ID |
| `title` | VARCHAR(255) | 文档标题（默认取上传文件名去扩展名） |
| `owner_user_id` | BIGINT UNSIGNED NULL | 归属用户；`PUBLIC` 文档可为 NULL 或上传管理员；预留私有文档 |
| `visibility` | VARCHAR(16) | `PUBLIC` / `PRIVATE`，第一版只写 `PUBLIC` |
| `active_version_id` | BIGINT UNSIGNED NULL | 当前生效版本；解析/索引未完成时为 NULL |
| `status` | VARCHAR(16) | `pending` / `processing` / `ready` / `failed` / `disabled` |
| `created_by` | BIGINT UNSIGNED NULL | 创建人（admin） |
| `deleted_at` | DATETIME NULL | 软删除预留；第一版删除直接级联清理 |
| `created_at` / `updated_at` | DATETIME | 时间戳 |

索引与约束：

- `KEY idx_document_visibility_owner (visibility, owner_user_id)`：权限过滤
- `KEY idx_document_status (status)`
- `FK owner_user_id / created_by -> app_user(id) ON DELETE SET NULL`
- `active_version_id` 不加外键或使用 `ON DELETE SET NULL`，避免与 `document_version.document_id` 形成循环删除问题；切换版本时在同事务更新。

### 2.3 `document_version`（文档版本）

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `id` | BIGINT UNSIGNED PK AUTO_INCREMENT | 版本 ID |
| `document_id` | BIGINT UNSIGNED | 所属逻辑文档 |
| `version_no` | INT UNSIGNED | 文档内版本号，从 1 递增 |
| `original_filename` | VARCHAR(255) | 上传原始文件名 |
| `file_type` | VARCHAR(16) | `md` / `txt` / `docx`（后续可扩展 `txt+ocr` 等） |
| `relative_path` | VARCHAR(512) | 相对部署目录 `source/` 的存储路径 |
| `file_hash` | CHAR(64) | 原文件 SHA-256，用于同版本/版本判重 |
| `file_size` | BIGINT UNSIGNED | 字节数 |
| `status` | VARCHAR(16) | `pending` / `parsing` / `chunking` / `indexing` / `ready` / `archived` / `failed` |
| `activate_after_index` | TINYINT(1) | 索引完成后是否自动切换为 active（回滚 archived 版本时置 1，完成后清零） |
| `chunk_count` | INT UNSIGNED | 切片数 |
| `char_count` | INT UNSIGNED | 提取文本字符数 |
| `token_count` | INT UNSIGNED | 切片 token 总数（统计用） |
| `error_message` | VARCHAR(1000) NULL | 失败原因 |
| `created_by` | BIGINT UNSIGNED NULL | 上传人 |
| `created_at` / `updated_at` | DATETIME | 时间戳 |
| `indexed_at` | DATETIME NULL | 向量化完成时间 |

索引与约束：

- `UNIQUE KEY uk_document_version_no (document_id, version_no)`
- `KEY idx_document_version_status (status)`
- `UNIQUE KEY uk_document_version_hash (document_id, file_hash)`：同一文档同一内容不重复建版本
- `FK document_id -> document(id) ON DELETE CASCADE`
- `FK created_by -> app_user(id) ON DELETE SET NULL`

版本状态流转（建议）：

```text
pending -> parsing -> chunking -> indexing -> ready
                              \-> failed（可从 pending 重试）
ready -> archived（新版本生效/回滚后的旧版本）
archived -> indexing -> ready（回滚时重新索引）
```

### 2.4 `document_chunk`（文档切片）

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `id` | BIGINT UNSIGNED PK AUTO_INCREMENT | 切片 ID（评测期望切片引用它） |
| `document_id` | BIGINT UNSIGNED | 冗余文档 ID，便于权限过滤/按文档清理 |
| `version_id` | BIGINT UNSIGNED | 所属文档版本 |
| `chunk_index` | INT UNSIGNED | 版本内切片顺序号，从 0 或 1 开始（统一从 1） |
| `text` | MEDIUMTEXT | 送给 embedding / rerank / 大模型的切片文本 |
| `token_count` | INT UNSIGNED | jtokkit token 数 |
| `heading_path` | VARCHAR(512) NULL | 章节路径，如 `第2章 > 安装`；txt 可为空 |
| `block_start` / `block_end` | INT UNSIGNED NULL | 来源解析块范围（段落/块序号），便于定位 |
| `metadata` | JSON NULL | 扩展元数据：`source_type`(text/ocr/asr)、`page_no`、`time_start_ms` 等 |
| `content_hash` | CHAR(64) | 切片内容 SHA-256 |
| `qdrant_point_id` | CHAR(36) NULL | Qdrant point UUID，确定性映射 `chunk.id` |
| `embedding_status` | VARCHAR(16) | `pending` / `indexed` / `failed` / `archived` |
| `created_at` | DATETIME | 时间戳 |

索引与约束：

- `UNIQUE KEY uk_chunk_version_index (version_id, chunk_index)`
- `KEY idx_chunk_document (document_id)`
- `KEY idx_chunk_embedding_status (version_id, embedding_status)`
- `FULLTEXT KEY ft_chunk_text (text) WITH PARSER ngram`（MySQL 5.7）
- `FK version_id -> document_version(id) ON DELETE CASCADE`（`document_id` 仅建索引冗余，不再重复建外键，删除文档时通过版本级联清理切片）

说明：

- 切片只在所属版本内唯一；不同版本的同一内容可以有不同 chunk id。
- 仅 `document.active_version_id = version_id` 的切片参与在线检索；旧版本切片保留但 `embedding_status='archived'`，Qdrant 点被删除。
- 回滚到旧版本时，将该版本切片重新置为 pending 并异步向量化，完成后再切 `active_version_id`。

### 2.5 Qdrant payload

collection 暂定 `normal_assistant_chunks`，Cosine，1024 维（`BAAI/bge-m3`）。payload 至少包含：

| 字段 | 类型 | 用途 |
| --- | --- | --- |
| `text` | string | Spring AI 默认保存的正文 |
| `chunk_id` | int | MySQL 切片 ID |
| `document_id` | int | 文档 ID |
| `version_id` | int | 版本 ID |
| `chunk_index` | int | 切片序号 |
| `visibility` | keyword | `PUBLIC` / `PRIVATE`，权限过滤预留 |
| `owner_user_id` | int | 归属人；公共文档用 0（避免 Long 被转字符串，统一用 int） |
| `heading_path` | keyword/string | 章节路径（可选） |
| `source_type` | keyword | `text`，后续 `ocr` / `asr` |

> 沿用 ChatQy 经验：需要数值过滤的 payload 字段用 `int`，Spring AI 会把 `Long` 转成字符串。

权限过滤表达式（普通用户）：

```text
visibility == "PUBLIC" OR owner_user_id == <currentUserId>
```

同时必须限定 `version_id` 为当前 active 版本，或依赖“旧版本向量已删除 + 仅 active 版本入库”的不变量；为防脏数据，建议检索时仍附加 `version_id` 过滤。管理员查询不附加权限过滤，但仍限定 active 版本（或显式指定版本）。

### 2.6 `conversation`

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `id` | BIGINT UNSIGNED PK AUTO_INCREMENT | 会话 ID |
| `user_id` | BIGINT UNSIGNED | 归属用户 |
| `title` | VARCHAR(128) NULL | 首轮问题自动生成/截断，可重命名 |
| `debug_enabled` | TINYINT(1) | 会话级 debug 开关，默认 0，仅管理员可切换 |
| `created_at` / `updated_at` | DATETIME | 时间戳 |

索引：`KEY idx_conversation_user (user_id, updated_at)`；`FK user_id -> app_user(id) ON DELETE CASCADE`。

第一版只有公共知识库，不在会话上绑定文档或知识库范围。

### 2.7 `chat_message`

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `id` | BIGINT UNSIGNED PK AUTO_INCREMENT | 消息 ID |
| `conversation_id` | BIGINT UNSIGNED | 会话 ID |
| `role` | VARCHAR(16) | `user` / `assistant` |
| `content` | MEDIUMTEXT | 消息正文 |
| `citations` | JSON NULL | 引用快照数组：文档 ID/标题、版本号、切片 ID、章节、块序号、原文片段、分数 |
| `prompt_tokens` / `completion_tokens` / `total_tokens` | INT UNSIGNED | token 用量 |
| `model` | VARCHAR(64) NULL | 模型名 |
| `latency_ms` | INT UNSIGNED NULL | 生成耗时 |
| `debug_trace` | LONGTEXT NULL | 管理员 debug 模式完整链路 JSON |
| `created_at` | DATETIME | 时间戳 |

索引：`KEY idx_chat_message_conversation (conversation_id, id)`；`FK conversation_id -> conversation(id) ON DELETE CASCADE`。

引用快照不依赖源文档版本后续是否被删除/更新，历史回答仍能展示当时的出处。

阶段 4 落库约定：

- `citations` JSON 数组元素字段：`index`、`chunkId`、`documentId`、`versionId`、`documentTitle`、`versionNo`、`chunkIndex`、`headingPath`、`blockStart`、`blockEnd`、`text`、`retrievalScore`、`rerankScore`。
- `user` 消息的 `citations` 为 NULL，token 列写 0；`assistant` 消息必写 `citations`（无引用时为空数组 `[]`）与 `model / latency_ms`。
- 响应中的 `usage` 由 `prompt_tokens / completion_tokens / total_tokens` 组装；配额求和直接 `SUM(total_tokens)`（用户维度 JOIN `conversation`）。
- 短期记忆不新增表：请求前从 `chat_message` 查最近 `memory.max_turns * 2` 条消息，按 token 预算裁剪后拼进 prompt。
- `debug_trace` 仅在“管理员请求 + 会话 `debug_enabled=1`”时写入，结构包含 `request / retrieval / prompt / generation` 四段；普通用户请求永不采集，接口响应永不返回。

### 2.8 `runtime_config`

沿用 ChatQy 结构：

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `id` | BIGINT UNSIGNED PK AUTO_INCREMENT | 主键 |
| `scope` | VARCHAR(16) | `global` / `conversation` |
| `scope_id` | BIGINT UNSIGNED | global 为 0，conversation 为会话 ID |
| `config_type` | VARCHAR(16) | `retrieval` / `rerank` / `context` / `quota` / `index` |
| `config_key` | VARCHAR(64) | 参数名 |
| `config_value` | VARCHAR(512) | 参数值 |
| `updated_at` | DATETIME | 更新时间 |

`UNIQUE KEY uk_runtime_config_scope_key (scope, scope_id, config_key)`。

阶段 4 实际启用的 `config_key`（括号内为默认值，范围校验在 `RuntimeConfigService` 中统一完成）：

- `retrieval.top_k`（10，1–200）：dense 向量召回候选数
- `retrieval.similarity_threshold`（0.0，0–1）
- `retrieval.keyword_top_k`（30，1–200）：MySQL 全文关键词召回候选数
- `retrieval.rrf_k`（60，1–1000）：RRF 常数 k
- `rerank.candidate_top_k`（30，1–200）：RRF 融合后进入 rerank 的候选上限
- `rerank.top_n`（5，1–100；不能大于 `rerank.candidate_top_k`）
- `rerank.min_score`（0.2，0–1）：rerank 最低相关度阈值，0 表示关闭
- `context.max_tokens`（2000，1–20000）
- `context.max_chunks`（5，1–20）
- `quota.user_max_tokens`（0，不限制）
- `quota.conversation_max_tokens`（0，不限制）

`scope='global', scope_id=0` 覆盖 `application.yml` 默认值；`scope='conversation', scope_id=<conversationId>` 优先于 global。读取时遇到损坏值回退默认值并记录 WARN；`index` 类型仍用于阶段 3 的 HNSW `m / ef_construct / ef_search`。

### 2.9 评测表（沿用 ChatQy 思路）

- `evaluation_question`：`id`、`question`、`remark`、`enabled`、`created_by`、`created_at`、`updated_at`
- `evaluation_expected_chunk`：`question_id`、`chunk_id`（联合唯一）；第一版期望切片只要求来自 ready/archived 版本即可
- `evaluation_run`：`id`、`question_id`、`run_batch_id`、`hit_at_1/3/5`、`recall_at_1/3/5`、`mrr_at_1/3/5`、`params_json`、`results_json`、`created_at`

评测时优先按当前 active 版本的有效切片计算；若期望切片属于旧版本，运行前可提示或跳过。

## 3. 关键设计决策

1. **逻辑文档与版本分离**：同一文档重传不会产生两个互不相关的文档；引用和历史会话仍能通过文档 ID 聚合。
2. **切片归属版本而非只归属文档**：评测、引用、重建索引、回滚都以版本为单位，避免新旧切片混检。
3. **权限字段放在 document 上，Qdrant payload 冗余 visibility/owner**：检索层向量分支和关键词分支都能直接做权限过滤，第一版全 PUBLIC 但逻辑统一。
4. **先建新版本再切 active**：索引失败不影响旧版本服务；切 active 是原子操作。
5. **原始文件保留在 source/**：相对路径入库，不提交 Git；删除文档时同步清理源文件或移入归档目录（第一版直接删除）。
6. **文档解析块定位**：`heading_path + block_start/block_end` 作为首版引用定位；docx 页码不稳定，不强行存 page。
7. **不把 ChatQy 的 `corpus_file/corpus_message` 直接搬过来**：新项目从文档语义建模，避免历史包袱。
