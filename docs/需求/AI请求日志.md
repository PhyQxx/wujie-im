# AI 请求日志

> 状态：需求设计（待评审确认）
> 日期：2026-12-08

## 1. 背景与目标

当前 AI 调用链路（机器人私聊/群聊/频道、配置测试、群聊小结）散落在 `AiService`、`StreamingAiService`、各 Provider 实现中，日志只有零散的 `log.error`，无法统一回答"哪次调用、用了哪个模型、发了什么 prompt、结果如何"。

本功能为每次 AI 调用建立统一的请求日志：

1. **落库**：每次 AI 请求写入 `ai_request_log` 表，保留实际发送的提示词与回复内容（截断）。
2. **后台可查**：管理后台新增「AI 请求日志」页面，支持筛选、分页、查看详情全文。
3. **运行日志**：每次请求结束时输出一行结构化日志（成功 INFO / 失败 WARN），含元数据与 AI 响应前 200 字，不含用户输入。

## 2. 范围与边界

### 覆盖的调用链

所有经过 `AiCallBilling.start/finish` 的 AI 调用，统一收口自动覆盖：

- 机器人私聊回复（`StreamingAiService` 流式）
- 机器人群聊回复（`AiService` 非流式）
- 机器人频道讨论区回复（`AiService` 非流式）
- 模型配置测试（`Kind.CONFIG_TEST`）
- 群聊小结（`Kind.SUMMARY`，`DesktopSummaryService`）

### 不在范围内

- 不改变现有计费（`ai_credit_request`）与用量统计（`AiUsageService` Redis 报表）逻辑。
- 日志记录失败不影响 AI 调用本身（记录异常吞掉并 warn，不向上抛）。
- 不为普通用户侧提供日志查看入口，仅管理后台。
- 运行日志不输出用户输入；AI 响应只输出前 200 字（换行转义、超长标注总字数），完整文本只落库。见 §8 第 4 条口径调整。

### 隐私说明（需项目负责人确认）

管理员可通过后台查看用户与机器人的对话内容，含人设注入后的完整系统提示词。该能力仅限管理后台，请确认符合预期。

## 3. 数据设计

### 新表 `ai_request_log`（Flyway V19）

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| id | BIGINT PK AUTO | |
| create_time | DATETIME | 记录时间 |
| user_id | BIGINT | 触发用户 |
| kind | VARCHAR | PRIVATE_CHAT / GROUP_CHAT / CHANNEL_DISCUSSION / CONFIG_TEST / SUMMARY |
| input_scope | VARCHAR | 调用方 scope（如 robot:group:id） |
| source_message_id | BIGINT NULL | 触发消息 ID（异步事件链路才有） |
| ai_config_id | BIGINT NULL | 使用的模型配置 |
| provider | VARCHAR | MINIMAX / GLM / DEEPSEEK / CUSTOM |
| model | VARCHAR | 模型名 |
| status | VARCHAR | COMPLETED / FAILED / TIMED_OUT / STOPPED |
| error_msg | VARCHAR NULL | 失败原因摘要 |
| duration_ms | BIGINT | 耗时 |
| total_tokens | BIGINT | 模型返回的 usage.total_tokens |
| history_size | INT | 随请求携带的历史消息条数 |
| system_prompt | TEXT | 实际发送的系统提示词（人设注入后），截断 4000 字 |
| request_input | TEXT | 用户输入，截断 4000 字 |
| reply | TEXT | 模型回复，截断 4000 字 |

索引：`create_time`、`user_id`、`kind`。

### 截断规则

三段文本（system_prompt / request_input / reply）各按字符截断到 4000，超长部分丢弃，不做标记后缀（实现时可选加 `…` 标记）。

### 清理

参照现有 `@Scheduled` 定时任务模式（如 `GrowthReconciliation`），每天执行一次，删除 30 天前的记录。

## 4. 后端改造

1. **`AiCallBilling` 收口**：
   - `start(user, context, input)` 增加参数：config 摘要（configId/provider/model/systemPrompt）与 historySize，由调用方传入（`AiService.chatForUser`、`StreamingAiService.chat` 手里均有）。
   - `finish(state, reply, tokens)` 增加可选错误信息参数，在 catch 路径传入。
   - `Call.finish` 时调用 `AiRequestLogService` 落库；记录失败仅 warn，不影响调用链。
   - 注意 `StreamingAiService` 中 `billing == null` 的测试 fallback 路径需保持可用。
2. **`AiRequestLogService`**（新）：负责落库 + 运行日志输出。
   - 运行日志格式（单行）：kind、userId、provider、model、status、tokens、durationMs、reply；成功 `INFO`，失败/超时/停止 `WARN`。
   - `reply` 取 AI 响应前 200 字，`\r\n`/`\n`/`\r` 转义为字面 `\n` 保持单行，超出时追加 `…(共N字)`；响应为空时输出 `—`。用户输入不输出。
3. **查询接口**：`AdminController` 新增 `GET /admin/ai/request-logs`，分页；筛选条件：kind、provider、status、userId、时间段。
4. **定时清理**：新任务类，每日删除 30 天前记录。

## 5. 前端改造

- 新组件 `AdminAiRequestLogs.vue`（参照 `AdminAudit.vue` 的列表模式）：表格 + 筛选 + 分页；行可展开或弹窗查看 system_prompt / 输入 / 回复全文。
- 挂载到 `AdminDashboard.vue` 的「机器人与 AI」区块，`adminSections.ts` 增加菜单项。

## 6. 验收项

- **AC-01** 机器人私聊（流式）一次完整回复后，`ai_request_log` 新增一条记录，kind=PRIVATE_CHAT，provider/model/configId 与所用配置一致，status=COMPLETED，reply 与实际回复一致（未超 4000 字时），total_tokens、duration_ms 有值。
- **AC-02** 机器人群聊、频道讨论区回复各产生一条日志，kind 分别正确。
- **AC-03** 模型配置测试按钮产生 kind=CONFIG_TEST 日志；群聊小结产生 kind=SUMMARY 日志。
- **AC-04** system_prompt 为人设注入后的完整提示词（非配置原文），截断 4000 字生效；request_input、reply 同样截断。
- **AC-05** 人为配置错误地址触发失败，日志 status=FAILED（或 TIMED_OUT），error_msg 有值，运行日志出现 WARN 行并带 AI 响应前 200 字；运行日志中不含用户输入。
- **AC-06** 流式回复中途点「停止生成」，产生 status=STOPPED 日志。
- **AC-07** 后台「AI 请求日志」页面可按 kind/provider/status/用户/时间段筛选并分页，点开详情可见三段全文。
- **AC-08** 日志记录失败（可模拟数据库异常）不影响 AI 正常回复。
- **AC-09** 日志表超过 30 天的记录被定时任务清理。
- **AC-10** `mvn test` 全量通过；前端 `npm run build` 通过。

## 7. 测试设计要点

- 单测：截断逻辑边界（恰好 4000、4001）、记录字段完整性、失败路径错误传递、`billing == null` fallback 路径。
- 回归：`RobotPersonaContextTest` 等受 start/finish 签名变更影响的测试。

## 8. 待确认问题

1. 管理员可见用户对话内容的隐私口径是否符合预期（见 §2）。
2. 保留期 30 天是否合适（可调整）。
3. 截断长度 4000 字是否合适（可调整）。
4. **已确认（2026-12-08）**：运行日志增加 AI 响应前 200 字（`reply` 字段），用户输入仍不进运行日志；§1、§2、§4.2 与 AC-05 已按此口径更新。
