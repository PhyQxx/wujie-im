<div align="center">
  <img src="frontend/public/favicon.ico" alt="Wujie IM logo" width="88" height="88" />
  <h1>無界 IM · Wujie IM</h1>
  <p><strong>可自托管的桌面 Web 通讯平台，集私聊、群聊、频道与 AI 机器人于一体。</strong></p>
  <p><a href="README.md">English</a> · <strong>简体中文</strong></p>
  <p>
    <img src="https://img.shields.io/badge/Web-Vue%203-42B883?logo=vuedotjs&logoColor=white" alt="Vue 3" />
    <img src="https://img.shields.io/badge/Backend-Spring%20Boot%203-6DB33F?logo=springboot&logoColor=white" alt="Spring Boot 3" />
    <img src="https://img.shields.io/badge/Java-17-ED8B00" alt="Java 17" />
    <img src="https://img.shields.io/badge/Realtime-WebSocket-405BC1" alt="WebSocket" />
    <img src="https://img.shields.io/badge/Data-MySQL%20%2B%20Redis-336791" alt="MySQL and Redis" />
  </p>
  <p>
    <a href="docs/FEATURES.md"><strong>图文功能手册</strong></a> ·
    <a href="docs/SETUP.md">部署与验收</a>
  </p>
  <img src="docs/screenshots/workspace.png" alt="無界 IM 对话工作区，演示数据" width="100%" />
</div>

---

## 项目概览

無界 IM 把好友私聊、成员群聊和频道社区放进同一个浏览器工作区。频道把广播和讨论分开，AI 机器人走单独的配置和用量管理。界面里能看到哪些功能，取决于部署配置和你的角色权限。

## 功能亮点

- **实时会话**：通过 WebSocket 收发私聊和群聊消息，发送图片与文件，查看未读数量和适用的已读回执。
- **频道社区**：在频道广场发现频道，用邀请加入或提交申请。广播与讨论分开；审批、运营和举报处理按角色开放。
- **桌面工作区**：会话置顶、免打扰、文字草稿、搜索、收藏与待办。可同步的项目由服务器保存，未发送附件不随草稿跨设备同步。
- **AI 机器人**：按部署配置模型服务，机器人私聊支持流式回复、停止和重新生成；额度与签到任务由管理端配置。普通聊天不依赖模型服务。
- **系统管理**：管理用户与群组、公告、频道及启用时的贴纸审核，按权限查看操作记录、AI 用量和请求日志。

## 截图与文档

[打开图文功能手册](docs/FEATURES.md) 查看各模块入口、常见操作、配置边界和实际界面截图。工作区截图使用演示数据，不展示线上账号或聊天。

## 项目结构

| 目录 | 用途 | 技术 |
| :--- | :--- | :--- |
| `frontend/` | 桌面 Web 工作区与管理员后台 | Vue 3、TypeScript、Vite、Pinia、Element Plus |
| `backend/` | HTTP API、实时聊天、数据存储与 AI 接入 | Java 17、Spring Boot、MyBatis-Plus、MySQL、Redis、Flyway |
| `docs/` | 图文功能手册、部署与验收说明 | Markdown |

## 本地运行

准备 JDK 17、Maven、Node.js 18+、MySQL 8 与 Redis。创建独立的本地数据库，设置 `MYSQL_URL`、`MYSQL_USERNAME`、`MYSQL_PASSWORD`、`REDIS_HOST`、`REDIS_PORT` 和新的 `JWT_SECRET`，不要将凭证提交到版本库。连接已有数据库前先阅览[部署说明](docs/SETUP.md)。

从仓库根目录分别打开终端，启动后端和前端：

```bash
cd backend
mvn spring-boot:run
```

```bash
cd frontend
npm ci
npm run dev
```

访问 `http://localhost:3000`。默认前端把 `/api` 和 `/ws` 转发到后端 `19082` 端口。需要配置邀请、文件存储、AI 或 PNKX 登录，或运行隔离测试时，参见[部署与验收](docs/SETUP.md)。

## 许可证

项目原 README 标注 MIT；当前检出未附单独的许可证文件。
