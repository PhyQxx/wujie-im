# 无界 IM 桌面功能开发规格

本规格细化 [桌面功能提案](pc-im-product-design.md) 的 P0 与 P1。P2 保留为扩展候选。

## 数据与事务

| 数据 | 主键与索引 | 写入及清理 |
| --- | --- | --- |
| self_conversation | user_id 主键、conversation_id 唯一 | 在账号行锁内幂等创建 SELF 会话，不走好友、群或机器人路径 |
| attachment | id 主键、owner_id 与 request_id 唯一 | 私有部署卷保存对象。上传锁定请求 ID，同名重传读取原记录。待发对象过期后回收 |
| message_asset | message_id、ordinal 复合主键、attachment_id 索引 | 新消息内同步写入。老消息按主键游标回填。撤回后的条目通过消息状态过滤 |
| message_reminder | id 主键、user_id 与 request_id 唯一、state 与 due_at 索引 | UTC 时间、版本更新、定时任务事务内写站内通知 |
| message_mention | message_id、user_id 复合主键 | 提及写入与消息同事务，处理状态与聊天已读独立 |
| group_summary_setting | group_id 主键 | 部署方指定 AI 配置，群主显式开启，当前成员可预览并主动发起 |

二进制下载走独立接口，避免进入既有 JSON 加密响应包装。关联查询统一使用访问者的会话 ID，并实时过滤群成员、撤回和删除。旧附件使用历史可见的 HTTP(S) 链接，服务端不主动抓取。新附件的预览只对可安全渲染的图片类型开放，其他格式以下载处理。

暂以应用私有持久化卷提供存储，并保留替换对象存储的边界。单机可直接使用，多实例需要共享卷与共享事件分发，或沿用现有历史补拉。部署应备份业务库和卷并验证从备份恢复。新存储格式和旧 FTP 读路径并存。

## 入口与接口

- 左侧导航顶部提供全局搜索。聊天标题栏提供当前会话的查找入口。关闭桌面功能时，入口继续提供原有的全局消息搜索。新搜索接口按分类返回游标、显示名和所有者会话 ID。定位通过上下文接口，返回锚点两侧的消息。初始历史读取与定位竞争时，以最后一次用户动作生效。
- 聊天资料查询与消息滚动解耦。附件行提供来源跳转。搜索与会话资料的游标取最后一行，改变筛选即丢弃原游标。
- 附件先经 multipart 上传，返回 ID。调用既有消息发送接口提交附件 ID，写入消息事务后才具备会话下载权。客户端上传请求 ID 和消息 ID 从排队至重试保持稳定。
- 多选转发由服务端验证来源及目标，目标原子提交。合并记录发送文本兼容摘要，附结构化记录和新附件授权。转发快照独立于来源消息。
- 提醒由后台按到期时间落站内通知。修改时提交版本，客户端冲突后重新读列表。提及收件箱独立分页，实时权限失效时忽略条目。
- 群聊小结画面先展示群策略、供应商与消息数量。调用沿用现有 provider 和配额服务。模型自由文本只作为结构化摘要输入，引用由服务端用当前样本的 ID 白名单验证，结果仅返回给发起人。用户主动复制到输入区继续编辑和发送。

## 交付验证

先跑 V3 迁移、回填与旧消息兼容，再用隔离双账号检查搜索、资料访问、发送重试、互传、转发和提及。提醒测试使用到期记录和重复执行。小结使用本地测试 provider 验证权限、输出引用及超时，真实供应商可用性单独验收。最后构建前端并检查窄屏、键盘、输入法和账号切换。


## 实际 HTTP 契约

新接口均带现有 Bearer Token。JSON 响应沿用 code、msg、data。附件、提醒、提及和检索记录 ID 使用字符串。会话和消息历史结构沿用既有客户端格式。

| 方法与路径 | 请求与响应 |
| --- | --- |
| GET /api/desktop/available | data 为功能开关的布尔值 |
| GET /api/desktop/search | category 取 CONVERSATION、CONTACT、MESSAGE 或 ASSET。可选 q、conversationId、senderId、kind、from、until、cursor。批量返回 items、nextCursor，单页 30 条。范围日期采用部署服务日期 |
| GET /api/desktop/context/{conversation}/{message} | 返回 messages、anchorId、hasOlder 与 hasNewer。锚点前后至多各 20 条 |
| PUT /api/desktop/self | 返回当前账号的唯一 SELF 会话 |
| POST /api/desktop/attachments | multipart 字段 file、conversationId、uploadRequestId、image。返回 attachmentId、name、size、image |
| POST /api/message/send | 沿用现有消息请求。attachmentIds 为待发附件 ID 列表，取 0 至 10 项 |
| GET /api/desktop/attachments/{conversation}/{message}/{attachment} | 返回鉴权后的字节流。preview=true 仅使受支持图片以内联方式返回 |
| POST /api/desktop/forward | sourceConversationId、targetConversationId、messageIds、mode、requestId。mode 取 INDIVIDUAL 或 MERGED，返回目标消息 ID 列表 |
| GET、POST /api/desktop/reminders | 列表支持 before。创建接收 conversationId、messageId、dueAt、requestId。dueAt 为 ISO 8601 时间戳 |
| GET、PATCH /api/desktop/reminders/{id} | 查询一条提醒。更新接收 version 和 action，改期再提供 dueAt。版本冲突返回业务码 409 |
| GET、PATCH /api/desktop/mentions | 列表支持 handled、groupId、before。标记处理接收 messageIds 与 handled |
| GET、PUT、POST /api/desktop/summary/{id} | 按群会话获取范围预览、更新群开关、确认生成。生成携带 hours、limit、anchor。确认后一次性返回已校验的引用小结 |

附件状态从待发到附于消息，在消息提交后对有效会话成员可读。上传额度默认 5 GiB，可配置。未发送对象在上传后 24 小时可回收。已发送附件超过保留期且无有效消息引用时回收。旧 FTP 文件做发现与定位，受管化迁移需结合生产存储另行执行。

小结沿用现有非流式 provider 请求与额度控制，服务端验证完成后返回整份结构化结果。部署配置模型后才能启用。已经提交的生产消息和文件继续由既有部署管理流程控制。


## 本轮验证结果

- 隔离 MySQL 8.4 与 Redis 环境中验证 V2 到 V3、重复迁移和旧附件回填。后端 69 项测试通过，其中包含迁移专项。前端 28 项单测通过，生产构建成功。
- 隔离多账号接口验收覆盖会话权限、附件上传和下载、回放幂等、离群与撤回、合并转发、提及收件箱、定时提醒及模拟 AI 引用校验。原有消息可靠性和隐私接口回归通过。
- 本机单账号 10 万条可见消息，使用中文关键词进行 5 并发、共 50 次首屏请求，预热后 API P95 为 432 ms。线上性能取决于会话分布、并发、数据库和部署配置。
- Chrome 端到端 6 项通过，覆盖桌面与 480px 宽视口、键盘定位、中文输入法、双会话切换、失败重试、合并转发和同账号在线跨端接收。功能关闭后仍可鉴权下载已有附件。业务库迁移、真实供应商和生产共享卷由部署验收覆盖。
- 通过兼容版本的 Vue 类型检查对照基线，未增加诊断。项目仍有 22 项既有类型诊断，Vite 构建通过。
