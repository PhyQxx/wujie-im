# 全站 UI/UE 一致性优化

日期：2026-12-08

## 一、背景

「全站图标风格统一」完成后，用户要求继续优化 UI/UE 层面剩余的不一致点。经全站走查确认 7 项，用户拍板全部实施。

## 二、功能范围

覆盖 `frontend/src/views/` 与 `frontend/src/components/` 全部页面的样式层，不改动任何业务逻辑、接口与交互流程；仅统一视觉参数与样式组织方式。

## 三、验收项

### AC-01 按钮体系统一

- 全站自定义按钮收敛为全局样式档位：默认档（高 40px、圆角 8px、字号 14px），大按钮档 `btn-lg`（44px/10px/15px/600，登录注册 CTA），紧凑档 `btn-sm`（好友请求接受/拒绝等）。
- 各页面删除 scoped 重复定义的 `.btn-primary/.btn-secondary/.btn-danger` 等，统一引用全局档位。
- 各档位颜色使用全局 CSS 变量。

### AC-02 空状态配色字号统一

- 纯文字空状态统一：颜色 `var(--text-muted)`、字号 13px、上下留白 32px、水平居中。
- 大图标型空状态（会话/频道/广播/讨论）保持既有形态，文字颜色统一 `var(--text-secondary)`。

### AC-03 头像形状尺寸统一

- 形状语义统一：人际类头像（私聊/联系人/群聊）圆形 `border-radius: 50%`；频道类头像圆角方形统一 `border-radius: 12px`。
- 尺寸档位统一：列表条目头像 40px，紧凑/成员列表头像 32px，频道广场大卡 48px 保留。

### AC-04 面板标题字号统一

- 面板头部标题统一 16px/600；页面级标题（公告消息、管理后台）统一 20px。

### AC-05 弹窗宽度响应式

- 所有固定 px 宽度的 `el-dialog` 改为 `min(原px, 92vw)`，小屏不溢出。

### AC-06 颜色变量全局化与三级替换

- 全局 `:root` 变量表统一（消除 global.css 与 Layout.vue 两套定义的冲突），补齐 `--primary-hover/--text-muted/--bg-primary/--bg-secondary/--bg-tertiary`。
- `--text-primary` 统一取 `#111827`；`--primary-light` 统一取浅底语义 `#EEF2FF`。
- 全站硬编码颜色替换为变量：`#4F46E5→var(--primary)`、`#6B7280→var(--text-secondary)`、`#9CA3AF→var(--text-muted)`、`#111827→var(--text-primary)`、`#E5E7EB→var(--border)`。
- 排除范围：`appIcons.ts` 图标 SVG 数据（SVG 属性不支持 CSS 变量）、测试文件。

### AC-07 标题装饰 emoji 移除

- 删除 Login「欢迎回来 👋」、Register「创建账号 🚀」中的装饰 emoji，标题文案保留。

## 四、边界

- 不统一空状态「形态」（纯文字 vs 大图标+按钮并存保留），仅统一视觉参数（用户既有决策）。
- 不替换 Element Plus 组件为自定义实现。
- 视觉参数收敛后不逐像素比对新旧截图，以走查无破版为准。
