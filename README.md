<div align="center">
  <img src="frontend/public/favicon.ico" alt="Wujie IM logo" width="88" height="88" />
  <h1>無界 IM · Wujie IM</h1>
  <p><strong>A self-hostable, desktop-first web messenger for direct chats, groups, channels, and AI bots.</strong></p>
  <p><strong>English</strong> · <a href="README.zh-CN.md">简体中文</a></p>
  <p>
    <img src="https://img.shields.io/badge/Web-Vue%203-42B883?logo=vuedotjs&logoColor=white" alt="Vue 3" />
    <img src="https://img.shields.io/badge/Backend-Spring%20Boot%203-6DB33F?logo=springboot&logoColor=white" alt="Spring Boot 3" />
    <img src="https://img.shields.io/badge/Java-17-ED8B00" alt="Java 17" />
    <img src="https://img.shields.io/badge/Realtime-WebSocket-405BC1" alt="WebSocket" />
    <img src="https://img.shields.io/badge/Data-MySQL%20%2B%20Redis-336791" alt="MySQL and Redis" />
  </p>
  <p>
    <a href="docs/FEATURES.md"><strong>Illustrated feature guide (简体中文)</strong></a> ·
    <a href="docs/SETUP.md">Deployment and verification (简体中文)</a>
  </p>
  <img src="docs/screenshots/workspace.png" alt="Wujie IM conversation workspace with demo data" width="100%" />
</div>

---

## Overview

Wujie IM brings conversations and community spaces into one browser workspace. Use direct chats for one-to-one conversations, groups for invited members, and channels for broadcast updates and discussion. The platform also provides configurable AI bots and an administrator console. What each person sees depends on their role and the deployment configuration.

## Highlights

- **Real-time conversations.** Chat with contacts or groups over WebSocket, send images and files, and see unread counts and read receipts where available.
- **Channels and communities.** Discover channels, accept invitations or apply for membership, and use separate broadcast and discussion views. Management and reporting tools are available to authorized roles.
- **A desktop-style workspace.** Pin or mute conversations, save text drafts, find messages, and organize favorites and follow-ups. Supported preferences and items sync through the server.
- **AI bots.** Configure supported providers, stream answers in bot direct messages, and stop or regenerate a reply. Usage and rewards are configurable; no provider is required for ordinary messaging.
- **Administration.** Manage accounts and groups, moderate channel and sticker content where enabled, post announcements, and review operational logs and AI usage according to permissions.

## Screenshots & documentation

The [illustrated feature guide](docs/FEATURES.md) covers entry points, practical workflows, settings, and limits. Workspace screenshots show the actual interface with demo data, not production chats or accounts.

## Repository layout

| Directory | Role | Stack |
| :--- | :--- | :--- |
| `frontend/` | Desktop web workspace and administrator console | Vue 3, TypeScript, Vite, Pinia, Element Plus |
| `backend/` | HTTP API, realtime messaging, persistence, and AI integration | Java 17, Spring Boot, MyBatis-Plus, MySQL, Redis, Flyway |
| `docs/` | Illustrated feature guide and setup notes | Markdown |

## Run from source

Use JDK 17, Maven, Node.js 18+, MySQL 8, and Redis. Create a dedicated local database and configure `MYSQL_URL`, `MYSQL_USERNAME`, `MYSQL_PASSWORD`, `REDIS_HOST`, `REDIS_PORT`, and a new `JWT_SECRET`. Keep credentials out of Git. See the [deployment guide](docs/SETUP.md) before pointing the app at an existing database.

Start the backend and frontend in separate terminals from the repository root:

```bash
cd backend
mvn spring-boot:run
```

```bash
cd frontend
npm ci
npm run dev
```

Open `http://localhost:3000`. By default, the frontend proxies `/api` and `/ws` to the backend on port `19082`. For isolated tests and optional registration, storage, AI, and SSO configuration, see [Deployment and verification](docs/SETUP.md).

## License

The project previously declared MIT in its README. This checkout does not contain a standalone license file.
