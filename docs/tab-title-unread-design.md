# 浏览器标签页标题显示未读数量

日期：2026-12-04

## 需求

浏览器标签页标题实时显示未读数量，形如 `(3) 無界 IM`，方便用户切到其他标签页时仍能感知新消息。

## 统计口径

聊天 + 公告通知全部未读：

- 聊天会话未读：`conversationStore.conversations` 所有会话 `unreadCount` 求和（单聊 + 群聊）。
- 公告/通知未读：`unreadInboxCount`（`announcementStore.unreadList.length + notificationStore.unreadCount`，与侧边栏"公告消息"红点同口径）。

## 设计

### 1. 新增 `frontend/src/utils/tabTitle.ts`

纯函数 `formatUnreadTitle(count: number | undefined): string`：

- `count > 0`：返回 `(N) 無界 IM`；`count > 99` 时显示 `99+`，与会话列表角标上限一致（`ConversationList.vue` 的 `:max="99"`）。
- 其他（0 / undefined / NaN）：返回基础标题 `無界 IM`。

### 2. 修改 `frontend/src/views/Layout.vue`

- 新增 computed `totalUnread`：会话未读总和 + `unreadInboxCount`，`unreadCount` 做 `|| 0` 兜底。
- `watch(totalUnread)` → `document.title = formatUnreadTitle(totalUnread)`。
- `onUnmounted` 恢复 `document.title` 为 `無界 IM`（登出/离开布局后不留残留数字）。

## 行为说明

- WebSocket 新消息推送、进入会话已读、公告/通知已读均实时反映到标题（全部来自现有 store 响应式数据，无新增请求）。
- 登录页、注册页、SSO 回调页不经过 Layout，标题保持基础值。

## 补偿刷新

WebSocket 推送只覆盖在线期间的增量；标签页长时间在后台被浏览器降频、或断网期间的消息不会计入标题。Layout 监听：

- `visibilitychange` → 页面重新可见时全量重拉会话列表、通知与公告未读；
- `online` → 网络恢复时同样全量重拉。

通知未读数改用 `GET /notification/unread/{userId}` 的真实未读列表长度，不再用列表第一页的未读数推导，避免超过 20 条时标题偏小。

## 已知限制

同一账号打开多个标签页时，各标签页的标题独立计算，不做跨标签页同步。

## 测试

- vitest 单测覆盖 `formatUnreadTitle`：0、正常数、99/100 边界、undefined。
- watch 接线为 UI 行为，浏览器人工验证：收到消息标题变化、已读后恢复。
