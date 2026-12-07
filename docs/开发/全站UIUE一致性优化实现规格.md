# 全站 UI/UE 一致性优化实现规格

日期：2026-12-08

本规格对应[全站UIUE一致性优化](../需求/全站UIUE一致性优化.md)（AC-01～AC-07）。

## 一、实现方案与设计决策

### 1. 全局设计令牌（AC-06 前置）

`frontend/src/styles/global.css` 的 `:root` 原本与 `Layout.vue` scoped 内变量表是两套不一致定义（`--primary-light` 一处 #6366F1 一处 #EEF2FF、`--text-primary` 一处 #1F2937 一处 #111827）。统一为一个全局令牌表：

- 补齐 `--primary-hover: #4338CA`、`--info: #3B82F6`、`--text-muted: #9CA3AF`、`--bg-primary/--bg-secondary/--bg-tertiary`。
- `--primary-light` 取现役语义 #EEF2FF（Layout 导航选中浅底，原 global.css 的 #6366F1 无任何使用处）；`--text-primary` 取 #111827（高频硬编码值）。
- 删除 `Layout.vue` scoped 变量表（全局覆盖后冗余）。
- 全站五级硬编码色替换为变量（`#4F46E5→var(--primary)`、`#6B7280→var(--text-secondary)`、`#9CA3AF→var(--text-muted)`、`#111827→var(--text-primary)`、`#E5E7EB→var(--border)`），同时清除了 `var(--primary, #4F46E5)` 形式的冗余回退。排除 `appIcons.ts`（SVG 属性 fill 不支持 CSS 变量）与测试文件。

**实施中踩坑**：第一轮替换把 `global.css :root` 内的字面量也替换成了自引用 `var(--primary)`，导致全站变量失效、按钮背景透明；已恢复 `:root` 内为 hex 字面量，并全库扫描确认无 `--x: var(--x)` 自引用残留。经验教训：批量颜色替换必须排除令牌定义文件本身。

### 2. 按钮体系（AC-01）

新增 `frontend/src/styles/buttons.css`（`main.ts` 全局引入），定义档位：

| 类 | 形态 | 参数 |
| --- | --- | --- |
| `.btn-primary` | 主色填充 | 40px / 8px / 14px，hover `var(--primary-hover)` |
| `.btn-secondary` | 灰底 | 40px / 8px / 14px |
| `.btn-danger` | 实心红（对齐 el-button type=danger） | 40px / 8px / 14px |
| `.btn-danger-plain` | 浅红修饰档（对齐 plain） | 同上 |
| `.btn-primary.btn-lg` | 大 CTA | 44px / 10px / 15px / 600 |
| `.btn-sm` | 紧凑主色填充 | 28px / 6px / 12px |
| `.btn-ghost` | 紧凑透明+边框 | 28px / 6px / 12px，hover 红 |

布局（宽度/flex）不进全局，各页面保留一行布局规则：

- Login/Register：模板加 `btn-lg`，scoped 删除外观定义、仅保留 `width: 100%`。
- Settings：删除外观定义，保留 `width: 100%`；保存按钮由 44px 归入默认 40px 档。
- GroupDetail：40px/8px/14px 与全局一致，删除 scoped 外观、保留 `width: 100%`。
- MyRobots：删除 scoped 三档定义，保留 `flex: 1`/`width: 80px` 布局；删除按钮加 `btn-danger-plain`（原浅红语义）。
- Contacts：`btn-accept→btn-sm`、`btn-decline→btn-sm btn-ghost`（模板替换）；34px 列表操作钮 `.btn-sm/.btn-primary-sm` 重命名为 `.row-action/.row-action-primary` 避免与全局 `.btn-sm` 冲突。

### 3. 空状态（AC-02）

纯文字空状态统一 `text-align: center + var(--text-muted) + 13px + padding 32px`：`GroupDetail .empty`、`MyRobots .empty/.empty-small/.empty-text`、`Contacts .empty-list`、`AdminDashboard .empty-text`、`ChannelList .empty`、`ConversationList .empty`、`ChatPanel .empty-sidebar`（margin-top 40px 改 padding）、`RecommendedGroups .empty-tip`（12px→13px）。大图标型保持形态，颜色经 AC-06 已统一为 `var(--text-secondary)`。

### 4. 头像（AC-03）

- 圆角统一：`ChannelSquare .square-avatar` 14→12px、`MyRobots .robot-avatar` 8→12px；`detail-avatar` 12px 已达标。
- 形状语义修正：`MyRobots .group-avatar`（添加到群弹窗）为群聊语义，8px 圆角方 → 圆形 50%。
- 尺寸档位：列表头像 `Contacts .contact-avatar` 36→40px（与 ConversationList/ChannelList 对齐）；紧凑档 `GroupDetail .member-avatar` 36→32px（与 Contacts 成员管理 32px 对齐）；频道广场大卡 48px 保留。

### 5. 标题与弹窗（AC-04 / AC-05）

- 面板头 h2 统一 16px：`Main.vue .sidebar-header h2`、`Contacts.vue .panel-header h2` 由 15px 调整；GroupDetail/MyRobots/ChannelSquare 已是 16px；页面级标题（AnnouncementInbox/AdminDashboard）20px 保持。
- 全站 `el-dialog` 固定 px 宽度批量改 `min(原px, 92vw)`。**踩坑**：批量替换误伤了 `el-form` 的 `label-width="80px"`（min 会使标签列占满屏），已回滚该类属性；Channels 960px、PasswordResetDialog 等原有响应式写法不受影响。

### 6. 标题 emoji（AC-07）

删除 Login「欢迎回来 👋」、Register「创建账号 🚀」的装饰 emoji。

## 二、自测与走查结果

- `cd frontend && npm test`：26 文件 135 用例全部通过。
- `cd frontend && npm run build`：构建成功。
- 未被引用的 `MyRobots.vue` 以 `@vue/compiler-sfc` parse + compileScript/compileTemplate 验证通过。
- 内置浏览器 DOM 走查（localhost:3000）：
  - `/settings`：保存按钮 40px/8px/rgb(79,70,229)；`:root` 令牌 `--primary: #4F46E5`、`--text-muted: #9CA3AF` 生效。
  - `/login`：`btn-lg` 44px/10px/15px/600；标题「欢迎回来」无 emoji。
  - `/contacts`：面板头 16px；`row-action` 34px。
  - `/conversation`：空状态 64px 图标、颜色 var(--text-secondary)；`/channels` 空状态正常；`/announcement` h2 20px。
- 全库扫描无 `--x: var(--x)` 自引用、无五级色硬编码残留（styles/views/components 非 test 文件）。

## 三、遗留事项

- `MyRobots.vue` 仍无路由引用（上一规格已记录），本轮样式同步更新但页面无法经浏览器走查。
- 首轮颜色替换曾污染 `global.css :root`（自引用）与 `el-form label-width`，两处均已在实施中修复并复查；后续如再做批量样式替换，建议脚本排除令牌定义文件并限定属性名。
