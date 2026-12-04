# 群聊已读回执

日期：2026-12-04

## 需求

群聊中自己发送的消息显示已读人数，悬浮可查看已读/未读成员；其他成员已读后实时更新。

## 数据来源

复用现有 `message_read` 表（`user_id + conversation_id → last_read_id`），不新增表。群成员列表取自 `group_member`，昵称/头像取自 `user` 与 `user_profile`。

## 后端

### 接口

`GET /api/message/read-receipts/{conversationId}`

返回当前群全部有效成员的已读水位：

```json
[{ "userId": 2, "nickname": "同事", "avatar": "...", "lastReadId": 60 }]
```

### 权限与口径

- `conversationService.requireAccess(userId, conversationId)` 校验会话可见性；非群聊返回 400「仅群聊支持已读回执」。
- 成员范围：`group_member.deleted = 0`，排除 `user.deleted = 1` 与 `ROBOT` 角色；已退群成员不参与统计。
- 昵称兜底顺序：`user_profile.nickname` → `user.username` → `用户`；同一用户存在多条资料时取 `MIN(id)`，避免重复行。
- 无已读记录的成员 `lastReadId` 记为 0。

### 实现位置

- `MessageMapper.selectGroupReadWatermarks(groupId)`：单条 SQL 聚合，避免 N+1。
- `MessageService.getGroupReadWatermarks`：权限校验 + 群类型校验。
- `MessageController#readReceipts`。
- `backend/scripts/verify_message_sql.py` 覆盖成员过滤、资料去重、缺省水位与昵称兜底。

## 前端

- `utils/readReceipts.ts`：纯函数 `splitReceiptMembers(members, messageId, senderId)`，按 `lastReadId >= messageId` 拆分已读/未读，并排除发送者本人。
- `stores/message.ts`：`readReceiptMembers` 状态；进入群聊加载消息时拉取；收到 `message_read` 事件时原地提升对应成员水位；切换会话时清空。
- `MessageBubble.vue`：仅自己发送的群消息显示「N人已读 / N人未读」，hover 弹出成员名单。

## 测试

- 后端单测：`MessageReadReceiptsTest`（会话不存在、越权、非成员、非群聊、正常返回）。
- 前端单测：`readReceipts.test.ts`、`message.readReceipts.test.ts`。
- E2E：`e2e/group-read-receipts.e2e.ts`（回执文案、悬浮名单、对方消息不显示）。
