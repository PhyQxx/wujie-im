# AI 请求日志实现规格

日期：2026-12-08

本规格对应[AI 请求日志](../需求/AI请求日志.md)（AC-01～AC-10）。

## 一、实现方案与设计决策

### 1. 收口点：`AiCallBilling`

所有 AI 调用本来就经过 `AiCallBilling.start/finish`，因此日志只在 `Call.finish` 一处产生，各业务链路（私聊流式、群聊、频道讨论、配置测试、群聊小结）无需各自埋点。

`start` 新增第四个参数 `RequestSpec`，`finish` 新增第四个参数 `error`：

```java
Call start(long user, Context context, String input, RequestSpec spec)
void finish(State state, String reply, long tokens, String error)   // 保留 3 参重载，error 传 null
```

`RequestSpec` 是「调用方手里已有的模型配置摘要」，只用于日志、不参与计费：

```java
public record RequestSpec(Long configId, String provider, String model, String systemPrompt, int historySize) {
    static final RequestSpec EMPTY;                       // 无配置摘要时的兜底
    static RequestSpec of(AiConfig config, List<String> history);  // 取实际发送的 config 与历史条数
}
```

- `AiService.chatForUser` 与 `StreamingAiService.chat` 各自在 `start` 前调用 `RequestSpec.of(config, history)`。由于 `RobotMessageHandler.withPersonaContext` 已把**人设注入后**的 `AiConfig` 传给这两个服务，`systemPrompt` 天然是实际发送给模型的完整提示词（AC-04）。
- `historySize` 取 `history.size()`，即随请求携带的历史消息条数，不含本轮 `input` 与 `system` 消息。

### 2. 状态与错误摘要

`State`（计费用枚举）到日志 `status` 的映射：

| State | status |
| --- | --- |
| `COMPLETED` | `COMPLETED` |
| `FAILED` | `FAILED` |
| `TIMED_OUT` | `TIMED_OUT` |
| `STOPPED` | `STOPPED` |
| 其他（`RESERVED`、`REFUNDED` 等不应出现在 finish 路径） | `FAILED` |

`error_msg` 由 `AiRequestLogService.summarize(Throwable)` 生成：优先 `getMessage()`，为空时退化为异常类型名，落库前截断 255 字。取值位置：

- `AiService`：`catch (RuntimeException)` 中记录后原样抛出；`AI_PROVIDER_TIMEOUT` 仍映射 `TIMED_OUT`。
- `StreamingAiService`：HTTP 非 200、流式响应含 `error`、内容不完整、连接/读取异常都在 catch 中记录；`finish_reason` 为异常值时状态记 `FAILED`、`error_msg` 写「模型提前结束」。
- 用户主动停止（`STOPPED`）不算错误，`error_msg` 为 null，`reply` 保存已生成的部分内容加「（已停止生成）」后缀，与用户实际看到的一致。

### 3. 记录失败不影响调用（AC-08）

两层保护：

1. `AiRequestLogService.record` 内部 try/catch 吞掉所有 `RuntimeException`，只 `warn`。
2. `AiCallBilling.Call.record` 再包一层 try/catch，防止日志服务自身抛错。

`requestLogs == null` 时直接跳过，保证 `StreamingAiService` 中 `billing == null` 的测试 fallback（`new AiCallBilling(null, usage, null)`）继续可用。

### 4. 运行日志格式

`AiRequestLogService` 先输出运行日志、再落库，因此数据库写失败时运行日志仍然完整。单行输出，含元数据与 AI 响应前 200 字，**不含用户输入**：

```text
AI request kind=PRIVATE_CHAT userId=42 provider=GLM model=glm-5.3-flash status=COMPLETED tokens=702 durationMs=2413 reply=你好，我是可乐，有什么可以帮到你？
```

成功（`COMPLETED`）用 `INFO`，失败/超时/停止用 `WARN`。字段固定为 kind、userId、provider、model、status、tokens、durationMs、reply。

`reply` 由 `AiRequestLogService.logReply` 生成（`LOG_REPLY_MAX = 200`）：

- `null` 或纯空白输出 `—`（失败、未返回内容时常见）；
- `\r\n` / `\r` / `\n` 转义为字面 `\n`，保证日志单行、不破坏日志格式；
- 超过 200 字截断并追加 `…(共N字)`，`N` 为原始响应字数；截断点若落在代理对中间会回退一位，避免半个 emoji。
- 该字段只影响运行日志，落库的 `reply` 仍是完整内容按 4000 字截断。

> 口径变更：需求原文为「运行日志不含对话文本」，2026-12-08 按项目负责人要求改为输出响应前 200 字，需求 §1/§2/§4.2/AC-05 与 §8 第 4 条已同步。

### 5. 截断

三段文本（`system_prompt` / `request_input` / `reply`）各按**字符**截断到 4000，超出部分直接丢弃、不加后缀，因此 AC-04 中「截断 4000 字生效」可直接按 `length() == 4000` 断言。

截断实现会检查截断点前一个字符是否为高位代理（`Character.isHighSurrogate`），避免把 emoji 等代理对拆成半个字符产生乱码。

### 6. 后台查询

`GET /api/admin/ai/request-logs`（完整路径 `/api/admin/ai/request-logs`，`/api/admin/**` 由 `JwtAuthInterceptor` 要求 `role=ADMIN`）。

| 参数 | 类型 | 说明 |
| --- | --- | --- |
| `page` | int，默认 1 | 页码，小于 1 按 1 处理 |
| `size` | int，默认 20 | 每页条数，超过 50 按 50 处理 |
| `kind` | String | 必须是 `AiCreditRequests.Kind` 的枚举名 |
| `provider` | String | 提供商，精确匹配 |
| `status` | String | `COMPLETED` / `FAILED` / `TIMED_OUT` / `STOPPED` |
| `userId` | Long | 触发用户 |
| `from` / `to` | `YYYY-MM-DD` | 按北京时间闭区间；`to` 取次日 0 点前 |

返回 `Result<Page>`，`Page{items,total,page,size}`；`items` 按 `id` 倒序，**每行已含三段全文**（单页最多 50 行），前端点开详情直接用行数据，不再单独请求详情接口。`createTime` 已格式化为 `yyyy-MM-dd HH:mm:ss`（北京时间）字符串。

非法参数（kind/status 不在枚举内、日期格式错误、开始晚于结束、`userId <= 0`）返回 400。

### 7. 清理

`AiRequestLogCleanup` 每日 `03:40`（`Asia/Shanghai`）删除 `create_time < now-30d` 的记录，删除条数 > 0 时输出 INFO；任务异常只 `warn`，不影响其他定时任务。

## 二、数据变更

Flyway `V19__ai_request_log.sql` 新建 `ai_request_log`（`InnoDB` / `utf8mb4`）：

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `id` | BIGINT PK AUTO | |
| `create_time` | DATETIME(6) | 记录时间，北京时间 |
| `user_id` | BIGINT | 触发用户 |
| `kind` | VARCHAR(32) | 调用类型枚举名 |
| `input_scope` | VARCHAR(255) | 调用方 scope（如 `robot:group:id`） |
| `source_message_id` | BIGINT NULL | 触发消息 ID |
| `ai_config_id` | BIGINT NULL | 使用的模型配置 |
| `provider` / `model` | VARCHAR(32) / VARCHAR(128) | 实际发送的提供商与模型名 |
| `status` | VARCHAR(16) | `COMPLETED` / `FAILED` / `TIMED_OUT` / `STOPPED` |
| `error_msg` | VARCHAR(255) NULL | 失败原因摘要 |
| `duration_ms` | BIGINT | 从 `start` 到 `finish` 的耗时 |
| `total_tokens` | BIGINT | 模型返回的 `usage.total_tokens`，流式取最后出现的值 |
| `history_size` | INT | 随请求携带的历史条数 |
| `system_prompt` / `request_input` / `reply` | TEXT NULL | 三段文本，各截断 4000 字符 |

索引：`ix_ai_request_log_time(create_time)`、`ix_ai_request_log_user(user_id)`、`ix_ai_request_log_kind(kind)`。

## 三、改动文件清单

| 层级 | 文件 | 改动说明 |
| --- | --- | --- |
| 迁移 | `backend/src/main/resources/db/migration/V19__ai_request_log.sql` | 新建日志表与三个索引 |
| 后端服务 | `backend/src/main/java/com/wujie/im/service/ai/AiRequestLogService.java`（新） | 截断、落库、运行日志、分页查询、按天清理 |
| 后端任务 | `backend/src/main/java/com/wujie/im/service/ai/AiRequestLogCleanup.java`（新） | 每日 03:40 清理 30 天前记录 |
| 后端服务 | `backend/src/main/java/com/wujie/im/service/ai/AiCallBilling.java` | `start` 增加 `RequestSpec`、`finish` 增加 `error`；`finish` 内落库并输出运行日志 |
| 后端服务 | `backend/src/main/java/com/wujie/im/service/ai/AiService.java` | 传入 `RequestSpec.of(config, history)`；失败路径记录错误摘要 |
| 后端服务 | `backend/src/main/java/com/wujie/im/service/ai/StreamingAiService.java` | 同上；fallback 改为 `new AiCallBilling(null, usage, null)` |
| 后端接口 | `backend/src/main/java/com/wujie/im/controller/AdminController.java` | 新增 `GET /ai/request-logs` |
| 后端单测 | `backend/src/test/java/com/wujie/im/service/ai/AiRequestLogTest.java`（新） | 12 项：截断边界、代理对、运行日志响应转义与截断、字段完整性、DB 异常吞掉、参数校验、成功/超时/停止落库、日志服务缺失与抛错 |
| 后端单测 | `backend/src/test/java/com/wujie/im/migration/MigrationTest.java` | 迁移数 6 → 7，并断言 `ai_request_log` 为空表 |
| 前端 | `frontend/src/components/AdminAiRequestLogs.vue`（新） | 筛选 + 表格 + 分页 + 详情弹窗 |
| 前端 | `frontend/src/api/admin.ts` | 新增 `aiRequestLogs` 与 `AiRequestLogRow` 类型 |
| 前端 | `frontend/src/router/adminSections.ts`、`frontend/src/router/index.ts`、`frontend/src/views/AdminDashboard.vue` | 「机器人与 AI」区块新增「AI 请求日志」tab，路由 `/admin/ai-logs` |

未改动：计费（`ai_credit_request` / `CreditLedger`）、用量统计（`AiUsageService` Redis 报表）、各 Provider 实现、普通用户侧接口。

## 四、与需求文档的差异

1. **`REGENERATE` 也计入日志**：`Kind.REGENERATE`（`RobotController` 重新生成）同样经过 `AiCallBilling`，日志 `kind` 记为 `REGENERATE`，前端筛选下拉也列出该项。需求 §3 的 kind 列表未包含它，但收口后必然出现，故显式支持而不是改写成 `PRIVATE_CHAT`。
2. **截断不加 `…` 后缀**：需求允许可选，这里选择不加，便于按 4000 字断言。
3. **不提供独立详情接口**：列表行直接带三段全文（单页上限 50 条），前端弹窗用行数据渲染，减少一次请求。
4. **`createTime` 以字符串返回**：避免前端处理时区，统一北京时间。
5. **`input_scope` 与 `error_msg` 落库前截断**（255 字）：`CONFIG_TEST` 的 scope 含模型地址，可能偏长。

## 五、待测版本与自测结果

- **基准版本**：`main` `417f98e`（本轮为工作区未提交改动，工作区同时存在其他任务的并行改动 `MessageService` / `MessageBubble`，提交时需按文件拆分）
- **自测环境**：macOS arm64，OpenJDK 17.0.19（Maven 默认 JDK 26 无法运行 Lombok 注解处理，需显式指定 `JAVA_HOME`），Node/Vite

| 检查项 | 命令 | 结果 |
| --- | --- | --- |
| 后端新增单测 | `export JAVA_HOME=$(/usr/libexec/java_home -v 17) && cd backend && mvn test -Dtest=AiRequestLogTest` | 12/12 通过 |
| 后端全量单测 | `export JAVA_HOME=$(/usr/libexec/java_home -v 17) && cd backend && mvn test` | 129 项：119 通过，10 项既有需独立 MySQL 环境变量的专项跳过，0 失败 |
| 前端单测 | `cd frontend && npm test` | 139/139 通过 |
| 前端构建 | `cd frontend && npm run build` | 通过（仅既有 chunk 体积告警） |

### 验收项自测对照

| 验收项 | 状态 | 说明 |
| --- | --- | --- |
| AC-01 私聊流式落库 | 代码完成，待联调实测 | 单测覆盖 `RequestSpec` 透传与 `COMPLETED` 落库；真实一次私聊回复需 MySQL + 模型环境验证 |
| AC-02 群聊/频道 kind 正确 | 代码完成，待联调实测 | kind 直接取 `Context.kind()`，与计费同源 |
| AC-03 CONFIG_TEST / SUMMARY | 代码完成，待联调实测 | 两条链路均走 `AiService.chatForUser`，自动覆盖 |
| AC-04 系统提示词为人设注入后 + 截断 | 单测覆盖截断；注入部分待联调实测 | `RequestSpec.of` 取的是 `withPersonaContext` 包装后的 `AiConfig` |
| AC-05 失败状态、error_msg、WARN 且响应前 200 字 | 单测覆盖状态/错误摘要与 `logReply`（转义、截断、空值）；真实失败场景待实测 | 运行日志字段为 kind/userId/provider/model/status/tokens/durationMs/reply，不含用户输入 |
| AC-06 停止生成 STOPPED | 单测覆盖 `STOPPED` 落库；真实停止操作待实测 | |
| AC-07 后台筛选、分页、详情 | 代码完成，待联调实测 | 参数校验单测覆盖；页面需真实数据验证 |
| AC-08 日志记录失败不影响回复 | 单测覆盖（DB 异常、日志服务抛错两条路径） | |
| AC-09 30 天清理 | 代码完成，待实测 | 可临时改 `RETENTION_DAYS` 或直接造 31 天前数据验证 |
| AC-10 `mvn test` / `npm run build` | 通过 | 见上表 |

## 六、需重点回归的场景与未测范围

- **重点回归**：
  1. 私聊流式完整回复、中途停止、模型报错三条路径的 `status` 与 `reply` 是否符合预期。
  2. `billing == null` fallback：`StreamingAiTest` 已回归通过，若后续再改 `AiCallBilling` 构造参数需同步该 fallback。
  3. 计费与用量统计未受影响：`ai_credit_request` 状态流转、`/admin/ai-usage` 报表数值与改动前一致。
  4. 群聊小结（`SUMMARY`）与配置测试（`CONFIG_TEST`）在日志中的 `system_prompt` 是否符合各自预期（小结为固定模板提示词，配置测试为表单内容）。
- **未测范围**：
  - 本轮未连接 MySQL（本地 3306 未启动）与真实模型供应商，`ai_request_log` 的实际写入、索引、分页查询、定时清理均未在真实库上执行；`MigrationTest` 因缺少 `WUJIE_TEST_MYSQL_URL` 被跳过。
  - 前端页面未在浏览器中人工点验（仅通过 `npm run build` 与既有单测）。
