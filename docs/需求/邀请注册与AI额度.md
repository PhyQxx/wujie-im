# 无界 IM 邀请注册与 AI 额度详细设计

本文供前端、后端、测试和部署共同使用。首版包括分享注册链接、注册归因、身份验证、邀请奖励、AI 余额、签到、每日任务和每周任务，以及后台查询与配置。后端使用现有 Spring Boot、MySQL、Redis 和 Flyway，前端接入现有 Vue 注册、设置和后台页面。

## 1. 产品规则

| 项目 | 默认规则 | 发放方式 |
| --- | --- | --- |
| 新人额度 | 200 次，本地注册和 pnkx 首次建号均适用 | 账号创建成功时自动到账，每账号一次 |
| 每日签到 | 20 次，每自然日一次 | 点击签到后自动到账 |
| 每日 AI 任务 | 当日完成 1 次有效 AI 私聊，奖励 20 次 | 达标后在当日手动领取 |
| 每周签到任务 | 当周签到 3 个不同日期，奖励 100 次 | 达标后在当周手动领取 |
| 邀请奖励 | 每激活一位好友奖励 50 次，每邀请人每周最多 10 位 | 被邀请人完成身份验证及首次有效 AI 私聊后自动到账 |

- 普通注册保持开放。身份验证仅用于邀请奖励，注册成功即可获得新人额度并使用 AI。
- 所有额度进入同一账户。余额以整次计算，跨日和跨周保留，最低为零。上线后统一使用余额模式，200 次赠送以切换后的首次建号为准。已有账号的余额从零开始，可直接签到获得额度。
- 所有日、周边界按 `Asia/Shanghai` 计算。每日从 00:00 开始，每周从周一 00:00 开始。开始时间包含在本周期内，结束时间归入下一周期。按默认配置，签到与任务一周最多 380 次，邀请一周最多 500 次。
- 有效 AI 私聊指用户在一对一机器人会话主动提交新提问，模型正常结束并返回非空内容，且回复以该请求关联的消息成功提交。重新生成、群聊、规则回复、部分流式输出、错误提示、小结和配置测试均属于其他调用或消息类型。
- 额度变更通过流水追溯。需要纠正历史发放时，管理员提交带原因的反向调整，原始记录继续可查。

## 2. 前端流程和显示

### 用户端

| 位置 | 展示和操作 | 异常与刷新 |
| --- | --- | --- |
| 设置 → 邀请好友 | 生成、复制或重置 `/register?invite=CODE` 链接，查看注册数、待激活数、已获奖励和本周剩余奖励名额 | 重置后重新复制新链接；接口异常保留页面并提供重试 |
| 注册页 | 有效邀请展示邀请人昵称，保留本地注册及已启用的 pnkx 入口 | 失效链接明确提示，用户可主动选择普通注册；提交期间失效时保留表单输入 |
| 设置 → AI 额度 | 余额、签到、日周任务进度、领取截止时间、额度明细 | 签到和领取成功后刷新余额；重复提交显示原到账结果；周期变化时刷新任务 |
| 设置 → 邀请激活 | 仅对被邀请账号显示自己的激活进度，可选择可用的邮箱或手机号验证渠道 | 分别显示待验证和待完成对话；重试验证码时显示冷却时间 |
| AI 聊天 | 额度不足时显示「AI 额度已用完」及签到或任务入口 | WebSocket 场景使用携带业务原因的结构化事件或消息元数据，页面按原因展示入口 |

邀请人只看到自己的汇总和入账明细。个人验证信息仅对被邀请人自己展示脱敏值，后台用户详情显示验证渠道和结果。切换登录账号后，清空额度、邀请和任务的客户端状态。

### 管理后台

- **用户管理**增加注册方式、注册来源、邀请人、注册时间和奖励状态，可按这些字段筛选。用户详情展示邀请双方、验证渠道、首次有效对话时间、发放额度和流水编号。切换前用户的来源显示「历史来源未知」。
- **AI 用量与额度**保留现有按用户、按日的请求和用量统计，新增余额、发放与扣减明细、来源筛选和带原因的增减额度。将原「每日额度」编辑入口替换为余额调整；报表中的旧 `limit` 字段只作为旧模式兼容数据，余额模式 UI 读取新的余额字段。
- **奖励配置**展示当前版本、生效时间、待生效版本与历史。配置保存和人工调整均有操作者和原因，二次提交按版本或请求号处理。

## 3. 邀请归因和验证

### 3.1 链接和注册

1. 邀请码由服务端生成至少 128 位随机值，以 URL 安全格式编码。正常账号首次主动生成专属链接，之后保有一个当前码，链接长期有效，重置后旧码失效，账号停用期间暂停使用。生成和重置在同一账号行锁内执行。使用配置的前端基址生成链接。公开预览仅返回可用状态和邀请人昵称。
2. 服务端以**首次建号请求提交的有效邀请码**确定归因。重新打开链接或修改客户端参数只影响尚未提交的注册表单。已有账号凭密码或 pnkx 登录时，沿用原账号的注册来源。
3. 本地注册请求携带可选 `inviteCode`。无值代表明确走普通注册；有值时在创建事务内重新检查邀请码版本和邀请人状态，失效返回 `INVITE_INVALID`。有效邀请记录、用户、用户资料、新人赠送及其流水一起提交，成功响应沿用当前会话字段。
4. pnkx 授权开始时校验邀请并保存到服务端 OIDC `state` 上下文，使用短期、一次性且绑定发起浏览器的状态。回调原子消费 `state`，用可信 `sub` 查账号。已有账号按原流程登录，首次建号调用共享创建流程；链接中途失效时提示重新发起注册或统一登录。浏览器回调参数中传递的邀请人 ID 仅作为普通输入丢弃，邀请人由服务端查码得出。
5. SSO 建号并发使用现有 `sso_id` 唯一索引。重复键时回滚创建事务，再查现有账号并按登录继续。普通注册沿用活跃用户名唯一语义，新增仅对未逻辑删除的非机器人账号生成用户名值的可空列，并建立唯一索引。迁移前以部署库实际排序规则扫描未删除账号的同名记录。发现存量冲突时报告待处理账号，由部署方处理后再应用约束。

已归因记录继续引用注册时使用的邀请码版本。重置链接、停用或删号只影响分享能力、新注册和待结算资格。涉及删除的后台列表使用已删除标记和历史账号 ID，历史流水按现有审计权限可查。

### 3.2 身份验证

- 登录后的被邀请人可选择邮箱或手机。邮箱提供统一规范化规则，手机转换为 E.164。挑战绑定 `userId`、渠道、目标地址、用途 `INVITE_ACTIVATION` 和 `challengeId`。挑战建议 10 分钟有效，每次最多校验 5 次，同一用户与目标至少间隔 60 秒可重发。新挑战生效后上一个挑战失效。账户、目标和 IP 都参与限流。
- 验证码仅以带服务端密钥的摘要保存。验证码发送状态和验证失败次数持久化。核销挑战、写验证结果和创建结算待办放在同一事务内。重复提交已验证的挑战返回已成功结果。接收方地址和验证码只用于验证请求及发送，业务响应仅含脱敏值，日志只记录内部 ID 和错误码。
- 现有邮件能力可作为邮箱发送通道；邮箱验证与密码找回使用独立挑战及用途。短信使用同一验证接口，部署需要短信供应商、签名和模板。接口返回启用渠道，生产开放 SMS 前完成真实发送验收。pnkx 登录本身只完成账号认证，邀请激活仍走同样的邮箱或手机验证流程。
- 对规范化后的目标使用带服务端密钥的身份指纹。同一渠道和目标只能被一笔成功推荐奖励占用。被邀请账号本身也只能触发一笔奖励。结算可使用其任意一个尚可用的已验证身份，按验证时间和 ID 选择，结算成功后固定所用身份。遇到已被占用的身份可提示用户更换验证渠道或目标。运营后台依据事件和状态排查，界面隐藏联系方式原值。

### 3.3 激活与结算

| 状态 | 进入条件 | 下一步 |
| --- | --- | --- |
| `PENDING` | 已注册，验证或首次有效对话尚未完成 | 各事件提交后更新进度并触发检查 |
| `PROCESSING` | 两项已完成，等待结算任务 | 检查账号、身份和目标周名额，加锁结算 |
| `IDENTITY_ALREADY_USED` | 当前可用的已验证身份都曾带来奖励 | 新增可用验证身份后重新进入待处理 |
| `REWARDED` | 完成名额占用和额度到账 | 返回流水和当时配置版本 |
| `WEEKLY_CAP_REACHED` | 首次有效对话所在周的名额已满 | 保留邀请关系及完成条件的时间 |
| `INELIGIBLE` | 邀请双方存在已删除或停用账号，或发现异常归因 | 保留原因，供后台查询 |

激活允许先对话再验证，也允许先验证再对话。额度金额和每周上限取**首次有效对话发生时所在周**的配置。跨周才完成验证时补记到原周。周名额竞争以两项齐备后在该周名额记录内完成结算的顺序为准。达到上限后该笔结算结束，下一周按自己的窗口独立计算。

例子中，被邀请人周日完成首次有效对话，周一验证邮箱。结算以周日所属周的规则和名额为准。该周原有 9 笔奖励时可再发 1 笔；已有 10 笔时记录为 `WEEKLY_CAP_REACHED`。

## 4. 签到、任务和配置

### 4.1 周期和领取

- 使用可注入的后端 `Clock` 生成 `periodStart`、`periodEnd`。记录时间按 UTC 持久化，日键及周一日期键使用业务时区下的 `DATE`。HTTP 时间使用带时区的 ISO 8601。
- 签到按 `(user_id, sign_date)` 唯一。一次事务写签到、增加余额、写流水并更新本周进度。重复签到返回原到账结果及查询到的当前余额。
- 任务实例按 `(user_id, task_key, period_start)` 唯一。`DAILY_AI_CHAT` 每个有效请求记一次。`WEEKLY_CHECKIN` 每个成功签到日记一次。进度达到目标后进入 `CLAIMABLE`，可继续记录实际完成数。展示时完成数可截断到目标值。
- 领取提交 `taskKey` 和看到的 `periodStart`。已领取返回原奖励，对过期未领返回 `TASK_PERIOD_ENDED`，未达标返回 `TASK_NOT_READY`。服务端用领取请求进入事务时的当前时间判断窗口，并在任务行锁下确认。跨周期读取时可直接根据时间显示 `EXPIRED`，定时任务无需全表重置。
- 对话时间使用完整回复入库事务中的服务端时间。对受邀用户在邀请行锁内设置首次有效对话时间，从而固定并发回复的顺序和归属周。回复、有效对话事实及每日任务进度与消息同时提交，前端看到完整消息后可立即刷新进度。过期任务保留在历史，允许后台按原配置复核。

### 4.2 配置项与版本

| 配置域 | 字段与默认值 | 校验与生效 |
| --- | --- | --- |
| `REGISTRATION` | `signupCredit=200` | 0 至 100000，保存后对新注册生效 |
| `DAILY` | `checkinCredit=20`、`aiChatTarget=1`、`aiChatCredit=20` | 奖励 1 至 100000，目标 1 至 100；次日生效 |
| `WEEKLY` | `checkinDaysTarget=3`、`weeklyCredit=100`、`inviteCredit=50`、`inviteMaxUsers=10` | 奖励 1 至 100000，签到天数 1 至 7，邀请人数 0 至 1000；下周一生效 |

每次保存追加不可变版本，日、周域用 `(scope, effective_date)` 的指针选择该周期最新已排期版本。并发修改提交 `expectedVersion`，冲突后刷新。已开始周期按原来版本结算；待生效周期允许管理员重新排期。流水、任务和邀请结算写入实际版本 ID。新配置的 0 次注册赠送可记录版本及零发放结果，零变动不写余额流水；周邀请上限为 0 时继续保存归因和激活进度。

## 5. AI 扣减和有效事件

现有 `AiService.chatForUser` 和 `StreamingAiService.chat` 是余额执行入口。私聊、重新生成、群聊、配置测试和群聊小结生成都带用户身份。公开或内部 AI 调用应经过带身份的服务方法，发布前清点 provider 直调路径。旧 Redis 指标继续按调用日期记录请求、结果、耗时与 token 用量。

| 请求阶段 | 余额行为 | 结果或恢复 |
| --- | --- | --- |
| 前置权限、配置、输入检查 | 余额零变动 | 返回现有错误；未触达模型 |
| 准备发起模型请求 | 在短事务内创建 `RESERVED` 请求、原子预扣 1 次并写扣减流水 | 余额不足返回 `AI_CREDIT_INSUFFICIENT`；同一业务请求读已有状态 |
| 允许外部发送 | 在发送前持久化 `DISPATCHING` | 同一请求只有首次状态转换可以调用模型，模型网络请求在事务外执行 |
| 明确在发送前失败或停止 | 原子标记 `REFUNDED`、增加余额并写退款流水 | 退款按请求 ID 唯一，超时回收仅处理可确定未发送的请求 |
| 已发模型请求 | 结算已预扣的 1 次，记录成功、失败、超时或主动停止 | 支持查询终态；部分回复和失败用于用量统计 |
| 发送窗口内进程中断且结果未知 | 标记 `DISPATCH_UNKNOWN`，保留预扣和排查依据 | 后台核对后记结果或做有依据的退款，同一请求 ID 禁止自动重发 |

请求键包含调用场景。自动私聊用源消息 ID，群聊加机器人 ID；重新生成、小结和配置测试使用入口请求 ID，客户端同一次重试沿用该 ID，主动发起新调用生成新 ID。请求键还要绑定用户、输入摘要和场景，复用键却改变调用参数返回冲突。余额锁、请求状态和流水同步提交，扣减使用 `balance >= 1` 的条件更新。并发请求只能消耗实际余额。

普通消息发送入口目前会异步触发机器人。接入时将源消息 ID 和 AI 调用场景从 `MessageService` 透传到 `RobotMessageHandler`，且仅在源消息提交后启动模型调用。建议在源消息事务内写 AI 触发待办，按现有调度模式消费；HTTP 与 WebSocket 两个发送入口都调用同一消息服务。流式网关返回明确结果枚举 `COMPLETED`、`STOPPED`、`FAILED`，完整结束需要依据对应 provider 的结束标志及成功语义。服务端用已完成的请求、源消息、回复消息和场景生成有效对话记录。回复持久化、每日任务进度和可重试的邀请结算待办在同一 MySQL 事务内写入。

## 6. MySQL 数据模型与事务

表名为本设计约定。主表采用 InnoDB。业务 ID 为 `BIGINT`，余额和变动为有符号 `BIGINT`，时间统一使用 UTC `DATETIME(6)`。业务枚举使用字符串列，代码按列出状态校验。每张事实表保留 `created_at`，可更新的状态加 `updated_at`。删除账号后仍保留审计引用，外键策略避免级联删除流水和归因记录。

| 表 | 关键列 | 约束和查询索引 |
| --- | --- | --- |
| `user_registration` | `user_id`、`method`、`source`、`registered_at`、`registration_policy_id` | PK `user_id`；索引 `(source, registered_at, user_id)`；`method` 为 `LOCAL` 或 `PNKX_SSO`，`source` 为 `DIRECT` 或 `INVITE` |
| `signup_invite_code` | `id`、`owner_user_id`、`code`、`active_owner_id`、`rotation_request_id`、`revoked_at` | PK `id`；`code` ASCII 二进制比较且唯一；可空 `active_owner_id` 唯一，当前码设为拥有者 ID；唯一 `(owner_user_id, rotation_request_id)`；索引 `(owner_user_id, id)` |
| `signup_referral` | `invitee_user_id`、`inviter_user_id`、`invite_code_id`、`registered_at`、`first_valid_ai_at`、`first_ai_request_id`、`status`、`verified_identity_id`、`reward_week`、`reward_policy_id`、`reward_amount`、`reward_ledger_id`、`rewarded_at`、`reason` | PK `invitee_user_id`；索引 `(inviter_user_id, registered_at, invitee_user_id)`、`(status, registered_at, invitee_user_id)`；可空 `reward_ledger_id` 唯一 |
| `signup_verification_challenge` | `id`、`user_id`、`channel`、`purpose`、`target_fingerprint`、`masked_target`、`code_digest`、`state`、`expires_at`、`attempts`、`verified_at` | PK `id`；索引 `(user_id, channel, purpose, created_at)`、`(expires_at, state)`；发码、换码和验码在同一用户与渠道的锁内判定当前挑战 |
| `signup_verified_identity` | `id`、`user_id`、`channel`、`target_fingerprint`、`masked_target`、`verified_at` | PK `id`；唯一 `(user_id, channel, target_fingerprint)`；索引 `(user_id, verified_at, id)` |
| `signup_referral_identity_use` | `channel`、`target_fingerprint`、`invitee_user_id`、`rewarded_at` | PK `(channel, target_fingerprint)`；`invitee_user_id` 唯一；仅成功发奖事务写入 |
| `signup_inviter_week` | `inviter_user_id`、`week_start`、`awarded_count`、`policy_id` | PK `(inviter_user_id, week_start)`；按行锁检查和更新奖励计数 |
| `ai_credit_account` | `user_id`、`balance` | PK `user_id`；`balance >= 0`，不存在的账户按零处理，首次变动时幂等创建 |
| `ai_credit_ledger` | `id`、`user_id`、`type`、`biz_key`、`delta`、`balance_after`、`policy_id`、`actor_user_id`、`reason` | PK `id`；唯一 `(type, biz_key)`；索引 `(user_id, id)`、`(type, created_at, id)`；流水按写入顺序只追加 |
| `ai_credit_request` | `id`、`user_id`、`kind`、`request_key`、`input_digest`、`source_message_id`、`reply_message_id`、`state`、`reason`、`reserved_at`、`dispatching_at`、`finished_at` | PK `id`；唯一 `(user_id, kind, request_key)`；索引 `(state, updated_at)`；回复消息 ID 用于核对有效对话 |
| `ai_credit_review` | `request_id`、`operator_id`、`sent`、`reason`、`created_at` | PK `request_id`，记录结果未知请求的人工核对结论 |
| `reward_checkin` | `user_id`、`sign_date`、`week_start`、`policy_id`、`ledger_id` | PK `(user_id, sign_date)`；索引 `(user_id, week_start)`，`ledger_id` 唯一 |
| `reward_task_progress` | `user_id`、`task_key`、`period_start`、`policy_id`、`progress`、`claimed_at`、`ledger_id` | PK `(user_id, task_key, period_start)`；可空 `ledger_id` 唯一；任务目标和金额由 `policy_id` 确定 |
| `reward_valid_ai_chat` | `ai_request_id`、`user_id`、`source_message_id`、`reply_message_id`、`completed_at` | PK `ai_request_id`；源消息 ID、回复消息 ID 各自唯一；索引 `(user_id, completed_at, ai_request_id)` |
| `reward_policy_version` | `id`、`scope`、`values_json`、`effective_at`、`operator_id`、`reason` | PK `id`；索引 `(scope, effective_at, id)`；初始化版本由迁移写入 |
| `reward_policy_schedule` | `scope`、`effective_date`、`version_id` | PK `(scope, effective_date)`；日、周配置用此表进行版本比较和排期 |
| `growth_outbox` | `id`、`event_type`、`event_key`、`payload_json`、`state`、`attempts`、`available_at`、`lease_until`、`lease_token`、`last_error_code` | PK `id`；唯一 `(event_type, event_key)`；索引 `(state, available_at, id)`、`(state, lease_until)` |

流水类型为 `SIGNUP_GRANT`、`CHECKIN_GRANT`、`TASK_GRANT`、`INVITE_GRANT`、`AI_RESERVE`、`AI_REFUND`、`ADMIN_ADJUST`。业务键分别取注册用户 ID、用户和签到日期、用户和任务周期、被邀请人 ID、AI 请求 ID、AI 请求 ID、管理员 ID 和其请求号。返回已有流水前校验它与当前业务请求一致。`balance_after` 是该笔操作之后的历史余额，接口另返回查询时的当前余额。

| 事务 | 原子写入 |
| --- | --- |
| 本地注册或 SSO 首次建号 | 用户、资料、注册来源、邀请归因、新人余额及流水 |
| 签到 | 当日签到、周任务进度、余额及签到流水 |
| 任务领取 | 锁定任务实例，检查周期、目标与领取状态，写领取结果、余额及任务流水 |
| 有效回复 | AI 回复消息、有效对话事实、邀请首次有效对话时间、每日任务进度、邀请结算事件 |
| 身份验证 | 当前挑战核销、已验证身份、邀请结算事件 |
| 邀请结算 | 锁定邀请归因后读取已提交的两项条件，锁定邀请人周计数，检查身份占用，再写身份占用、周计数、余额、奖励流水和终态 |
| AI 预扣及退款 | 请求状态、条件式余额更新和扣减或退款流水；每个阶段分别提交 |
| 后台调整 | 权限和请求号校验、余额、带操作者和原因的流水 |

各业务事务先锁自己的业务记录，再锁额度账户。多笔账户变更使用统一用户 ID 顺序。邀请结算和每周计数以数据库锁为准。唯一键冲突由事务回滚后按已有记录重读，有界重试数据库死锁。

Outbox 以租约拉取，可重复递送。事件确认附带租约令牌，过期由其他实例接续。事件类型与键分别为 `AI_MESSAGE_REQUESTED` 加源消息 ID 与机器人 ID，`VALID_AI_CHAT_COMPLETED` 加 AI 请求 ID，`INVITE_IDENTITY_VERIFIED` 加挑战 ID。结算事件只带内部 ID，重试有退避，超限在管理日志标记并支持按内部事件 ID 重放。定期核对余额与流水总和、邀请周计数与成功发奖数。

## 7. HTTP 接口契约

JSON 沿用 `Result<T>` 的 `code`、`msg`、`data`。业务错误可在 `data.reason` 携带稳定标识。`msg` 用于展示。日期为 `YYYY-MM-DD`，业务 ID、余额、变动和历史余额序列化为十进制字符串。列表默认 30 条、最多 100 条，以 `id` 或 `(createdAt, id)` 游标分页；变更筛选条件时重新从首屏请求。

| 方法与路径 | 请求和响应核心字段 |
| --- | --- |
| `GET /api/auth/invitations/preview?code=...` | 公开。返回 `status` 为 `VALID` 或 `INVALID`，有效时附 `inviterNickname` |
| `POST /api/auth/register` | 兼容旧参数，增加可选 `inviteCode`；成功保留会话返回结构 |
| `GET /api/auth/sso/login?inviteCode=...` | 可选邀请码，经服务端状态流转；失败进入现有 SSO 错误展示 |
| `GET /api/invitations/me` | 当前用户的 `shareUrl`、`registeredCount`、`pendingCount`、`activatedCount`、`rewardedCount`、`totalInviteCredit`、`weekStart`、`weekRewardedCount`、`weekRewardLimit`、`activation`。尚未生成链接时 `shareUrl` 为空 |
| `POST /api/invitations/me/rotate` | 请求 `requestId`；首次生成或重置链接，返回该请求生成的 `shareUrl` 和 `active`。重试不会再次轮换，返回历史链接时由 `active` 表示当前状态 |
| `POST /api/invitations/me/verification/send` | 请求 `channel`、`target`；返回 `challengeId`、`expiresAt`、`resendAt`、`maskedTarget` |
| `POST /api/invitations/me/verification/confirm` | 请求 `challengeId`、`code`；返回个人 `activation` 状态 |
| `GET /api/ai-credits/me` | 返回 `balance`、`serverTime`、`timezone`、`checkin`、`tasks`。任务含 `key`、`periodStart`、`endsAt`、`target`、`progress`、`credit`、`state` |
| `POST /api/ai-credits/me/checkin` | 请求当前 `signDate`；返回 `credited`、`ledgerId`、`balance` 和最新任务快照。过期日期返回 `CHECKIN_PERIOD_ENDED` |
| `POST /api/ai-credits/me/tasks/{taskKey}/claim` | 请求 `periodStart`；返回 `credited`、`ledgerId`、`balance`、任务状态 |
| `GET /api/ai-credits/me/ledger` | 支持 `cursor`、`limit`、`type`；返回 `items`、`nextCursor`。行含来源、变动、操作时间和历史余额 |
| `GET /api/admin/registrations` | 筛选 `userId`、`inviterUserId`、`method`、`source`、`rewardStatus`、`from`、`until`、`cursor`。`from` 含、`until` 不含。以用户表关联注册记录，支持 `source=LEGACY_UNKNOWN` |
| `GET /api/admin/registrations/{userId}` | 注册、邀请、验证和奖励详情，旧账号返回 `LEGACY_UNKNOWN` |
| `GET /api/admin/ai-credits/users/{userId}` | 当前余额，及按时间、来源和游标筛选的流水 |
| `POST /api/admin/ai-credits/users/{userId}/adjustments` | 请求 `requestId`、`delta`、`reason`；返回 `ledgerId` 和余额，减后余额须大于等于零 |
| `GET /api/admin/reward-policies` | 当前、待生效版本和可分页历史 |
| `PUT /api/admin/reward-policies/{scope}` | 请求 `expectedVersion`、`values`、`reason`；返回 `versionId` 和 `effectiveAt` |
| `GET /api/admin/growth/recovery` | 返回结果未知的 AI 请求与待人工重试的事件 |
| `POST /api/admin/growth/ai-requests/{id}/reconcile` | 请求 `sent`、`reason`。确认未发送时原子退回额度，保留依据 |
| `POST /api/admin/growth/events/{id}/retry` | 重新排队已失败事件，沿用原有业务键 |

`activation` 返回当前账号的 `status`、`verificationCompleted`、`firstAiCompleted` 和 `availableVerificationChannels`。同一验证入口只允许请求者操作自己的邀请记录。所有 `/api/admin/**` 继续要求有效管理员身份，额度和邀请写操作还应验证账号当前为启用状态。后台对来源和邀请人查询按索引分页并批量获取资料。

| 错误场景 | `code` | `data.reason` |
| --- | --- | --- |
| 邀请在提交时失效 | 409 | `INVITE_INVALID` |
| 验证码错误或过期 | 400 | `VERIFICATION_INVALID` 或 `VERIFICATION_EXPIRED` |
| 验证方式暂不可用 | 503 | `VERIFICATION_CHANNEL_UNAVAILABLE` |
| 发送或验证过于频繁 | 429 | `VERIFICATION_RATE_LIMITED` |
| 签到日期或任务周期已切换 | 409 | `CHECKIN_PERIOD_ENDED` 或 `TASK_PERIOD_ENDED` |
| 任务未达标 | 409 | `TASK_NOT_READY` |
| 余额不足 | 429 | `AI_CREDIT_INSUFFICIENT` |
| 调整后余额低于零 | 409 | `CREDIT_BALANCE_CONFLICT` |
| 配置版本变化或同请求号提交不同参数 | 409 | `POLICY_VERSION_CONFLICT` 或 `IDEMPOTENCY_CONFLICT` |

业务校验沿用现有 HTTP 200 加 `Result.code` 的模式，登录失效和权限按现有鉴权逻辑返回相应 HTTP 状态。`AuthController` 和全局异常处理增加对 `data.reason` 的透传。重新生成、小结和测试沿用原接口结果结构，发消息触发的异步 AI 请求用相同业务原因通知聊天界面。

## 8. 仓库接入和上线

| 阶段 | 改动落点 | 可验收结果 |
| --- | --- | --- |
| 1. 迁移和账本 | 按下一可用 Flyway 版本新增表、约束和默认配置；余额与奖励表为 V6，活跃用户名唯一约束为 V7。接入 `AuthService`、`AiService`、`StreamingAiService` | 新人只发一次，余额原子扣减和失败恢复可核对 |
| 2. 签到任务和后台 | 新增用户额度及奖励配置 API；改 `Settings.vue`、现有后台 `AiUsage.vue` 和 `AdminDashboard.vue`；接入 `MessageService`、`RobotMessageHandler`、`RobotController` | 签到到账、日周任务可领，配置按时间生效，管理员可审计 |
| 3. 邀请和验证 | 扩展 `AuthController`、`SsoAuthController`、`SsoOidcService`、`Register.vue` 及 `user` store；接入邮件、短信和结算任务 | 本地与 pnkx 都能归因，验证和首次对话齐备后按原周发奖 |
| 4. 切换 | 在隔离库执行迁移、全链路回归和并发测试，完成 SMTP、短信及生产基址检查后部署 | 所有实例同时进入余额模式，后台与用户端显示同一套规则 |

1. **迁移前检查。** 备份业务库与 Redis，确认 Flyway 实际版本、用户名冲突检查、默认版本和 MySQL 时区配置。隔离库验证新建库与 V5 增量两条迁移路径。环境变量由部署端提供邮件、短信发送配置及身份指纹密钥。
2. **统一切换。** 使用部署配置协调所有实例同时开启余额模式。停止旧实例受理新的 AI 调用，排空或标记在途请求后切换。记录切换时间与版本。旧 Redis 每日上限键只作历史参考。额度功能异常时可暂停售理新 AI 调用和自动发奖，保留已落库的余额和流水以便恢复及核对。
3. **上线核对。** 观测注册成功和获赠量、邀请注册到激活转化、验证发送及通过率、签到与任务领取量、额度不足率、扣减和退款量、邀请周上限命中、异步事件积压及 `DISPATCH_UNKNOWN` 数量。按上线后的实际成本从后台调整奖励配置。

## 9. 验收用例

| 编号 | 场景 | 预期 |
| --- | --- | --- |
| R1 | 普通注册、有效邀请注册、同邀请码多位好友注册 | 每个新账号正好获赠 200 次；来源及邀请人正确 |
| R2 | 注册表单打开后邀请被重置；用户主动改为普通注册 | 首次提交提示旧链接失效；继续普通注册后来源为 `DIRECT` |
| R3 | pnkx 首次建号并发回调、重放回调、已有账号点邀请登录 | 一个账号及一笔新人赠送；已消费状态拒绝重放；已有账号保留原来源 |
| R4 | 账号创建事务在资料或账本写入时出错 | 账号、归因、资料和新人赠送一起回滚；重试可以正常建号 |
| R5 | 邮箱和手机号各自验证；普通注册跳过验证 | 两种验证能激活邀请；普通注册完成后即可获得额度和使用 AI |
| R6 | 同验证码重复提交、过期、超限；相同身份用于第二笔邀请 | 重复提交返回既有结果；过期及超限提示清楚；同身份仅带来一次奖励 |
| R7 | 先验证后对话；先对话后验证且跨周 | 两条路径各只发一次；跨周按首次有效对话的配置与名额结算 |
| R8 | 同一邀请人已有 9 位获奖，两位好友同时满足条件 | 只有一位拿到第 10 笔；另一条归因能查到上限状态 |
| R9 | 私聊完整回复、主动停止、空回复、规则命中、群聊、小结、重生成 | 仅符合有效私聊判定的新提问推进每日任务及邀请激活；余额行为遵循调用阶段 |
| R10 | 余额只剩 1 次，并发发起两条新请求；复用同一请求号 | 至多发起一次模型调用，余额最低为零；请求号重试复用原记录 |
| R11 | 预扣后明确未发送、发送中断结果未知、退款任务重复执行 | 前者退款一次；未知可对账；重复执行不会增加额外余额 |
| R12 | 同日多端签到、连续三天签到、周日午夜边界 | 单日只发一次；周进度按不同日期累计；凌晨跨进新周期 |
| R13 | 任务达标后并发领取、结束后再领、旧周期请求迟到 | 同一周期只发一次；已领重复请求返回原流水；过期未领明确结束 |
| R14 | 当日调签到奖励、当周调邀请奖励、同时保存配置 | 日配置次日生效、周配置下周生效；并发写产生版本冲突；历史金额可追溯 |
| R15 | 用户访问其他人的额度或验证记录、普通用户调用管理接口 | 用户权限以 JWT 身份校验，管理员操作受角色限制，返回正确错误 |
| R16 | 新旧账号切换日、发奖待办重启、后台调整余额 | 新人登记后获赠，已有账号可签到；待办重试后结算一次；调整原因和操作人可查 |

后端以可控时钟运行周期测试，用真实 MySQL 验证事务与唯一键，用模拟模型覆盖完成、停止、超时和错误路径。前端验收以邀请码落地、注册回跳、签到、任务领取、邀请激活和后台查询为主。合入前核对余额与流水、周上限与发奖记录、注册用户与来源记录三组一致性。

## 10. 现有代码参考

- 登录与注册路径见 [AuthService](../../backend/src/main/java/com/wujie/im/service/AuthService.java)、[AuthController](../../backend/src/main/java/com/wujie/im/controller/AuthController.java)、[SsoAuthController](../../backend/src/main/java/com/wujie/im/controller/SsoAuthController.java) 和 [SsoOidcService](../../backend/src/main/java/com/wujie/im/service/SsoOidcService.java)。邮件发送参考 [PasswordResetService](../../backend/src/main/java/com/wujie/im/service/PasswordResetService.java)。
- AI 入口和指标见 [AiService](../../backend/src/main/java/com/wujie/im/service/ai/AiService.java)、[StreamingAiService](../../backend/src/main/java/com/wujie/im/service/ai/StreamingAiService.java)、[AiUsageService](../../backend/src/main/java/com/wujie/im/service/ai/AiUsageService.java) 和 [RobotMessageHandler](../../backend/src/main/java/com/wujie/im/service/RobotMessageHandler.java)。
- 后台权限、审计及页面见 [JwtAuthInterceptor](../../backend/src/main/java/com/wujie/im/common/JwtAuthInterceptor.java)、[AdminAuditAdvice](../../backend/src/main/java/com/wujie/im/config/AdminAuditAdvice.java)、[AdminController](../../backend/src/main/java/com/wujie/im/controller/AdminController.java) 和 [AiUsage.vue](../../frontend/src/components/AiUsage.vue)。
