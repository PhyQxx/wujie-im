# 测试总览

本目录收录各功能的验证报告与测试资产索引。需求见 [`../需求/`](../需求/)，实现规格见 [`../开发/`](../开发/)。

## 1. 测试资产索引

### 前端单测（`frontend/src/**/__tests__/`）

| 文件 | 覆盖内容 |
| --- | --- |
| `utils/tabTitle.test.ts` | 标签页标题格式化：0、正常数、99/100 边界、undefined |
| `stores/notification.unread.test.ts` | 通知未读全量口径、接口失败时降级到本页计数 |
| `utils/readReceipts.test.ts` | `splitReceiptMembers` 按水位拆分已读/未读、排除发送者 |
| `stores/message.readReceipts.test.ts` | 群聊回执状态加载、`message_read` 事件提升水位、切换会话清空 |
| `stores/channel.notification.test.ts` | 频道广播的桌面提示和提示音：只初始化频道 store 的监听时按静音、发送人和全局偏好决定是否提示 |
| `utils/messageTime.test.ts` | 消息时间显示格式 |
| `utils/safeHtml.test.ts` | 富文本安全渲染 |
| `utils/crypto.test.ts` | 消息加解密 |
| `utils/request.test.ts` | 请求层鉴权与登出 |
| `utils/refresh.test.ts` | 令牌刷新 |
| `utils/conversationPreferences.test.ts` | 会话偏好持久化 |
| `utils/savedMessages.test.ts` | 收藏待办 |
| `types/types.test.ts` | 类型断言 |

### 后端单测（`backend/src/test/java/com/wujie/im/`）

| 文件 | 覆盖内容 |
| --- | --- |
| `MessageReadReceiptsTest` | 群聊回执：会话不存在、越权、非成员、非群聊、正常返回 |
| `MessageReadEventTest` / `MessageRecalledEventTest` / `MessageSentEventTest` | WebSocket 事件分发 |
| `MessageBoundaryTest` | 消息边界条件 |
| `MessageIdempotencyTest` | 消息幂等 |
| `MessageCryptoFilterTest` | 加解密过滤器 |
| `ConversationAccessTest` | 会话可见性与权限 |
| `GroupIdentityTest` / `GroupRoleTest` | 群成员身份与角色 |
| `RobotAccessTest` | 机器人访问控制 |
| `AiKeyTest` / `AiUsageTest` / `AiResponseParserTest` / `StreamingAiTest` | AI 配置、用量、解析、流式 |
| `GrowthTransactionsTest` | 邀请与额度流水 |
| `MigrationTest` | 数据库迁移与回填 |
| `ChannelMySqlTest` | 频道时间窗口和待处理队列：库会话时区与应用时区不一致时的运营数据、小结、申请与频道时间戳，以及队列过滤和逻辑删除 |
| `SsoAuthControllerTest` / `JwtUtilTest` | 统一登录与令牌 |
| `SensitiveWordFilterTest` / `AesUtilTest` / `ResultTest` / `BusinessExceptionTest` | 基础组件 |

> `GrowthTransactionsTest`、`MigrationTest`、`ChannelMySqlTest` 需要可丢弃的 MySQL，未设置对应环境变量时跳过：`WUJIE_GROWTH_TEST_MYSQL_URL`（库 `wujie_growth_test`）、`WUJIE_TEST_MYSQL_URL`（库 `wujie_verify`）、`WUJIE_CHANNEL_TEST_MYSQL_URL`（库 `wujie_channel_test`），均须指向 `127.0.0.1`，密码取 `WUJIE_TEST_MYSQL_PASSWORD`。

### E2E（`frontend/e2e/`）

| 文件 | 覆盖场景 |
| --- | --- |
| `group-read-receipts.e2e.ts` | 回执文案、悬浮名单、对方消息不显示回执 |
| `desktop.e2e.ts` | 桌面搜索、定位、上传、转发、提醒 |
| `features.e2e.ts` | 综合功能回归 |
| `message-actions.e2e.ts` | 消息撤回、转发、引用等操作 |
| `conversation-visibility.e2e.ts` | 会话可见性 |
| `announcement-inbox.e2e.ts` | 公告与通知收件箱 |
| `stickers.e2e.ts` | 表情商城与贴纸发送 |
| `search-availability.e2e.ts` | 搜索可用性与权限 |
| `avatars.e2e.ts` | 用户、群和频道更换头像（开关 `WUJIE_RUN_ISOLATED_AVATAR_TESTS`） |
| `channel-invite-signup.e2e.ts` | 频道邀请落地、建号重试、账号补全、失效邀请（开关 `WUJIE_RUN_ISOLATED_CHANNEL_SIGNUP_TESTS`） |
| `channel-admin.e2e.ts` | 平台频道处置与通知收件箱实时更新（开关 `WUJIE_RUN_ISOLATED_CHANNEL_ADMIN_TESTS`） |
| `channel-evolution.e2e.ts` | 频道二期：搜索定位、订阅偏好、广场分类、申请与审批、可控邀请、举报、广播计划、关联讨论、运营数据、讨论小结；含管理端待处理队列、申请时间同源和直接打开频道页时的广播提示（开关 `WUJIE_RUN_ISOLATED_CHANNEL_EVOLUTION_TESTS`，小结另需 `WUJIE_CHANNEL_SUMMARY_MOCK_ENABLED=1`） |

> 带开关的套件只对隔离后端运行，前端地址由 `WUJIE_E2E_FRONTEND_URL` 指定。`desktop`、`features` 需 `WUJIE_RUN_ISOLATED_HTTP_TESTS=1` 且前端起在 3001，其中访问 `/admin/ai` 的用例要求账号 `ui_verifier` 是平台管理员。频道二期套件另需隔离库里有平台管理员 `channel_admin_verify` 和一条指向桩模型的 `ai_config`；整套注册的账号数超过每分钟 10 次的限流，需分批执行或清理隔离 Redis 中的限流键。详见[频道验证报告 §13.2](频道验证报告.md#132-自动化与回归结果)。

### 验证脚本（`backend/scripts/`）

| 文件 | 用途 |
| --- | --- |
| `verify_message_sql.py` | 群聊回执 SQL：成员过滤、资料去重、缺省水位、昵称兜底 |
| `verify_desktop.mjs` | 桌面功能接口验收 |
| `verify_http.py` | HTTP 契约检查 |
| `verify_channel.py` | 频道接口冒烟：创建/权限/审批/邀请/双流未读与已读/Reactions/编辑/撤回/清史/生命周期（需 `WUJIE_RUN_ISOLATED_CHANNEL_TESTS=1`） |
| `verify_channel_admin.py` | 频道后台处置冒烟：后台投影、权限、并发重放、生命周期、处置通知、撤回后的历史与附件（需 `WUJIE_RUN_ISOLATED_CHANNEL_ADMIN_TESTS=1`，隔离库需平台管理员 `channel_admin_verify`） |

## 2. 各功能测试说明

### 标签页未读数量

详见[验证报告](标签页未读数量验证报告.md)。单测覆盖格式化边界；接线逻辑用真实 pinia 复刻 8 场景验证；`visibilitychange` / `online` 补偿为浏览器行为，需人工验证。

### 群聊已读回执

- 后端：`MessageReadReceiptsTest` 覆盖五类分支。
- 前端：`readReceipts.test.ts` 验纯函数拆分；`message.readReceipts.test.ts` 验 store 状态流转。
- E2E：`group-read-receipts.e2e.ts`。
- SQL：`verify_message_sql.py` 单条聚合避免 N+1，验证成员范围与昵称兜底顺序。

### 桌面通信功能

按[实现规格](../开发/桌面通信实现规格.md)「交付验证」执行：

- 隔离 MySQL 8.4 + Redis 验证 V2→V3 迁移、重复迁移、旧附件回填；后端 69 项测试通过。
- 隔离多账号接口验收：会话权限、附件上传下载、回放幂等、离群与撤回、合并转发、提及收件箱、定时提醒、AI 引用校验。
- 性能：本机 10 万条可见消息，中文关键词 5 并发 50 次首屏，预热后 P95 432 ms。
- Chrome 端到端 6 项：桌面与 480px 视口、键盘定位、中文输入法、双会话切换、失败重试、合并转发、同账号跨端接收。

### 邀请注册与 AI 额度

- 流水可追溯：额度变更均落流水，管理员反向调整需带原因且原记录保留。
- 周期边界按 `Asia/Shanghai` 计算，需覆盖日切与周切。
- 重复提交签到/领取应返回原到账结果，不重复发放。

### 表情商城与创作审核

- 商城列表只返回已发布套装；下架后历史消息依规则显示。
- 投稿状态流转：签收 → 审核 → 通过 → 发布 → 下架/停用，各节点发站内通知。
- 权限：非管理员不可进审核台；作者只能编辑自己的草稿。

### 频道

- 后端单测：`ChannelServiceTest`（权限矩阵、加入路径、待处理队列只列 `PENDING`）、`ChannelStreamTest`（双流未读/推送）、`ChannelRobotTriggerTest`（机器人 @ 触发）、`ChannelMySqlTest`（可选 MySQL：时区不一致下的时间窗口、时间戳与待处理队列）。
- 接口冒烟：`verify_channel.py`；回归复用 `verify_http.py`（隔离环境：临时 MySQL/Redis + 19083 一次性后端，需显式 opt-in 环境变量）。
- 后台处置冒烟：`verify_channel_admin.py`（隔离环境，需显式 opt-in 环境变量）。
- 验收报告：[频道验证报告](频道验证报告.md)（一期生产版本 `5cbd6a3`，复验与上线记录见第 10 节；二期独立验收见第 13 节，待测 `14d9257`，缺陷 BUG-7~9 已在 `eb3dfa5` 修复，见[实现规格第十一节](../开发/频道实现规格.md#十一二期独立验收缺陷修复2026-12-06)，待独立复测）。

## 3. 迁移与框架
`vue-tsc` 1.8.27 与当前 TypeScript 版本不兼容（启动即崩），项目未用它做类型门禁，仅以 `vite build` 作为编译校验。桌面功能一轮的对照基线记录：项目存在 22 项既有类型诊断，本轮未新增。
