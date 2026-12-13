# 無界 IM 部署与验收

[English README](../README.md) · [简体中文 README](../README.zh-CN.md) · [功能手册](FEATURES.md)

## 本地开发

- **依赖**：JDK 17、Maven、Node.js 18+、MySQL 8、Redis。macOS 如果装了多个 JDK，可先运行 `export JAVA_HOME=$(/usr/libexec/java_home -v 17)`，再用 `mvn -version` 核对。
- **后端**：在 `backend/` 下使用 `mvn spring-boot:run`；打包用 `mvn clean package`。默认端口 19082，可用 Spring Boot 的 `SERVER_PORT` 覆盖。
- **前端**：在 `frontend/` 下运行 `npm ci` 与 `npm run dev`，默认使用端口 3000；可运行 `npm run build`、`npm run preview`。
- **代理**：`VITE_API_PROXY_TARGET` 指向后端基址，例如 `http://127.0.0.1:19082`。`/api` 转发 HTTP，`/ws` 转发 WebSocket；生产反向代理也应保留这两个入口并支持 WebSocket 升级。
- **配置**：以源码的[后端配置](../backend/src/main/resources/application.yml)与[前端代理](../frontend/vite.config.ts)为准。用部署环境注入账户及密钥，不提交配置副本、访问令牌或日志。

| 环境变量 | 用途 |
| :--- | :--- |
| `MYSQL_URL`、`MYSQL_USERNAME`、`MYSQL_PASSWORD` | MySQL JDBC 地址与数据库凭证 |
| `REDIS_HOST`、`REDIS_PORT` | Redis 连接 |
| `JWT_SECRET` | 登录令牌签名与部分配置密钥派生；生产使用独立高熵值 |
| `VITE_API_PROXY_TARGET` | 前端开发代理后端地址 |
| `DB_MIGRATIONS_ENABLED`、`DB_BASELINE_ON_MIGRATE` | 启动迁移及已有库首次基线；不要对未知库开启基线 |

## 数据库与回滚

Flyway 管理[SQL 迁移](../backend/src/main/resources/db/migration)和[Java 迁移](../backend/src/main/java/db/migration)。新环境先创建一个空 MySQL 数据库和专用账号，由启用迁移的后端初始化表。已有 Flyway 历史的数据库只应执行待应用版本。老数据库首次接入 Flyway 时，先备份、确认连接目标与旧结构，再按原部署流程处理基线（配置的基线版本为 0）；成功后关闭临时基线开关。不要在业务数据库运行 Flyway clean。

使用外部迁移作业的部署，应先在目标库应用当前版本所需迁移，再启动新版后端。桌面通讯使用 V3，邀请额度使用 V6/V7，频道管理及后续能力依赖后续迁移，AI 请求日志对应 V19。不要只看到某个旧迁移版本通过就判定当前发布准备完成。

生产环境应为 MySQL、Redis 和受管文件安排持久化及备份。文字草稿等偏好本来就不包含未发送的附件。若启用了 AI 请求日志，数据库保留与应用／日志采集端保留分别设置、分别核对，不把一种清理当成另一种。

## 可选能力

### 邮件、邀请和额度

管理员在「系统管理 → 系统配置 → SMTP 邮件」测试并保存配置。改动后先在隔离环境确认发送通道，保留原配置的安全备份；轮换 `JWT_SECRET` 会影响依赖原密钥的 SMTP 配置，需要按部署流程重新录入。关闭或清除 SMTP 后，验证码邮件不可用。

`GROWTH_ENABLED` 控制邀请及奖励流程；`GROWTH_FRONTEND_URI` 指向用户可访问的前端地址。短信登录验证依赖部署方配置的 `GROWTH_SMS_URL`、`GROWTH_SMS_TOKEN`；有哪种验证入口，取决于部署已配置的通道。生产为 `GROWTH_VERIFICATION_KEY` 设置独立、稳定的高熵值，各实例保持一致。额度变更和切换异常先保留账本、核对流水，不通过清空数据回滚。

### PNKX 统一登录

后端填入 `SSO_ISSUER`、`SSO_CLIENT_ID`、`SSO_CLIENT_SECRET`、`SSO_FRONTEND_URI`。在 PNKX 侧登记与实际公开协议、域名、端口一致的回调，例如 `https://im.example.com/api/auth/sso/callback`。反代保留 `/api` 路径，并按可信反代规则转发公开主机与协议。环境变量未设置且服务未启用时，不要把统一登录当作可用替代入口。

### 文件与 AI

受管附件目录由 `DESKTOP_ATTACHMENT_STORAGE` 指定，部署时使用应用私有、可写且持久化的存储，不要作为公开静态目录发布。多实例应使用一致的附件存储策略；反代上传上限应与应用兼容。项目也包含可选的 MinIO 和 FTP 配置。机器人服务需单独配置模型凭证，群小结需部署支持模型并由群内有权限的人启用；未启用时普通聊天仍可用。贴纸、桌面能力等入口以实际功能开关为准。

## 验收怎么跑

- **后端常规测试**：`cd backend && mvn test`。
- **前端单测与构建**：在 `frontend/` 下依次运行 `npm test` 和 `npm run build`。
- **浏览器测试**：先在 `frontend/` 下启动 `npm run dev -- --port 3001 --strictPort`；另一个终端运行 `npm run test:e2e`。配置默认使用本机 Chrome。部分专项用例接受 `WUJIE_E2E_FRONTEND_URL`，以该用例配置为准。模拟 API 的浏览器用例不能替代真实后端验收。
- **隔离集成环境**：要运行专项 HTTP/数据库验证，先准备只绑定本机的可丢弃 MySQL／Redis 与独立应用进程。核对脚本开关、目标端口和临时库要求，参照[验证脚本](../backend/scripts)与[测试配置](../frontend/playwright.config.ts)。不要配置生产地址或真实用户凭证。
- **发布前**：确认实际部署 SHA 和 Flyway 历史；用测试账号检查登录、实时消息、权限、附件和启用中的可选流程。分别报告通过、失败和未测，不把文档截图当作验收证明。
