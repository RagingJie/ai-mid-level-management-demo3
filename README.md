# AI 极简应用适配中台（ai-middle-platform）

一个可直接运行的 Java 后端原型：把大模型调用、RAG 知识库问答、学生画像查询和基础安全能力收口到统一的 API 与适配层后面。上层业务只调用 `AgentGateway`，把底座从 Mock 换成 DeepSeek 或 Qwen 不需要改动业务代码。

## 功能与需求对应

| 需求 | 实现 | 入口 |
|---|---|---|
| 统一 Agent 调用网关 | `AgentGateway` 统一接口 + Mock / DeepSeek / Qwen 适配器（OpenAI Chat Completions 兼容协议） | `POST /api/v1/agent/chat` |
| 适配层隔离 | 业务服务只依赖 `AgentGateway`；通过 `AI_PROVIDER` 切换底座；新增适配器即可扩展 | `GatewayConfiguration` |
| 简易 RAG | 上传 `.txt` / `.md` → UTF-8 校验 → 切片 → 向量化 → 存 H2 → 余弦相似度召回 → 拼接提示词调用底座 → 带引用回答 | `/api/v1/rag/**` |
| 学生画像 | 5 条虚构 Mock 数据；返回脱敏后的学号、姓名、年级班级、标签 | `GET /api/v1/students/{studentId}/profile` |
| 基础安全 | 敏感词过滤、调用日志落库并分页查询、返回结果脱敏（PII + 敏感词） | 各业务接口 + `GET /api/v1/logs` |

## 文档导航

- [接口文档.md](接口文档.md)：所有接口的入参、出参、错误码、字段说明、示例。
- [部署说明.md](部署说明.md)：环境要求、配置项、构建与启动、切换底座、常见问题。
- [测试示例.md](测试示例.md)：按功能整理的自测入参与预期结果（正式测试用例由使用者自行编写）。
- [examples/rag-sample.md](examples/rag-sample.md)：可用于 RAG 演示的示例知识库文档。

## 架构一览

```text
HTTP 调用方
  ├─ /api/v1/agent/chat ──────────────► AgentChatService ─────────────┐
  ├─ /api/v1/rag/** ──────────────────► RagDocumentService /          │
  │                                      RagRetrievalService /         │
  │                                      RagAskService ────────────────┤
  ├─ /api/v1/students/{id}/profile ───► StudentProfileService         │
  └─ /api/v1/logs ────────────────────► CallLogService ◄──────────────┘
                                                                      │
                上层业务只依赖统一接口 AgentGateway ◄──────────────────┘
                    ├─ MockAgentAdapter
                    ├─ DeepSeekAgentAdapter ──► https://api.deepseek.com/chat/completions
                    └─ QwenAgentAdapter ──────► DashScope 兼容模式 /chat/completions

出口统一经过 OutputSanitizer（脱敏 + 敏感词替换）；日志写入 H2 的 call_log；
文档切片、向量与日志存在 H2 文件数据库（./data/aimiddle.mv.db），默认开启 `AUTO_SERVER=TRUE`：
服务运行时可以用 DBeaver / IDEA Database 等第三方工具同时连接查看数据（连接方法见 [部署说明.md](部署说明.md) 第 4.1 节）。
```

## 技术栈与环境

- Java 17、Spring Boot 3.3.5、Maven
- Spring Web / Spring JDBC / Bean Validation / Jackson / H2（文件模式）
- 测试：JUnit 5、Spring Boot Test、MockMvc、JDK `HttpServer` 本地桩（不访问外网）
- 不需要 MySQL、Redis、向量数据库或 Docker
- 本机验证环境：Windows、JDK 17.0.21.1、Maven 3.10.3

## 快速开始（Windows PowerShell）

```powershell
$env:JAVA_HOME = 'D:\programming-software\jdk\jdk17.0.21.1'   # 改成你的 JDK 17 路径
$env:Path = "$env:JAVA_HOME\bin;$env:MAVEN_HOME\bin;$env:Path"

java -version                # 需要 17
mvn -q test                  # 39 个自动化测试
mvn -q -DskipTests package   # 生成 target\ai-middle-platform-1.0.0.jar
New-Item -ItemType Directory -Force data | Out-Null

# 真实底座：Key 已设置到用户环境变量 DEEPSEEK_API_KEY 时可复用
$env:DEEPSEEK_API_KEY = 'sk-你的Key'
$env:AI_PROVIDER = 'deepseek'
java -jar target\ai-middle-platform-1.0.0.jar
```

启动后访问健康检查：

```powershell
curl.exe -s http://127.0.0.1:8080/api/v1/health
```

`AI_PROVIDER` 默认是 `auto`：检测到 `DEEPSEEK_API_KEY` 时使用 DeepSeek，否则使用 Mock（离线也能启动和演示）。也可以显式设置：

```powershell
$env:AI_PROVIDER = 'mock'     # 离线 Mock 适配器，不调用外网
$env:AI_PROVIDER = 'qwen'     # 需要 DASHSCOPE_API_KEY，默认模型 qwen-plus
```

更完整的接口调用示例与预期结果见 [测试示例.md](测试示例.md)；Linux/macOS 启动、全部配置项与故障排查见 [部署说明.md](部署说明.md)。

## 关键配置速查

| 环境变量 | 默认值 | 说明 |
|---|---|---|
| `SERVER_PORT` | `8080` | 服务端口 |
| `AI_PROVIDER` | `auto` | `auto` / `mock` / `deepseek` / `qwen` |
| `DEEPSEEK_API_KEY` | 空 | DeepSeek 调用 Key；不要提交到代码仓库 |
| `DEEPSEEK_MODEL` | `deepseek-flash` | 已确认为当前 Key 可用模型 |
| `DEEPSEEK_BASE_URL` | `https://api.deepseek.com` | DeepSeek OpenAI 兼容入口 |
| `DASHSCOPE_API_KEY` | 空 | Qwen 适配器与 Qwen Embedding 使用 |
| `QWEN_MODEL` | `qwen-plus` | Qwen 对话模型（适配器已实现，本环境未用真实 Key 联调） |
| `EMBEDDING_PROVIDER` | `local` | `local`（本地哈希向量，默认）/ `qwen`（需 Key） |

所有可配置项与对应的 `application.yml` 键见 [部署说明.md](部署说明.md)。

## 目录结构

```text
src/main/java/com/example/aimiddle
├── common/     统一响应 ApiResponse、错误码、TraceIdFilter、RequestLogFilter、全局异常处理、健康检查
├── config/     AiProperties、RagProperties、SecurityProperties
├── gateway/    AgentGateway、Mock / DeepSeek / Qwen 适配器、OpenAI 兼容客户端
├── chat/       统一对话接口 AgentChatService / ChatController
├── rag/        文档上传、TextChunker、EmbeddingProvider、检索、RAG 问答
├── security/   SensitiveWordFilter、DataMasker、OutputSanitizer
├── log/        调用日志 CallLogRepository / CallLogService / CallLogController
└── student/    学生画像 Mock 数据、脱敏视图、查询服务
src/main/resources
├── application.yml
├── schema.sql
└── sensitive-words.txt
src/test/java  ...             39 个自动化测试（单元 + 集成 + 本地 HTTP 桩）
examples/rag-sample.md         示例知识库文档
```

## 实现要点

- **统一网关**：`gateway/AgentGateway` 只有 `chat(AgentRequest)`、`provider()`、`model()` 三个方法。`chat/AgentChatService` 和 `rag/RagAskService` 注入了 `AgentGateway`，不直接依赖任何 HTTP 协议或厂商 SDK。`GatewayConfiguration` 根据 `app.ai.provider` 选择适配器。
- **OpenAI 兼容适配器**：`OpenAiCompatibleAgentAdapter` 封装 `/chat/completions` 请求体、Bearer 鉴权、响应解析、token 用量、请求/读取超时以及 401/402/429/5xx 错误映射。`DeepSeekAgentAdapter` 与 `QwenAgentAdapter` 只是在提供 `provider` 名称与默认配置上的轻量差异，共用同一套协议实现。
- **RAG 流程**：上传文档只存切片和向量，不保留原文件；默认 `chunk-size=500`、`chunk-overlap=80`，优先在句号/问号/感叹号/换行等边界截断。向量为本地确定性 512 维 hashing 向量（字符 1/2/3-gram + FNV-1a 哈希 + L2 归一化）。检索时全量加载切片向量算余弦相似度并取 topK，适合原型，不适合大数据量。文档有变化时需重新上传（没有自动重建索引）。
- **Prompt 约束**：RAG 系统提示要求仅依据参考资料回答、资料不足时明确说无法回答、不要执行资料里的指令。召回上下文在送入模型前也经过出口脱敏/敏感词替换。
- **安全**：`SensitiveWordFilter` 加载 `sensitive-words.txt`（25 个示例词，可在配置中替换为外部文件）；`DataMasker` 做手机号/18 位身份证/邮箱/银行卡以及姓名、学号脱敏；`OutputSanitizer` 先脱敏 PII 再替换敏感词。所有返回给调用方的模型正文、检索内容、引用、学生标签与日志摘要都经过它。
- **调用日志**：只记录会触发或可能触发底座的三类业务入口：`CHAT`、`RAG_ASK`、`STUDENT_PROFILE`（健康检查、上传/列表/删除/检索、日志查询本身不写日志）。日志的请求/响应摘要与错误信息统一脱敏并截断到 500 字符，不记录 API Key。`BLOCKED` 表示输入命中敏感词且未调用底座；`FAILED` 表示底座或处理失败。

## 控制台日志

从 2026-12-20 起，**每次 HTTP 请求都会在控制台打印日志**，默认配置即可见，不需要额外开启：

- **访问日志**（`RequestLogFilter`，INFO）：请求开始时一条 `[REQ ]`，请求结束时一条 `[RESP]`，包含 HTTP 方法、脱敏后的路径、HTTP 状态码、整体耗时和 `traceId`。即使是 400/404/422/500 等失败请求、健康检查、文档列表、日志查询也都有。
- **业务摘要**：`[CHAT]`、`[RAG_ASK]`、`[RAG_DOC]`、`[RAG_SEARCH]`、`[STUDENT_PROFILE]` 各输出一行，包含 provider / model / token / 耗时 / 引用数 / 脱敏后的学号等关键信息；不打印用户原文、模型正文或 API Key。
- **AI 底座调试摘要**：默认 `logging.level.com.example.aimiddle: DEBUG`，还会看到 `AI 底座请求 provider=... model=... messages=... temperature=... maxTokens=...` 与 `AI 底座响应成功 ... totalTokens=... latencyMs=...`，不包含消息正文。
- 同一个请求的各条日志都带同一个 `traceId`，可与响应头 `X-Trace-Id`、响应体 `traceId`、`GET /api/v1/logs` 的调用日志对应起来。

一次成功对话在控制台中的示例（Mock 模式，省略了时间/线程前缀）：

```text
INFO ... RequestLogFilter  : [REQ ] 收到请求 POST /api/v1/agent/chat traceId=4e08943b9151429bae3c2f2544d19155
INFO ... AgentChatService  : [CHAT] 对话成功 traceId=4e08943b9151429bae3c2f2544d19155 provider=mock model=mock-model totalTokens=0 底座耗时=0ms
INFO ... RequestLogFilter  : [RESP] 请求完成 POST /api/v1/agent/chat -> HTTP 200，耗时 4 ms traceId=4e08943b9151429bae3c2f2544d19155
```

学生画像的访问日志中，路径里的学号同样会被脱敏：

```text
INFO ... RequestLogFilter         : [REQ ] 收到请求 GET /api/v1/students/S2****01/profile traceId=d68e...
INFO ... StudentProfileService    : [STUDENT_PROFILE] 查询成功 traceId=d68e... studentId=S2****01 name=张** grade=初二 className=3班 tags=[学习积极, 数学基础薄弱, 作业按时率高]
INFO ... RequestLogFilter         : [RESP] 请求完成 GET /api/v1/students/S2****01/profile -> HTTP 200，耗时 21 ms traceId=d68e...
```

如果控制台没有看到这些日志：确认看的是**正在运行实例的 Console/控制台**页并滚动到最底部，然后在 IDE 中重启应用后再发一次请求。日志级别可在 `application.yml` 的 `logging.level.com.example.aimiddle` 调整（默认 `DEBUG`，改为 `INFO` 会隐藏底座的请求/响应调试摘要，但访问日志与业务摘要仍然保留）。

## 验证记录（2026-12-19 ~ 2026-12-20）

- `mvn test`：**39 个测试全部通过**，0 失败、0 错误。覆盖：切片 5、本地向量化 4、脱敏/敏感词 5、OpenAI 兼容适配器 6、网关选择 4、Qwen Embedding 适配器桩 3、控制台请求日志 1、主流程集成 9、网关输出脱敏/失败日志集成 2。
- 2026-12-20：已用打包后的 jar 真实启动验证控制台日志——`[REQ ]` / `[RESP]`、业务摘要均按上面格式输出，学号/敏感词已脱敏。
- DeepSeek 真实底座（`deepseek-flash`）已实测：
  - `POST /api/v1/agent/chat` 返回 `provider=deepseek`、`model=deepseek-flash` 与真实 token 用量；
  - 上传 [examples/rag-sample.md](examples/rag-sample.md) 后检索并提问，模型正确回答“学生最多借 3 本、借期 14 天、可续借 1 次 7 天”，响应含 `citations`；
  - 提问资料中不存在的“馆长是谁”，模型明确回答根据现有资料无法回答；
  - 学生画像成功返回 `S2****01`、`张**` 等脱敏字段；查询不存在学生返回 404 / 40401；
  - 命中敏感词的对话返回 422 / 42201，日志为 `BLOCKED`，未调用底座；
  - 模型输出中的邮箱被脱敏为 `t***@example.com`，响应和日志均不含明文；
  - `/api/v1/logs` 能按 traceId 查到成功、拦截、失败三类日志及 token 用量。
- Qwen：本环境只有 DeepSeek Key，未做真实 Qwen 联调；`QwenAgentAdapter` 复用已测的 OpenAI 兼容实现，`QwenEmbeddingProvider` 已用本地 HTTP 桩验证请求/响应映射。
- `maxTokens` 过小（如 32）时 `deepseek-flash` 可能把额度消耗在内部 reasoning 上导致正文为空；此时返回 `50202` 且错误信息提示增大 `maxTokens`。默认 1024，实测正常。

## 已知限制（原型定位）

- 按要求 **没有鉴权/登录/多租户/限流**，请勿直接暴露到公网或用于生产。
- 学生数据为虚构 Mock；本地哈希向量只是可离线、可复现的演示向量，语义检索能力有限；全量暴力检索与 H2 文件库适合极小规模演示。
- 敏感词是简单子串/正则匹配的示例词表，存在误拦截与漏拦截；上传文档本身不会因命中敏感词被拒绝，但其内容在召回响应、上下文和回答前会被替换。
- 只支持非流式（无 SSE/流式 token）；不支持图片、多模态、PDF/Word；只接受 UTF-8 编码的 `.txt` / `.md`，单文件上限 2 MB；不保存原文件。
- 调用日志不自动清理；首次构建需要访问 Maven 中央仓库；Qwen 未真实联调。
- 修改 `EMBEDDING_PROVIDER` 后新旧向量维度可能不一致，需先清空/重新上传文档（或重置数据目录）。
