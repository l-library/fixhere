# API 约定

## 实际入口

| 入口 | 当前行为 |
| --- | --- |
| `GET /api/v1/system/status` | 无需登录，返回骨架标识，不查询业务数据 |
| `GET /api/v1/openapi` | Springdoc 生成的 OpenAPI JSON |
| `GET /api/docs` | 重定向至 `/api/swagger-ui/index.html` |
| `GET /actuator/health/readiness` | 内部健康检查，包含 PostgreSQL 连通性；Nginx 不对外代理 |

基础设施以外的 `/api/v1/**` 请求要求有效账号的 Session，其他路径默认拒绝。A 已实现登录/Session、账号与职责配置、区域/类别/地图标记、在办上限策略及受控文件上传下载；B 已实现报修、查询、评论、关注和 AI 助手。C 已实现维修流转、维修池/本人处理/区域管理、可指派人员、结果图片附件与工单范围下载、结果/事件历史。生成的 OpenAPI 是已实现接口结构的依据；列表查询参数见本文末尾。不要将内部方法或拟议用例当成现有接口，实现时须与生成文档核对，避免维护两套不一致的规格。

A 已开放（均相对 `/api/v1`）：`GET /auth/csrf`、`POST /auth/login`、`POST /auth/logout`、`POST /auth/change-password`、`GET /auth/me`、`GET/PUT /system/repair-policy`、`GET/POST /accounts`、`PUT /accounts/{id}/enabled`、`PUT /accounts/{id}/duties`、`POST /accounts/{id}/reset-password`、`GET/POST /areas`、`PUT /areas/{id}`、`GET/POST /categories`、`PUT /categories/{id}`、`GET/POST /map`、`GET /markers`、`PUT /areas/{id}/marker`、`POST /files`、`POST /files/cleanup`、`GET /files/{id}`。写操作要求 Session 与 CSRF；账号配置、区域/类别/地图写入与文件清理要求系统管理职责。登录会轮换 Session ID 并清除旧 CSRF，退出会使 Session 失效；登录/退出后重新获取 CSRF。停用账号的旧 Session 也会被拒绝。图片上传按实际内容识别 JPEG/PNG/WebP，先检查像素上限再解码；损坏内容返回 400 `VALIDATION_FAILED`。改密与重置成功后递增账号凭证版本，该账号全部既有 Session 再次请求即返回 401，须重新登录。

`POST /auth/change-password`  body `{currentPassword, newPassword}`：当前账号自助改密，当前口令错误返回 400 `VALIDATION_FAILED`，成功 204。`POST /accounts/{id}/reset-password` body `{newPassword}`：仅系统管理员重置他人口令，不能重置本人（400 `VALIDATION_FAILED`），成功 204（无响应体）；两者均要求新口令 8–64 位且不同于旧口令。前端在 `/account/password` 提供自助改密，管理员页提供逐账号重置。

`POST /files/cleanup`：仅系统管理员，返回被删除的过期未绑定文件数量（整数）。未绑定文件每账号最多 20 张、合计 200 MiB，保留 7 天；上传时先清理本人过期文件再校验配额，超额 400 `VALIDATION_FAILED`。已绑定文件不计配额也不被清理。地图底图另限 10 MiB、4000 万像素，仅系统管理员可替换。详见 [SRS 1.0 FR-01/§4.3](docs/SRS.md) 与 AC-22/AC-23。

`GET /map`：已配置地图时返回 200 和地图版本信息；未配置时返回 204（无响应体），前端按无地图展示，不阻断区域/类别维护。

状态响应示例：

```json
{"name":"FixHere","apiVersion":"v1","stage":"SKELETON"}
```

## 报修工作台

下表路径相对于 `/api/v1`。请求使用同源 Session。登录后先调用 `GET /reports/csrf` 获取 `headerName` 和 `token`，按返回的头名称在每个 POST、PUT、DELETE 中发送令牌。真实账号与校园目录已通过 `IdentityReportDirectory` 接通；职责与范围从当前数据库读取，不信任登录时的授权快照。`GET /auth/csrf` 同样提供兼容令牌。

| 请求 | 结果与限制 |
| --- | --- |
| `GET /reports/options` | 有效区域和类别的 ID 及名称，不返回区域背景。 |
| `POST /reports/assistance` | 输入区域、原始描述和可选位置，返回建议，不写工单。 |
| `POST /tickets` | 201 返回完整详情，同时记录 SUBMITTED 事件。标题、位置、原始和正式描述均必填。 |
| `GET /tickets/mine`、`GET /tickets/{id}` | 分页列表仅限本人。详情也允许有资格的业务账号和有效历史处理人查看。无权查看时返回 404。 |
| `GET /tickets/{id}/comments`、`POST /tickets/{id}/comments` | 独立分页读取，按创建时间和 ID 升序。报修人、当前处理人、配对合资格维修人员和区域管理员可写入。仅凭历史关系写入返回 403。 |
| `PUT /tickets/{id}/follow`、`DELETE /tickets/{id}/follow` | 关注与取消关注均可重复执行，成功返回 204，不改变工单版本。 |
| `GET /ticket-summaries`、`GET /ticket-summaries/{id}` | 有效账号可读公开摘要。列表加 `following=true` 只看本人关注，默认显示全部。 |

列表、详情和摘要补充 `areaName` 和 `categoryName`。详情返回 `canComment`，评论返回 `mine`，摘要返回 `following`。公开投影原样返回已保存的 `title`、`description` 和 `locationText`，不做规则脱敏、正则抽词或 NFKC 归一化。用户对自行写入公开文本的个人信息负责；这不放开人员字段、内部原始描述、完整详情、沟通或附件读取。标题限 100 字，位置 300 字，原始描述、正式描述与评论各 5000 字。工单附件的请求、绑定和下载规则见下方“工单契约”及 [附件契约](docs/ac-contract.md#10-附件绑定与受控下载已确认2026-12-16)。报修和评论可先调用 `POST /files` 上传，再在同一账号下分别提交本次的 `attachmentIds`。省略或传空数组即为纯文字。

### 查重与提示约定

以下是 [Issue #9](https://github.com/l-library/fixhere/issues/9) 的联调口径，对应 [SRS 1.1](docs/SRS.md) 的 FR-07 至 FR-09。成员 B 已指定同区域未关闭工单。其余实现细节留给团队评审，不改变 SRS 的权限和状态规则。

1. 仅查询同区域未关闭工单，类别不限。非空位置全文相等的优先，再按创建时间降序、ID 升序取前 20 条，不做关键词排序。发给模型的候选含类别、完整正式故障描述和具体位置，不抽词，不发送工单 ID、人员字段、内部原始描述、评论或附件。当前用户输入、区域名称和说明、类别名称也不做规则脱敏或文本归一化。用户对自行提供并发送给外部模型的个人信息负责。候选只进入查重请求，不进入生成自由文本的草稿请求。
2. 模型逐一比较位置、设施和故障现象，允许推荐多条。`fixhere.ai.complete-decisions` 仅在下述同济网关与 Flash 模型组合下默认开启，可以显式切换。两种协议均使用本次实际发送列表的零基下标，对前端的响应格式相同。
   - 开启时，模型须为每个候选返回一个判定，例如 `{"decisions":[{"candidate":0,"decision":"UNKNOWN"}]}`。`SAME_FIXTURE` 和 `SAME_LOCATION_AND_FAULT` 形成建议，`UNKNOWN` 和 `DIFFERENT` 不形成建议。
   - 关闭时，模型仅列出建议，例如 `{"matches":[{"candidate":0,"reason":"SAME_FIXTURE"}]}`。重复、越界、非法枚举、多余字段或逐项模式漏项均使本次查重不可用。不会重试或自动切换协议。
3. 服务端将合法建议映射回对应工单，重新核对区域和未关闭状态，返回公开摘要及固定提示。服务端不根据具体设施、方位或故障描述增删建议。用户自行核对，选择关注或继续新建。系统不会自动合并或拦截提交。
4. 首次检查使用助手区的区域和原文。采用草稿后，位置变更会清除旧建议。再次检查时，仅当助手原文和区域仍与已采用的报修一致，才附加表单位置。页面区分未推荐与查重不可用，两种情况下都能在新窗口查看本区域未关闭工单。草稿与手动提交各自可用。

后端须显式配置服务地址、模型和密钥才会发出请求。服务从 `FIXHERE_AI_BASE_URL` 构造 Chat Completions 地址，可填写含版本的基地址或完整 `/chat/completions` 路径。远程地址要求 HTTPS，不能包含账号、查询参数或片段。校内演示使用 `https://agi.tongji.edu.cn/v1/chat/completions`。请求使用 Bearer 认证、非流式 JSON，要求 `choices` 仅含一项，读取 `choices[0].message.content` 作为业务输出。若网关拒绝请求、超过时限或结果校验失败，相应建议不可用，系统不会切换到其他供应商。

- 仅在上述同济地址使用 `DeepSeek-V4.1-Flash` 时发送 `chat_template_kwargs.thinking=false`，请求关闭额外推理。查重的 `max_tokens` 为 128 加每条实际候选 64，草稿为 2048。仅逐项查重另设 `temperature=0`。若返回 `finish_reason`，只接受 `stop`。同一输入仍可能产生不同判断。
- 草稿和查重并行发起，共用一次 `FIXHERE_AI_TIMEOUT` 等待时限，默认 25 秒，最长 60 秒。响应头、正文、解码与业务校验共用截止时间，非 200 状态直接结束该项。保留另一项按时完成的建议，不自动重试。没有候选时跳过查重请求。调试日志的分段耗时以毫秒计，未完成的阶段记作 -1。见 [B-TST-014](docs/ai4se/B-TST-014-reporting.md)。
- 页面等待 8 秒后可选择“停止等待”，65 秒后仍未收到响应会自动结束本次等待。编辑、停止等待或提交后均忽略迟到的建议。终止浏览器等待无法保证上游取消已经受理的请求。

### 在独立演示中试用

先按 [README](README.md#成员-b-独立演示) 登录。在同一会话中调用 `GET /api/v1/reports/options`，从 `areas`、`categories` 选择 ID。以下 UUID 对应演示目录的图书馆和公共照明。写请求使用 `Content-Type: application/json` 并携带上面的 CSRF 请求头。

**提交报修** 直接向 `POST /api/v1/tickets` 发送下列内容，无需先调用 AI。

```json
{
  "areaId": "7c0a7c60-6dde-3cf7-9f4a-301a475c2330",
  "categoryId": "73b82741-b33c-36ad-85a9-794c0ffc211c",
  "locationText": "二楼东区阅览室",
  "originalDescription": "昨天下午开始，二楼东区靠窗的第二盏灯一直闪烁，影响自习。",
  "description": "二楼东区阅览室靠窗第二盏灯持续闪烁，影响自习。",
  "title": "二楼东区阅览室灯管闪烁",
  "priority": "NORMAL"
}
```

界面只提供一个故障描述输入框。手工报修将当前输入同时写入 `originalDescription` 与 `description`；采用 AI 后，前者保留该次助手原文，后者默认填入草稿整理后的描述，用户可在唯一描述框继续编辑，编辑不覆盖原文。`draft.description` 为必填非空字符串，最多 5000 字；缺失、空白、超长或类型错误的描述使草稿整体无效，按 AI 降级处理；不再因个人信息正则、普通故障词或 `[已隐去]` 等文字拒绝草稿（对应 [Issue #17](https://github.com/l-library/fixhere/issues/17)）。

成功后从 201 响应读取 `id` 和 `status`（初始为 `UNCLAIMED`）。详情使用 `GET /api/v1/tickets/{id}`，评论使用 `GET /api/v1/tickets/{id}/comments?page=0&size=20`。补充说明用 `POST /api/v1/tickets/{id}/comments`，请求体如 `{"content":"靠窗第二盏灯仍在闪烁。"}`。

**可选助手** 需要建议时，在提交前向 `POST /api/v1/reports/assistance` 发送下列内容。

```json
{
  "areaId": "7c0a7c60-6dde-3cf7-9f4a-301a475c2330",
  "locationText": "二楼东区阅览室",
  "originalDescription": "昨天下午开始，二楼东区靠窗的第二盏灯一直闪烁，影响自习。"
}
```

响应包含 `available`、可空的 `draft` 和 `locationHint`、`matches` 列表及 `matchingAvailable`。`draft` 含 `title`、`description`、`categoryId`、`locationText`；其中整理后的 `description` 必须非空且不超过 5000 字。界面从独立的助手输入区发起请求，不要求主表单预填；采用草稿时将整理后的描述、助手原始描述（仅内部保留）、区域及建议标题、类别、地点写入主表单，未采用不改动主表单。查重不可用时不能将空列表解释为没有重复。点击关注后使用 `matches[].ticket.id`，不授予本人详情权限。

## 通用约定

- 路径前缀 `/api/v1`，JSON 字段 `camelCase`，枚举值使用稳定英文标识。
- 资源标识 UUID；时间使用 ISO 8601（推荐 `Z`），持久化使用 PostgreSQL `timestamptz`，按 UTC 处理。
- 成功直接返回资源或分页对象，不使用通用 `{code,message,data}` 包装。
- 列表约定 `page` 从 0 开始，`size` 默认 20、最大 100；后续实现必须验证范围。分页响应使用明确 DTO：`items/page/size/totalElements/totalPages`，不直接暴露 JPA Page 或 Entity。
- 创建通常返回 201；无响应体的成功操作返回 204。错误使用真实 HTTP 状态，禁止统一返回 200。
- 不接收前端指定的操作者身份或可信权限；身份来自服务端 Session，业务范围由后端检查。
- Session Cookie 为 HttpOnly、SameSite=Lax，HTTPS 部署必须开启 Secure；有状态写操作必须验证 CSRF。不能用关闭 CSRF 或放开跨域来解决接入问题。

## 错误

使用 `application/problem+json`（Problem Details），包含 `type/title/status`，按需包含 `detail/instance`，增加稳定的 `code`。报修表单校验提供 `errors` 数组，每项含 `field/code/message`；不回传密码、原始异常或敏感 rejectedValue。

当前未登录访问受限路径：

```json
{
  "type": "about:blank",
  "title": "Unauthorized",
  "status": 401,
  "detail": "The request is not permitted.",
  "instance": "/api/v1/tickets",
  "code": "AUTHENTICATION_REQUIRED"
}
```

当前还实现 `ACCESS_DENIED`、框架 HTTP 错误的 `HTTP_<status>`、兜底 `INTERNAL_ERROR`。报修已使用下表中 400、401、403、404 对应的业务码，文字流转与上传按下表使用对应业务码。

| 状态 | 场景 | 业务码 |
| --- | --- | --- |
| 400 | 字段格式或引用无效 | `VALIDATION_FAILED` |
| 401 | 未登录或会话失效 | `AUTHENTICATION_REQUIRED` |
| 403 | 职责或区域/类别范围不符 | `ACCESS_DENIED` |
| 404 | 资源不存在；必要时隐藏无权得知的资源 | `RESOURCE_NOT_FOUND` |
| 409 | 已被领取 | `TICKET_ALREADY_CLAIMED` |
| 409 | 工单状态不允许当前操作，或区域/类别停用使现有工单流程不可执行 | `INVALID_TICKET_STATE` |
| 409 | 在办数量达到限制 | `ACTIVE_TICKET_LIMIT_REACHED` |
| 409 | 操作基于旧工单版本 | `STALE_TICKET_VERSION` |
| 409 | 所需行锁超时或死锁，整个事务回滚 | `TICKET_LOCK_CONFLICT` |
| 413/415 | 文件大小/格式不符 | `UPLOAD_TOO_LARGE` / `UNSUPPORTED_FILE_TYPE` |

业务权限、状态、AI 和上传规则统一见 [SRS](docs/SRS.md)，下方只约定接口边界与字段。

A/C 的身份、配对范围授权、在办上限、行锁协议及接入路径见 [A/C 协作契约](docs/ac-contract.md)。该契约已由用户确认并纳入 SRS 0.4；A/B/C 的维修闭环接入与自动检查已实现，C 已接入结果附件绑定与下载及站内到期提醒，尚未经人工验收；具体业务规则仍以 SRS 为准。

<a id="拟议工单契约srs-03尚未实现"></a>

<a id="工单契约srs-03"></a>

## 工单契约（SRS 1.1）

以下路径均相对于 `/api/v1`。职责与限制以 [SRS](docs/SRS.md) 为准，B 的报修与下表 C 流转接口均已实现。字段以 OpenAPI 为准。报修、评论和维修结果已按 [ac-contract](docs/ac-contract.md) §10 共用附件绑定与工单范围下载。

### 请求与响应

- **创建请求**：`areaId`、`categoryId`、`title`、`originalDescription`、`description`、`locationText` 必填；`attachmentIds` 可省略，默认空列表，按附件契约接受 0–5 个本人上传且尚未绑定的文件 ID。`priority` 可选 LOW / NORMAL / HIGH，省略或 null 为 NORMAL，未知值拒绝；SUBMITTED 事件记录实际初始值。身份、状态、版本和时间仍由后端设置，不允许客户端赋值。
- **TicketState**：`id`、`status`、`priority`、`assigneeId`、`pendingRepairResultId`、`version`、`updatedAt`；可空 ID 以 null 表达。
- **TicketDetail**：包含 SRS 4.1 的工单字段、可空 `firstReminderAt`、报修 `attachmentIds` 和可空 `pendingRepairResult`；另返回 `reporterName`、`assigneeName`、`areaName`、`categoryName`。当前结果包含 `id/ticketId/submittedById/submittedByName/description/createdAt/attachmentIds`；历史结果、事件和评论独立分页。
- **TicketListItem**：`id/title/areaId/categoryId/status/priority/assigneeId/version/createdAt/updatedAt/firstReminderAt` 及 `areaName/categoryName`，用于已有完整业务访问权限的列表；`firstReminderAt` 语义与详情相同。
- **TicketSummary**：`id/areaId/categoryId/status/priority/createdAt/updatedAt` 及 `title/description/locationText`、`areaName/categoryName`、`following`。三个公开文本字段原样返回，不做规则脱敏；不返回报修人/处理人 ID 或显示名等人员字段、原始描述、沟通、附件 ID 和内部事件。有效账号均可读该公开投影；完整详情、评论、事件及附件继续验证原有业务权限，关注不扩大权限。
- **RepairResult** 和 **TicketEvent** 的字段见 SRS 4.2，另返回各自身份显示名：`RepairResult.submittedByName`、`TicketEvent.actorName/previousAssigneeName/assigneeName`。评论返回 `id/ticketId/authorId/authorName/content/createdAt/attachmentIds/mine`。显示名取账号当前 `display_name`，缺失账号回退为“未知用户”；仅满足完整业务访问权限的用户可读取这些记录。

维修页面入口为 `/maintenance/pool`、`/maintenance/assigned`、`/maintenance/managed`、`/maintenance/tickets/{id}`；报修人可从本人详情进入验收。`GET /tickets/assignee-options?areaId=...&categoryId=...&page=0&size=20` 返回本区域管理员可选的分页 `id/displayName`，候选不保证有剩余名额，写入时重新校验。

所有流程写操作携带 `expectedVersion`，与当前工单 `version` 匹配后执行；创建、追加评论、关注不使用该字段。评论和关注不推进工单核心版本。验收还须匹配当前 `pendingRepairResultId`，避免对上一轮结果操作。版本检查不是创建请求幂等保证，也不替代人员级数量约束。

### 接口与主责

| 方法与路径 | 主责 | 请求或查询 | 成功响应 |
| --- | --- | --- | --- |
| POST `/tickets` | B | 创建请求 | 201 TicketDetail |
| GET `/tickets/mine` | B | 仅自己的报修；列表参数 | 200 分页 TicketListItem |
| GET `/tickets/{id}` | B，C 协作 | 自己的工单、账号仍有效的历史处理人，或具有区域/类别等业务访问权限 | 200 TicketDetail |
| GET `/tickets/pool` | C | 合资格的 UNCLAIMED 工单；列表参数 | 200 分页 TicketListItem |
| GET `/tickets/assigned` | C | 当前处理人为自己；列表参数 | 200 分页 TicketListItem |
| GET `/tickets/managed` | C | 本人管理区域；列表参数 | 200 分页 TicketListItem |
| POST `/tickets/{id}/claim` | C | `expectedVersion` | 200 TicketState |
| POST `/tickets/{id}/assignments` | C | `assigneeId/reason/expectedVersion`；待领取时指派，处理中时转派 | 200 TicketState |
| POST `/tickets/{id}/repair-results` | C | `description/expectedVersion`，可选 `attachmentIds` | 201 TicketState，另含 `repairResultId` |
| GET `/tickets/{id}/repair-results` | C | 完整业务访问权限；分页 | 200 分页 RepairResult |
| POST `/tickets/{id}/acceptance` | C | `repairResultId/decision/expectedVersion`；按规则提供 `reason` | 200 TicketState |
| PATCH `/tickets/{id}/priority` | C | `priority/expectedVersion`，可选 `reason`；仅本区域管理员可改未关闭工单 | 200 TicketState |
| GET `/tickets/{id}/events` | C | 完整业务访问权限；分页 | 200 分页 TicketEvent |
| GET `/tickets/{id}/comments` | B | 完整业务访问权限；分页 | 200 分页 Comment |
| POST `/tickets/{id}/comments` | B | `content`，可选 `attachmentIds`；验证评论资格 | 201 Comment |
| GET `/tickets/{id}/attachments/{fileId}` | C | 完整业务访问权限；文件须绑定到该工单下的任一对象 | 200 图片字节，媒体类型按存储元信息，`Content-Disposition` 使用原始文件名 |
| PUT / DELETE `/tickets/{id}/follow` | B | 当前账号关注/取消关注，可访问公开摘要即可 | 204，无响应体 |
| GET `/ticket-summaries` | B | 公开摘要列表；列表参数 | 200 分页 TicketSummary |
| GET `/ticket-summaries/{id}` | B | 公开摘要详情 | 200 TicketSummary |
| GET `/reminders` | C | 当前账号可见的到期提醒；分页参数 | 200 分页 Reminder |

`decision` 仅为 ACCEPT / REJECT。指派、转派和退回原因必填；管理员验收通过依据必填；优先级调整原因可空。所有写接口仍要求 Session 与 CSRF。关注不授予完整详情或验收权限；不提供通用修改状态或已提交报修字段的 PATCH 接口。

原处理人账号仍有效时，在转派或撤销维修资格后保留该单历史访问权，覆盖完整详情、结果、事件、评论和受控附件（通过 `GET /tickets/{id}/attachments/{fileId}`）；该路径不额外授予写权限，B/C 及文件模块须复用同一判断。账号封禁后本人及旧 Session 均被拒绝，但不要求原处理人/结果提交人仍有效才能由其他有权限人员转派或验收。

创建、领取、指派/转派、提交维修结果和验收通过/退回均要求区域与类别有效。任一引用停用时，新报修返回 400 VALIDATION_FAILED，现有工单分配/流转返回 409 INVALID_TICKET_STATE，并安全说明停用原因；不改变已有状态、处理人、待验收指针或在办计数。停用不阻止有权限者查看历史，非流程操作仍按原规则执行。

所有流转写入会按协作协议获取行锁，并在锁后重查身份、资格与版本。锁等待最多 5 秒，超时返回 409 `TICKET_LOCK_CONFLICT`；不自动重放写请求，客户端应保留输入、刷新后核对。结果提交返回的 `repairResultId` 指向新结果，其余流转返回该附加字段为 null；版本与更新时间来自事务内 flush 后的工单。重复设置相同优先级仍生成一条操作事件并推进版本。

历史结果、事件和评论默认按 `createdAt`（事件为 `occurredAt`）升序、ID 升序分页，不套用工单优先级排序。

### 到期提醒（SRS 0.4，已实现，待人工验收）

`GET /reminders?page=0&size=20` 需要有效 Session，返回当前账号可见的到期提醒分页，分页参数沿用统一约定。提醒按数据库当前时间与工单阶段动态计算，不落提醒记录，不改变工单。区域或类别停用的工单不返回。

- **Reminder**：`ticketId/title/areaName/categoryName/status/stageStartedAt/firstReminderAt/lastReminderAt/nextReminderAt/repeatMinutes`。
- **阶段起点**：待领取为工单提交时间；处理中为最近一次 `CLAIMED/ASSIGNED/REASSIGNED/REJECTED` 事件时间，缺失时回退提交时间；待验收为当前待验收结果的提交时间。
- **阈值与重复**：待领取 `firstReminderAt = stageStartedAt + 1 小时`、`repeatMinutes = 60`，对象为本区域管理员；处理中 `+ 4 小时`、`120` 分钟，对象为当前处理人与本区域管理员；待验收 `+ 24 小时`、`1440` 分钟，对象为报修人与本区域管理员。同一人因多重职责只显示一次。
- **列表语义**：仅返回 `firstReminderAt <= now` 的记录，按 `firstReminderAt asc, id asc` 排序；`lastReminderAt` 为不晚于当前时间的最近一次计划提醒，`nextReminderAt = lastReminderAt + repeatMinutes`。首次到期前、换阶段或关闭后不再命中；撤权、账号停用或引用停用在下一次读取时按最新权限与引用状态过滤。
- **工单投影**：`TicketListItem` 与 `TicketDetail` 的 `firstReminderAt` 与提醒列表共用阶段起点与阈值，不要求已到期或当前账号属于提醒对象，也不扩大访问权限。尚未到时间时返回未来时间；已关闭或区域/类别停用时返回 null。前端据此展示首次提醒时间与后续重复频率；阶段规则说明来自 SRS FR-11，不另设接口。
- **站内入口**：页面 `/maintenance/reminders` 展示当前账号的到期提醒，列表上方展示三阶段规则与对象，条目展示提醒对象；顶部提醒标记以 `GET /reminders?page=0&size=1` 的总数显示；登录后页头首次加载并在上次请求结束约 60 秒后刷新。未到期工单不进入列表，空态说明仅列出达到提醒时间的工单。会话失效或拒绝访问（401/403）时清除旧计数并停止本轮查询，网络故障时清零并稍后重试。不发送邮件、短信或后台推送。

### 附件绑定与下载（已实现，待人工验收）

- **写入入口**：仅 `POST /tickets`、`POST /tickets/{id}/comments`、`POST /tickets/{id}/repair-results` 接受 `attachmentIds`；缺省或空数组表示无附件，领取、指派/转派、优先级和验收不接受附件。每次写入最多 5 个不重复的 UUID，合计字节数按 `stored_file.size_bytes` 不超过 100 MiB。文件必须存在、由当前操作者上传且尚未绑定；否则返回 400 `VALIDATION_FAILED`，上传者不符返回 403 `ACCESS_DENIED`。单张 50 MiB 与 JPEG/PNG/WebP 实际内容校验在 `POST /files` 完成，绑定时不重复解码。
- **事务与投影**：绑定与业务写入在同一事务内完成，锁顺序为现有配置 → 账号 → 区域 → 类别 → 工单，再按 fileId 升序锁定 `stored_file` 行；任何失败整单回滚，已上传文件保持未绑定可重新选用，锁超时沿用 409 `TICKET_LOCK_CONFLICT`。`TicketDetail.attachmentIds` 返回绑定到该工单本身的附件，`Comment.attachmentIds` 与结果 `attachmentIds` 返回各自附件，均按 `created_at, file_id` 升序；其他投影不出现附件 ID。上传仍为独立 `POST /files`；AI 草稿/查重不读写附件，也不阻止无附件提交。共享关联表 `fixhere.ticket_attachment` 由 C 通过 V5 迁移维护，A 提供文件元信息、绑定性校验与受保护字节。A 侧的 `requireBindable` / `bindFiles` / `requireBoundFile` 与 C 侧维修结果绑定/下载已落地（见 [A-IMP-001](docs/ai4se/A-IMP-001-attachment-binding.md)、[C-IMP-005](docs/ai4se/C-IMP-005-repair-attachments.md)）。B 的报修和评论也复用 `TicketAttachments.bind` 和同一下载接口，见 [B-DES-001](docs/ai4se/B-DES-001-reporting.md)。
- **下载与权限**：`GET /tickets/{id}/attachments/{fileId}` 复用完整业务访问权限（报修人、当前处理人、本区域管理员、合资格维修人员及账号仍有效的历史处理人）；文件须已绑定到该工单下的工单、评论或维修结果，否则统一返回 404 `RESOURCE_NOT_FOUND`，不区分不存在与无权访问。只有关注权限的账号、无关账号、无工单权限的系统管理员及已封禁账号不能通过工单接口下载。历史查看不授予写权限。前端只通过工单下载路径展示工单附件。通用 `GET /files/{id}` 仍按上传者、系统管理员或当前地图的原有规则授权，见[附件契约](docs/ac-contract.md#103-读取与下载)。
- **历史保留**：每条维修结果独立保存其附件，退回再提交不覆盖旧结果及旧附件；转派、撤权、封禁不删除附件或绑定关系，区域/类别停用仅按既有规则冻结流程写入。已绑定文件不计入未绑定配额、不参与清理；未绑定文件的 7 天保留与账号级 20 张/200 MiB 配额见 [SRS 1.0 §4.3](docs/SRS.md) 与 `POST /files/cleanup`。

### 工单列表参数

适用于 mine、pool、assigned、managed 和 ticket-summaries：

| 参数 | 语义 |
| --- | --- |
| `page` / `size` | 沿用上方统一分页约定 |
| `priority` | 逗号分隔的 LOW / NORMAL / HIGH，多选取并集 |
| `status` | 逗号分隔的四种工单状态，多选取并集 |
| `areaId` / `categoryId` | 逗号分隔的有效 UUID，多选取并集 |
| `createdFrom` / `createdTo` | 可选 UTC 时间，范围为起点包含、终点不包含；同时提供时起点须早于终点 |
| `sort` | 可重复的 `字段,asc` 或 `字段,desc`；字段白名单为 priority、createdAt、updatedAt |

不同筛选条件取交集。省略 sort 时默认为 `sort=priority,desc&sort=createdAt,asc`；优先级按 HIGH > NORMAL > LOW 比较。按传入 sort 顺序比较，最终追加 `id,asc` 稳定排序；不能把任意字段或表达式传入数据库排序。

非法枚举、UUID、分页/时间范围或排序参数返回 400 VALIDATION_FAILED。始终先取当前账号的授权集合再筛选，pool 等固定视图约束与筛选取交集，不能用参数切换或扩大权限。
