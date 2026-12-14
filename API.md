# API 约定

## 实际入口

| 入口 | 当前行为 |
| --- | --- |
| `GET /api/v1/system/status` | 无需登录，返回骨架标识，不查询业务数据 |
| `GET /api/v1/openapi` | Springdoc 生成的 OpenAPI JSON |
| `GET /api/docs` | 重定向至 `/api/swagger-ui/index.html` |
| `GET /actuator/health/readiness` | 内部健康检查，包含 PostgreSQL 连通性；Nginx 不对外代理 |

当前分支已开放下方报修接口。正式登录、上传、地图和维修流程仍待接入，其他路径默认拒绝。已实现的接口结构以生成的 OpenAPI 为准。

状态响应示例：

```json
{"name":"FixHere","apiVersion":"v1","stage":"SKELETON"}
```

## 成员 B 评审接口

路径前缀为 `/api/v1/reports`。登录后从 `GET /csrf` 获取 `headerName` 与 `token`，在同一会话的每个 POST / PUT 中按返回的请求头名称发送令牌。账号标识只能来自服务端。目录未接入时业务请求返回 503 `DIRECTORY_UNAVAILABLE`。

| 请求 | 数据边界 |
| --- | --- |
| `GET /options` | 有效区域和类别的 ID 及名称。区域背景不返回前端。 |
| `POST /api/v1/reports`（前缀本身） | 创建待领取工单，保留原始描述，同步写入提交事件。201 返回本人工单。 |
| `GET /mine`、`GET /mine/{id}` | 本人分页列表、详情与沟通。访问他人工单和不存在的工单均返回 404。 |
| `POST /mine/{id}/comments` | 只向自己的工单补充文字，201 返回评论。状态不变。 |
| `PUT /following/{id}`、`GET /following` | 重复关注返回 204。分页摘要仅含工单 ID、区域名称、类别名称、状态及提交时间。 |
| `POST /assistance` | 按需请求建议，不写入工单。失败时 `available=false`，单独查重失败时 `matchingAvailable=false`，有效草稿仍可采用。 |

当前联调暂按同一区域未关闭工单查重，先按地点、故障特征及时间排序，最多发送 20 份候选摘要。模型只能引用本次请求的候选及类别下标。查重结果可能遗漏或误报，不能拦截提交。候选摘要不含他人工单原文。当前输入和区域说明采用规则脱敏，仍请避免填写个人信息。

后端须显式配置服务地址、模型和密钥才会发出请求。服务从 `FIXHERE_AI_BASE_URL` 构造 Chat Completions 地址，可填写含版本的基地址或完整 `/chat/completions` 路径。远程地址要求 HTTPS，不能包含账号、查询参数或片段。校内演示使用 `https://agi.tongji.edu.cn/v1/chat/completions`。请求使用 Bearer 认证、非流式 JSON，仅读取 `choices[0].message.content` 作为业务输出。若网关拒绝请求、超过时限或结果校验失败，相应建议不可用，系统不会切换到其他供应商。

### 在独立演示中试用

先按 [README](README.md#成员-b-独立演示) 登录。在同一会话中调用 `GET /api/v1/reports/options`，从 `areas`、`categories` 选择 ID。以下 UUID 对应演示目录的图书馆和公共照明。写请求使用 `Content-Type: application/json` 并携带上面的 CSRF 请求头。

**提交报修** 直接向 `POST /api/v1/reports` 发送下列内容，无需先调用 AI。

```json
{
  "areaId": "7c0a7c60-6dde-3cf7-9f4a-301a475c2330",
  "categoryId": "73b82741-b33c-36ad-85a9-794c0ffc211c",
  "locationText": "二楼东区阅览室",
  "originalDescription": "昨天下午开始，二楼东区靠窗的第二盏灯一直闪烁，影响自习。",
  "title": "二楼东区阅览室灯管闪烁"
}
```

成功后从 201 响应读取 `id` 和 `status`（初始为 `UNCLAIMED`）。调用 `GET /api/v1/reports/mine/{id}` 读取 `ticket` 和 `comments`。补充说明用 `POST /api/v1/reports/mine/{id}/comments`，请求体如 `{"text":"靠窗第二盏灯仍在闪烁。"}`。

**可选助手** 需要建议时，在提交前向 `POST /api/v1/reports/assistance` 发送下列内容。

```json
{
  "areaId": "7c0a7c60-6dde-3cf7-9f4a-301a475c2330",
  "locationText": "二楼东区阅览室",
  "originalDescription": "昨天下午开始，二楼东区靠窗的第二盏灯一直闪烁，影响自习。"
}
```

响应包含 `available`、可空的 `draft` 和 `locationHint`、`matches` 列表及 `matchingAvailable`。采用草稿时只更新标题、类别及地点，保留原始描述。查重不可用时不能将空列表解释为没有重复。点击关注后使用 `matches[].ticket.id`，不授予本人详情权限。

### 与 SRS 0.2 目标接口的差异

下表省略 `/api/v1`。左列可在本分支试用。中列是主分支拟议契约，合并前按 [#3](https://github.com/l-library/fixhere/issues/3) 与 A、C 对齐。

| 本分支 | 目标 | 待对齐事项 |
| --- | --- | --- |
| `POST /reports` | `POST /tickets` | 标题改为必填，加入正式描述 `description`、附件，复用共享工单模型、优先级、版本和提交事件。 |
| `GET /reports/mine` | `GET /tickets/mine` | 目前按创建时间倒序，仅支持 `page`、`size`。补齐列表投影、筛选及排序。 |
| `GET /reports/mine/{id}` | `GET /tickets/{id}` 和 `GET /tickets/{id}/comments` | 目前只有本人详情，附完整评论。需按业务权限读取并将评论拆为独立分页。 |
| `POST /reports/mine/{id}/comments` | `POST /tickets/{id}/comments` | 目前仅本人补充文字。字段 `text` 迁至 `content`，补充角色、状态校验与附件。 |
| `PUT /reports/following/{id}` | `PUT` 和 `DELETE /tickets/{id}/follow` | 增加取消关注。 |
| `GET /reports/following` | `GET /ticket-summaries` 和 `GET /ticket-summaries/{id}` | 当前只列已关注工单，需补充摘要检索、详情和关注筛选约定。 |
| `GET /reports/options`、`GET /reports/csrf`、`POST /reports/assistance` | 待确认 | 与 A 对齐会话及目录来源，保留助手与提交分离的交互。 |

本分支与 [#2](https://github.com/l-library/fixhere/pull/2) 都使用 Flyway V2 创建 `ticket`、`ticket_event`，请分库试用。合并前由 C 维护共用模型，B 接入该模型并协调评论与关注的迁移编号。只更改版本号仍会重复建表。

## 后续接口统一遵循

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

当前还实现 `ACCESS_DENIED`、框架 HTTP 错误的 `HTTP_<status>`、兜底 `INTERNAL_ERROR`。报修接口已使用下表中的 400、401、403、404，以及目录未接入时的 503 `DIRECTORY_UNAVAILABLE`。其他业务码待实现。

| 状态 | 场景 | 拟议业务码 |
| --- | --- | --- |
| 400 | 字段格式或引用无效 | `VALIDATION_FAILED` |
| 401 | 未登录或会话失效 | `AUTHENTICATION_REQUIRED` |
| 403 | 职责或区域/类别范围不符 | `ACCESS_DENIED` |
| 404 | 资源不存在；必要时隐藏无权得知的资源 | `RESOURCE_NOT_FOUND` |
| 409 | 已被领取 | `TICKET_ALREADY_CLAIMED` |
| 409 | 工单状态不允许当前操作 | `INVALID_TICKET_STATE` |
| 409 | 在办数量达到限制 | `ACTIVE_TICKET_LIMIT_REACHED` |
| 409 | 操作基于旧工单版本 | `STALE_TICKET_VERSION` |
| 413/415 | 文件大小/格式不符 | `UPLOAD_TOO_LARGE` / `UNSUPPORTED_FILE_TYPE` |

业务权限、状态、AI 和上传规则统一见 [SRS](docs/SRS.md)，下方只约定接口边界与字段。

## 拟议工单契约（SRS 0.2，尚未实现）

以下路径均相对于 `/api/v1`。职责与限制以 [SRS](docs/SRS.md) 为准，不创建接口空壳；实现后的精确结构由 OpenAPI 生成。

### 请求与响应

- **创建请求**：`areaId`、`categoryId`、`title`、`originalDescription`、`description`、`locationText` 必填；`attachmentIds` 可省略，默认空列表。身份、状态、优先级、版本和时间由后端设置，不允许客户端赋值。
- **TicketState**：`id`、`status`、`priority`、`assigneeId`、`pendingRepairResultId`、`version`、`updatedAt`；可空 ID 以 null 表达。
- **TicketDetail**：包含 SRS 4.1 的工单字段、报修 `attachmentIds` 和可空 `pendingRepairResult`。当前结果包含 `id/ticketId/submittedById/description/createdAt/attachmentIds`；历史结果、事件和评论独立分页。
- **TicketListItem**：`id/title/areaId/categoryId/status/priority/assigneeId/version/createdAt/updatedAt`，用于已有完整业务访问权限的列表。
- **TicketSummary**：`id/areaId/categoryId/status/priority/createdAt/updatedAt` 及可空 `safeSummary`。摘要文本须经脱敏，不直接映射标题或描述；不含报修人/处理人身份、联系方式、原始或正式描述、沟通、附件 ID 和内部事件。
- **RepairResult** 和 **TicketEvent** 的字段见 SRS 4.2；评论返回 `id/ticketId/authorId/content/createdAt/attachmentIds`。仅满足完整业务访问权限的用户可读取这些记录。

所有流程写操作携带 `expectedVersion`，与当前工单 `version` 匹配后执行；创建、追加评论、关注不使用该字段。评论和关注不推进工单核心版本。验收还须匹配当前 `pendingRepairResultId`，避免对上一轮结果操作。版本检查不是创建请求幂等保证，也不替代人员级数量约束。

### 接口与主责

| 方法与路径 | 主责 | 请求或查询 | 成功响应 |
| --- | --- | --- | --- |
| POST `/tickets` | B | 创建请求 | 201 TicketDetail |
| GET `/tickets/mine` | B | 仅自己的报修；列表参数 | 200 分页 TicketListItem |
| GET `/tickets/{id}` | B，C 协作 | 自己的工单或具有区域/类别等业务访问权限 | 200 TicketDetail |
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
| PUT / DELETE `/tickets/{id}/follow` | B | 当前账号关注/取消关注，可访问脱敏摘要即可 | 204，无响应体 |
| GET `/ticket-summaries` | B | 脱敏列表；列表参数 | 200 分页 TicketSummary |
| GET `/ticket-summaries/{id}` | B | 脱敏详情 | 200 TicketSummary |

`decision` 仅为 ACCEPT / REJECT。指派、转派和退回原因必填；管理员验收通过依据必填；优先级调整原因可空。所有写接口仍要求 Session 与 CSRF。关注不授予完整详情或验收权限；不提供通用修改状态或已提交报修字段的 PATCH 接口。

历史结果、事件和评论默认按 `createdAt`（事件为 `occurredAt`）升序、ID 升序分页，不套用工单优先级排序。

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
