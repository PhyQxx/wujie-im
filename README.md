# wujie-im

無界即时通讯系统 — 融合飞书、Discord、Slack 风格的 PC Web 即时通讯平台

## 技术栈

| 层级 | 技术选型 |
|------|----------|
| 前端 | Vue 3.4 + Vite 5 + TypeScript + Element Plus + Pinia |
| 后端 | SpringBoot 3.2.0 + MyBatis-Plus 3.5 |
| 数据库 | MySQL + Redis (Redisson) |
| 文件存储 | Minio / FTP |
| 实时通信 | WebSocket |
| 认证授权 | JWT (Access Token 15分钟 + Refresh Token 7天) |
| 安全加密 | AES-256-CBC 接口级加解密 |
| AI 集成 | MiniMax / GLM / DeepSeek (策略模式) |

## 功能特性

### 用户系统
- 用户注册与登录（支持 JWT 双 Token 认证机制）
- 好友管理（添加、删除、好友列表）

### 即时通讯
- 实时 WebSocket 消息收发
- 消息撤回与已读状态
- 单聊与群聊支持
- **消息安全**：核心接口数据采用 AES-256-CBC 加密传输

### 群聊功能
- 创建群聊、群成员管理
- 群聊消息实时推送
- 群聊已读回执：自己发送的消息显示已读人数，悬浮查看已读/未读成员，成员已读后实时更新

### 未读提醒
- 浏览器标签页标题实时显示未读总数，形如 `(3) 無界 IM`，超过 99 显示 `99+`

### AI 机器人
- 支持配置 MiniMax、GLM、DeepSeek 三种 AI 服务
- 策略模式实现多 AI 切换
- 与 AI 机器人对话

### 文件管理
- 支持图片与文件上传
- 集成 Minio 对象存储
- 支持可选的 FTP 存储方案

### 管理员后台
- 用户管理
- 系统监控

### 系统安全与优化
- **API 限流**：基于 Redisson 的分布式限流保护
- **敏感词过滤**：内置敏感词识别（待深入集成）
- 实时通知推送与状态管理

## 环境要求

- Node.js 18+
- JDK 17（推荐使用项目目标版本）
- MySQL 8.0+
- Redis 6.0+
- Minio (可选，用于文件存储)

## 快速开始

### 前端启动

```bash
cd frontend
npm install          # 安装依赖
npm run dev          # 启动开发服务器 (http://localhost:3000)
npm run test         # 运行单元测试
npm run build        # 生产环境构建
npm run preview      # 预览生产构建
```

### 后端启动

```bash
cd backend
# macOS：显式指定 JDK，避免 Homebrew Maven 使用另一套 Java
export JAVA_HOME=$(/usr/libexec/java_home -v 17)
mvn -version         # 确认 Java version 为 17
mvn clean package    # 构建 JAR 包
mvn test             # 运行单元测试
mvn spring-boot:run  # 直接运行
```

### 配置说明

**前端配置** (`frontend/vite.config.ts`):
- 开发代理: `/api` → `localhost:19082`
- WebSocket 代理: `/ws` → `ws://localhost:19082`

**后端配置** (`backend/src/main/resources/application.yml`):
- 服务端口: `19082`
- MySQL: `127.0.0.1:3306`
- Redis: `127.0.0.1:6379`

注册成功后会直接进入会话首页。邮箱密码重置入口位于「设置 → 账号安全」和登录页。登录页需要输入注册时的用户名和账号邮箱，设置页会自动使用当前账号邮箱。

SMTP 由管理员在「系统管理 → 系统配置 → SMTP 邮件」配置。可先测试连接，保存后立即生效。配置通过 `JWT_SECRET` 派生的密钥加密保存至 Redis。生产环境应启用 Redis 持久化。轮换 `JWT_SECRET` 后，需要清除旧配置并重新录入。

清除配置后暂停发送验证码邮件，重新配置 SMTP 后恢复。验证码在 Redis 中保留 10 分钟，每个邮箱每分钟可发送一次。

## 项目结构

```
wujie-im/
├── frontend/src/
│   ├── views/          # 页面组件 (Login、Register、Main、Contacts、MyRobots、Settings、AdminDashboard、RobotConfig、GroupDetail)
│   ├── components/     # 可复用 UI 组件 (ChatWindow、Sidebar、ConversationList、MessageBubble 等)
│   ├── stores/         # Pinia 状态管理 (user、friend、conversation、message、group、notification、robot)
│   ├── api/            # API 模块 (auth、user、friend、message、group、robot、notification、admin)
│   ├── router/         # Vue Router 路由配置 (含登录守卫)
│   ├── types/          # TypeScript 类型定义
│   └── utils/          # 工具函数 (WebSocket、Axios 请求封装、Crypto 加密)
│
├── backend/src/main/java/com/wujie/im/
│   ├── controller/     # REST 接口控制器 (Auth、User、Friend、Message、Group、Robot、Notification、Admin)
│   ├── service/        # 业务逻辑层 (含 ai/ 子包实现 AI 集成)
│   ├── mapper/         # MyBatis-Plus 数据访问层
│   ├── entity/         # 数据库实体类
│   ├── dto/           # 数据传输对象
│   ├── websocket/      # WebSocket 处理器 (WsHandler)
│   ├── config/        # Spring 配置类 (WebSocket、CORS、Redis、MyBatis-Plus)
│   ├── common/         # 公共工具类 (JwtUtil 等)
│   └── enums/          # 枚举类型定义
```

## 核心设计

### WebSocket 通信协议

JSON 格式消息，通过 `type` 字段区分消息类型：

| type | 说明 |
|------|------|
| `auth` | 心跳认证 |
| `heartbeat` | 心跳保活 |
| `send_message` | 发送消息 |
| `read_message` | 标记已读 |
| `recall_message` | 撤回消息 |

### JWT 双 Token 认证

- Access Token：有效期 15 分钟，用于 API 接口访问
- Refresh Token：有效期 7 天，用于刷新 Access Token
- 前端存储于 localStorage

### AI 集成策略模式

```
AiService (接口)
├── MiniMaxService  (MiniMax AI 实现)
├── GlmService      (GLM AI 实现)
└── DeepSeekService (DeepSeek AI 实现)
```

## 许可证

MIT

## 数据库版本迁移

迁移文件位于 `backend/src/main/resources/db/migration`，Java 增量迁移位于 `backend/src/main/java/db/migration`。新增 V1 初始化当前实体对应的表，V2 补齐 SSO 字段与查询索引。已有表不重建，重复迁移由 Flyway 历史表管理；禁止 clean。

- 新数据库：设置 `DB_MIGRATIONS_ENABLED=true` 后启动。
- 已有数据库首次接入：先备份并确认 MYSQL_URL，再设置 `DB_MIGRATIONS_ENABLED=true`、`DB_BASELINE_ON_MIGRATE=true`。基线版本为 0，执行非破坏性建表与增量迁移；成功后关闭 baseline-on-migrate。
- 默认不开启迁移，避免更新代码后直接更改未核对的业务库。不要修改已执行的迁移文件，后续变更新增版本。
- 上线会话关闭与删除功能前，使用 Flyway 将目标数据库迁移到 V4。
- 频道后台管理要求目标库已应用 V9。已有 Flyway 历史且停在 V8 的数据库，确认连接地址并完成备份后，可为一次启动显式传入 `--spring.flyway.enabled=true --spring.flyway.target=9`。IDE 中把这两个参数填到程序参数，部署前核对启动日志中的 V9 成功记录。使用独立的迁移流程时，先应用 V9 再启动新版后端。
- 已有数据若存在重复 SSO 标识，唯一索引会拒绝创建，需要先人工核对重复数据，不会自动删除或合并账号。

隔离 SQL 验证：`python3 backend/scripts/verify_message_sql.py`，需要 Docker 与 MySQL 8 镜像。迁移集成测试通过 `WUJIE_TEST_MYSQL_URL` 指向本机临时 `wujie_verify` 数据库启用；测试会改动这个临时库，不可指向业务库。

## 新增功能的存储与范围

会话置顶、免打扰、文字草稿、收藏和待办按账号保存在 Redis，同一账号可跨设备使用。已有浏览器数据会在首次同步时导入，每项以服务器已有值为准。离线变更暂存于当前浏览器，连接恢复后重试。同一字段在多个设备上编辑时，以服务器最后收到的变更为准。草稿最多 32,000 个 UTF-16 字符单位。同步范围为文字，附件保留在当前输入框。

通知与隐私偏好也保存在 Redis，管理接口操作日志保留最近 1000 条。生产环境应启用 Redis 持久化与备份。

AI 私聊支持 SSE 流式显示和停止生成。启用邀请与 AI 余额功能后，注册、签到、任务与邀请奖励进入同一个 MySQL 余额，AI 请求按次扣减。Redis 继续保存每天的用量指标。功能关闭时继续使用部署中的每日上限设置，默认 200 次。群聊使用完整回复。

### 邀请注册、任务与 AI 余额

产品规则、数据和接口见 [详细设计](docs/需求/邀请注册与AI额度.md)。用户在「设置 → AI 额度」签到和领取任务奖励，在「设置 → 邀请好友」获取注册链接。后台通过「用户与群组 → 注册与邀请」查归因，通过「机器人与 AI → AI 用量与额度」查流水、调整额度、配置奖励及处理失败事件。

- 先应用 Flyway V6 及 V7，再统一切换所有实例。 `GROWTH_ENABLED` 默认随 `DB_MIGRATIONS_ENABLED` 启用，也可显式指定。V7 检查普通账号的活跃用户名唯一性。已有重名时核对迁移错误给出的账号和排序规则，再处理重名。
- `GROWTH_FRONTEND_URI` 设置为用户可访问的前端基址，默认沿用 `SSO_FRONTEND_URI`。反向代理需支持前端注册路由及现有 pnkx 回调路径，并覆盖来自外网的转发 IP 头。
- 邮箱验证码使用管理后台「系统配置」中的 SMTP 设置。验证通道只展示已配置项。
- 手机验证码使用 `GROWTH_SMS_URL` 指定部署方的 HTTPS 短信网关，并用 `GROWTH_SMS_TOKEN` 发送 Bearer Token。网关接收 JSON 字段 `phone`（E.164）、`code`（六位数字字符串）和 `purpose=INVITE_ACTIVATION`，接受发送时返回 2xx。短信模板及供应商由网关配置。
- 生产环境给 `GROWTH_VERIFICATION_KEY` 设置独立高熵密钥并备份。所有实例使用同一个稳定值，以便历史验证身份继续可去重。切换异常时保留余额账本，先停止相关入口的写入并排查，再恢复同一模式。
- 额度和邀请事务专项可用临时 `wujie_growth_test` 数据库运行 `GrowthTransactionsTest`。设置 `WUJIE_GROWTH_TEST_MYSQL_URL` 为临时库 JDBC 地址。

### 本地验收

日常检查：后端使用 JDK 17 执行 `mvn test`，前端执行 `npm test` 和 `npm run build`。开发进度和具体覆盖见 [TODO.md](TODO.md)。

HTTP/浏览器验收使用专用临时环境，不复用业务库：

1. 启动临时 MySQL 8 与 Redis，将数据库命名为 `wujie_verify`，仅绑定本机端口。
2. 后端设置 `MYSQL_URL` 指向该临时库、对应账号密码、`REDIS_PORT` 指向临时 Redis、`SERVER_PORT=19083`、测试用 `JWT_SECRET`、`DB_MIGRATIONS_ENABLED=true`，再执行 `mvn spring-boot:run`。
3. 项目根目录执行 `WUJIE_RUN_ISOLATED_HTTP_TESTS=1 python3 backend/scripts/verify_http.py`；脚本创建随机测试账号和消息。
4. 浏览器验收另需在这个临时库创建 `ui_verifier`，密码为 `IntegrationOnly!123`，将该账号 `role` 设置为 `ADMIN`。这是固定测试夹具，不要在业务环境创建。
5. 前端执行 `VITE_API_PROXY_TARGET=http://127.0.0.1:19083 npm run dev -- --port 3001 --strictPort`，另一个终端执行 `WUJIE_RUN_ISOLATED_HTTP_TESTS=1 npm run test:e2e`。需要本机 Chrome；测试使用独立浏览器上下文。
6. 结束后停止临时进程并删除临时数据库容器。测试报告位于 `frontend/test-results`，不提交测试数据。

数据库迁移专项：在独立临时库执行 `WUJIE_TEST_MYSQL_URL='jdbc:mysql://127.0.0.1:<端口>/wujie_verify?useSSL=false&allowPublicKeyRetrieval=true' JAVA_HOME=$(/usr/libexec/java_home -v 17) mvn -Dtest=MigrationTest test`。该测试模拟旧库，会删除测试库中的迁移历史及 SSO 字段，只能使用可丢弃的测试库。

Token 统计覆盖流式与非流式响应中返回的 `usage.total_tokens`；不返回 usage 的供应商显示为 0，不能据此推算完整账单。调用次数和额度覆盖两类请求。AI 私聊支持基于最近用户提问重新生成，生成结果作为新回复保留。


### pnkx 统一登录配置

“使用 pnkx 账号登录”通过 `/api/auth/sso/login` 发起 OIDC 授权。后端需要设置以下环境变量并重启：

- `SSO_ISSUER`：pnkx 身份服务的实际地址（生产环境不能使用默认 localhost）。
- `SSO_CLIENT_ID`：在 pnkx 注册的客户端 ID，默认 `wujie-im`。
- `SSO_CLIENT_SECRET`：pnkx 为该客户端签发的密钥，通过部署环境注入，不要提交到仓库。
- `SSO_FRONTEND_URI`：前端对外访问地址，例如 `http://im.pnkx.top:8`，末尾不要带 `/`。

在 pnkx 客户端中登记回调地址 `http://im.pnkx.top:8/api/auth/sso/callback`（协议、域名、端口需与实际部署一致）。反向代理应保留 `/api` 路径并正确传递外部 Host、协议和端口，以便后端生成一致的回调地址。

配置缺失时，登录入口会回到登录页并显示配置提示。旧版本会主动返回 404，因此 Whitelabel 404 不一定意味着路由不存在。若更新并配置后仍出现 404，请检查后端部署版本及反向代理路径。


## 桌面通信功能

[产品设计](docs/需求/桌面通信功能.md) 与 [开发规格和验收说明](docs/开发/桌面通信实现规格.md)。

先使用 Flyway 应用 V3，再启用桌面功能。开启 `DB_MIGRATIONS_ENABLED=true` 时默认启用，也可显式设置 `DESKTOP_FEATURES_ENABLED=true`。历史图片、文件和链接在后台按批回填。关闭功能开关可停止新提交入口与后台任务，已发送的受管附件仍可通过应用鉴权下载。

- `DESKTOP_ATTACHMENT_STORAGE` 指向应用私有的可写持久化目录。默认 `./data/private-attachments`。部署时把该目录纳入备份，避免由静态文件服务发布。多实例需挂载共享目录。
- `DESKTOP_ATTACHMENT_QUOTA_BYTES` 为每账号受管附件额度，默认 5 GiB。反向代理请求体上限应容纳 50 MB 文件和 multipart 开销。
- 可选的 `DESKTOP_SUMMARY_AI_CONFIG_ID` 指向管理员已配置的小结模型。配置后由每个群的群主开启。小结调用会计入现有用户 AI 额度，不自动将结果发送到群。

接口验收在隔离后端启动后执行 `WUJIE_RUN_ISOLATED_HTTP_TESTS=1 node backend/scripts/verify_desktop.mjs`。浏览器回归见前述隔离环境步骤。
