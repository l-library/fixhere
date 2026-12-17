# API 约定

## 实际入口

| 入口 | 当前行为 |
| --- | --- |
| `GET /api/v1/system/status` | 无需登录，返回骨架标识，不查询业务数据 |
| `GET /api/v1/openapi` | Springdoc 生成的 OpenAPI JSON |
| `GET /api/docs` | 重定向至 `/api/swagger-ui/index.html` |
| `GET /actuator/health/readiness` | 内部健康检查，包含 PostgreSQL 连通性；Nginx 不对外代理 |

基础设施以外的 `/api/v1/**` 请求要求有效账号的 Session，其他路径默认拒绝。A 已实现登录/Session、账号与职责配置、区域/类别/地图标记、在办上限策略及受控文件上传下载；B 已实现报修、查询、评论、关注和 AI 助手。C 已实现维修流转、维修池/本人处理/区域管理、可指派人员、结果图片附件与工单范围下载、结果/事件历史。生成的 OpenAPI 是已实现接口结构的依据；列表查询参数见本文末尾。不要将内部方法或拟议用例当成现有接口，实现时须与生成文档核对，避免维护两套不一致的规格。

A 已开放（均相对 `/api/v1`）：`GET /auth/csrf`、`POST /auth/login`、`POST /auth/logout`、`GET /auth/me`、`GET/PUT /system/repair-policy`、`GET/POST /accounts`、`PUT /accounts/{id}/enabled`、`PUT /accounts/{id}/duties`、`GET/POST /areas`、`PUT /areas/{id}`、`GET/POST /categories`、`PUT /categories/{id}`、`GET/POST /map`、`GET /markers`、`PUT /areas/{id}/marker`、`POST /files`、`GET /files/{id}`。写操作要求 Session 与 CSRF；账号配置、区域/类别/地图写入要求系统管理职责。登录会轮换 Session ID 并清除旧 CSRF，退出会使 Session 失效；登录/退出后重新获取 CSRF。停用账号的旧 Session 也会被拒绝。图片上传按实际内容识别 JPEG/PNG/WebP，先检查像素上限再解码；损坏内容返回 400 `VALIDATION_FAILED`。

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
| `GET /ticket-summaries`、`GET /ticket-summaries/{id}` | 有效账号可读脱敏摘要。列表加 `following=true` 只看本人关注，默认显示全部。 |

列表、详情和摘要补充 `areaName` 和 `categoryName`。详情返回 `canComment`，评论返回 `mine`，摘要返回 `following`。公开投影返回 `title`、`description` 和 `locationText`，使用与既有 AI 输入一致的规则隐去常见联系方式和身份标识，并做 NFKC 归一化；不再返回固定关键词 `safeSummary`。这不意味着自由文本能被完全匿名化，也不放开完整详情、沟通或附件读取。标题限 100 字，位置 300 字，原始描述、正式描述与评论各 5000 字。工单附件的请求、绑定和下载规则见下方“工单契约”及 [附件契约](docs/ac-contract.md#10-附件绑定与受控下载已确认2026-12-16)。报修和评论可先调用 `POST /files` 上传，再在同一账号下分别提交本次的 `attachmentIds`。省略或传空数组即为纯文字。

### 查重与提示约定

以下是 [Issue #9](https://github.com/l-library/fixhere/issues/9) 的联调口径，对应 [SRS 0.9](docs/SRS.md) 的 FR-07 至 FR-09。成员 B 已指定同区域未关闭工单。其余实现细节留给团队评审，不改变 SRS 的权限和状态规则。

1. 候选与新报修的 `areaId` 相同，且状态为 `UNCLAIMED`、`IN_PROGRESS` 或 `PENDING_ACCEPTANCE`。类别不作硬过滤。按位置全文相等、位置关键词命中、故障关键词命中依次优先，其后按创建时间降序、ID 升序取前 20 条。请求模型前从他人工单提取类别和白名单关键词，排除疑似敏感候选。模型不接收工单 ID、他人原文、评论和附件。当前用户输入和区域说明也会按规则脱敏，仍请避免填写个人信息。
2. `fixhere.ai.complete-decisions` 控制服务端向模型请求的格式。未指定时，仅配置完整的同济网关 `https://agi.tongji.edu.cn/v1/chat/completions` 和 `DeepSeek-V4.1-Flash` 默认开启。可显式设置 `true` 或 `false`。两种格式的业务响应字段一致。下标从 0 开始且只对应本次实际发送的候选。`SAME_LOCATION_AND_FAULT` 提示地点与故障现象相近，`SAME_FIXTURE` 提示可能是同一设施。草稿另行请求。
   - 开启时，每个脱敏候选附带下标 `candidate`，可带固定词汇组成的 `comparison`。模型须在一次请求内独立判断每一项，例如单候选返回 `{"decisions":[{"candidate":0,"decision":"UNKNOWN"}]}`。每个下标恰好出现一次。`UNKNOWN` 表示证据不足，只允许用独立的本地证据补充。`DIFFERENT` 通常阻止补充。仅当同一座区两端反向计数、总排数可靠、换算同排同侧且当前部件异常一致，并通过全部冲突检查时，才允许纠正该否定。
   - 关闭时，模型只列出选中项，例如 `{"matches":[{"candidate":0,"reason":"SAME_LOCATION_AND_FAULT"}]}`。两种格式均拒绝重复、越界、无效枚举和多余字段。逐项模式缺项或收到旧格式时整次查重不可用，不自动切换格式或重试。
3. 后端按分句提取候选的当前故障，区分明确否定、已恢复和正在发生的现象。部件和现象组合使用固定词汇，如“冷水口不出水”“灯架方向偏移”。同一组允许多个匹配。模型返回完整有效的列表后才采用结果并核对冲突。
   - 双方均明确且唯一的楼层、门、分区、房间、方位、灯杆号或同起点同量词的序号不同，会排除相应候选。地下楼层与地上楼层分开比较。计数起点与物理方位分开处理。
   - 位置明确写出同一主体，且分别指向上端或顶端与下端或底端时，本地排除冲突。只写起步处、行进方向、参照物或模糊位置时不据此否决。
   - 位置中有明确设备名或单位的短编号可以作为比较依据，数字前导零不影响比较。位置含多个机号、模糊说法或仅把设备当参照物时跳过机号判断。两组共用座位范围有交集时不据此排除，卫生间隔间序号只比较相同计数起点。普通叙述中的取件码和排队号不作为房间号外发。
   - 通用现象摘要可包含供电中断、显示停滞、输出条纹等固定词汇，并区分间歇出现、曾维修恢复和维修后再发。具体地点的本地比对结果不直接写入对外摘要。
   - 候选摘要可补充受控的部件、现象、触发条件和相对位置，例如“挡板 自行下滑 松手后”和“浅水区 第2级踏步”。明确的参照物如“电梯旁”归入位置。新增线索只用于辅助比较，不单独触发排除或补充。描述和位置各保留最多 12 个去重词，类别另列在描述开头。
   - 本地比对明确的同类标识，或同一房间、同层同区内显式标签与独立标识。只有唯一且可比的同前缀编号不同才据此排除。已知奇数台中的中间与首尾，仅在同楼层且设备对象一致时冲突。相对左右需结合观察方向。逐项模式只传“位置标识不同”“路线同端”等固定关系词，不把候选中的任意标签、读数、地点片段或其摘要值复制进关系字段。
   - 桥面板的序号需结合行进方向和入桥端比较。两处明确写出同一起点、终点时排除不同板号。起终点互换、同一板号且有明确桥头或刚上桥的描述时，按不同入口处理。总板数、桥中位置、模糊或多个序号等情况跳过该项判断。起终点名称只在本地比较，候选摘要只保留受控的位置提示。
   - 灯杆编号支持“第 5 号路灯”“灯杆五号”“路灯杆 05 号”“灯杆编号 005”等表达。只比较明确、唯一的正整数编号，阿拉伯数字限 1 至 3 位。楼号、日期、按顺序数的灯和无法确定的多个编号不作灯杆号使用。灯杆编号不重复作为房间号提取。
   - 区分灯罩破损和照明无法关闭。明确灯罩完好时，与灯罩破损冲突。仅说“外壳完好”时，须同时明确同一灯具无法关闭，且没有其他已识别的故障，才用作排除灯罩破损的依据。正常发光不代表可以正常关灯。编号和灯罩症状相同也不自动补充提示。
   - 核对冷热出水口、明确正常与明确故障的部件，以及“龙头漏水”与“明确否认龙头漏水并说明管道漏水”的冲突。含糊或多义证据不单独构成否决理由。
   - 同起点或双方都未注明起点的排号可直接比较。“倒数”按从后数处理。“从北往南数，第二排”和“第二排（从北数）”均从北侧起算。未知起点（如“从讲台数”）、前后表述矛盾或多种排次会跳过排号比较和排次提示。
   - 起点不同或仅一方标明起点时，只有同一座区、同一计数轴且位置中有可信总排数，才换算排号。前后、左右、南北、东西各为一轴。未注明方向的普通排号只按从前数换算。例如共六排时，倒数第四排对应第三排。总排数缺失、冲突或排号越界时，不以反向排号差异排除匹配。
4. 补充提示只从已发送的候选中选取。超时、未配置、格式错误或任一下标无效时不补充。
   - 逐项模式可用独立证据确认同一对象的故障过程。例如相同设备定位与同一运行阶段的异常同时成立，或同一段路线同端第一件同类设施出现同样的反复变化。对显示停滞，还须核对唯一读数、具体地点以及房间或楼层方位。对闭合冲击和需要手动减缓闭合的描述，须有共同地点、相同入口方向、松手冲击和连接部件垂落等证据。仅缺字段、同类别、同编号、同一楼层或含复查日期都不充分。
   - 可用多条独立证据补充同一组内的多张候选工单。支持核对同区同起点同号隔间的感应失效与手动冲水、同排双座共用供电中断、同室靠窗同侧门闭合冲击、同侧晒台入口对面同一根晾衣杆倾斜、跑道起点或终点弯道消防栓附近的盖板翘动。已识别的不同楼栋、不同道次或相反内外侧会阻止此类补充。
   - 打印条纹需要在纸面同一侧。新报修有明确机号时，对未写机号的候选还要求打印点与靠窗或过道位置一致。该位置同时出现其他机号时不推断缺失机号。
   - 双方均有同一项可区分的具体异常（如显示偏色、输出条纹），且同一具体位置同号设备，或同房间同侧同类设备，才可据此补充。模糊描述、明确维修历史和单独的无响应等宽泛现象不触发该项补充。
   - 本地归一化后的具体地点与定位信息一致，且双方只有一种相同的受支持故障时，可补充多条提示。适用于软管渗漏、柜门打不开、吹风机不加热、指定冷热水口不出水、门开合异响、灯架方向偏移和顶部渗水。柜门还需有一致的计数起点和序号。宽泛地点、未能归属的方位或设备编号、疑似或历史故障不触发这项补充。地点比较只在本地进行。
   - 座板异常回弹和座椅支架松动均要求同一座区、同一排和一致的排内位置（如“靠过道”和“临走道”）。座板正常、仅椅背破损、另有具体座号或同时涉及多个座位时不据此补充。候选摘要只传受控词汇，座区名称的比对在本地完成。
   - 座椅底座发松、支架松动、座椅下方连接地面的螺丝松动均可指向支撑部件故障。只有“坐着晃”或“螺丝松了”时不补充。明确写明支架稳固时，可排除与支架松动冲突的匹配。仅有椅背划痕、询问支架状态或描述另一把椅子时，不能据此认定当前支架稳固。
   - 饮水台开关卡住的原有补充仍限有效空列表和唯一符合的候选。双方都须指向同楼层、同方位门、相同内外标记及左右侧的饮水点，都有开关或龙头卡住且无法出水的表述。
5. 仅返回选中项的协议保留通过核对的模型匹配顺序，逐项协议按实际发送顺序还原匹配，补充项按原候选顺序追加，同一工单只提示一次。返回前按原候选 ID 批量核实区域和未关闭状态，同时读取当前账号的关注标记。前端用 `matches[].ticket` 展示与公开列表、详情一致的脱敏标题、正式描述、具体位置及进度。`reason` 由服务端按原因码生成。原始描述、人员、评论和附件不在匹配结果中。
6. 用户可关注或继续新建。系统不自动合并或改写工单。首次请求只使用助手区的区域和描述，具体位置传空串。采用草稿后，若查重所用的区域、原始描述和位置未变，保留匹配及地点提示。位置变更时清除旧建议。再次点击检查时，仅当助手原文和区域仍与已采用的报修一致，才附上界面显示的具体位置。查重失败时显示不可用，不能解读为没有重复。参见[样本和评价口径](docs/ai4se/evidence/report-duplicates.md)。
   - 仅在 `matchingAvailable` 明确为 `true` 且 `matches` 是数组时展示查重结果。等待中重复点击不追加请求，手动停止后可以重试。草稿和查重各自在解析完成后核对共用截止时间，保留按时完成的部分。
   - 匹配列表超过 20 条，关注目标重复、跨区或已关闭，或展示所需的字段不合法，前端会把本次查重标为不可用。合法空列表仍表示未找到可提示的工单。草稿和人工提交独立可用。

查重客户端要求网关返回恰好包含一个元素的 `choices` 数组。明确表示不确定的地点不在 `PlaceEvidence` 中形成确定位置冲突。`fixhere.ai.general-evidence` 未指定时跟随逐项协议，显式设置后独立生效。该开关只控制候选的受控观察摘要。测试入口可在本机记录虚构样本诊断，业务接口没有原文日志开关。参见 [B-TST-012](docs/ai4se/B-TST-012-reporting.md)。

后端须显式配置服务地址、模型和密钥才会发出请求。服务从 `FIXHERE_AI_BASE_URL` 构造 Chat Completions 地址，可填写含版本的基地址或完整 `/chat/completions` 路径。远程地址要求 HTTPS，不能包含账号、查询参数或片段。校内演示使用 `https://agi.tongji.edu.cn/v1/chat/completions`。请求使用 Bearer 认证、非流式 JSON，仅读取 `choices[0].message.content` 作为业务输出。若网关拒绝请求、超过时限或结果校验失败，相应建议不可用，系统不会切换到其他供应商。

- 仅在上述同济地址使用 `DeepSeek-V4.1-Flash` 时发送 `chat_template_kwargs.thinking=false`，请求关闭额外推理。查重的 `max_tokens` 为 128 加每条实际候选 64，草稿为 2048。仅逐项查重另设 `temperature=0`。若返回 `finish_reason`，只接受 `stop`。两轮校内验证中网关均返回了完整结果，同一输入仍可能产生不同判断。
- 草稿和查重并行发起，共用一次 `FIXHERE_AI_TIMEOUT` 等待时限，默认 25 秒，最长 60 秒。响应头、正文、解码与业务校验共用截止时间，非 200 状态直接结束该项。保留另一项按时完成的建议，不自动重试。没有候选时跳过查重请求。调试日志的分段耗时以毫秒计，未完成的阶段记作 -1。见 [B-TST-011](docs/ai4se/B-TST-011-reporting.md)。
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

界面只提供一个故障描述输入框。手工报修将当前输入同时写入 `originalDescription` 与 `description`；采用 AI 后，前者保留该次助手原文，后者默认填入草稿整理后的描述，用户可在唯一描述框继续编辑，编辑不覆盖原文。`draft.description` 为必填非空字符串，最多 5000 字；缺失、空白、超长、含个人信息或已隐去标记的草稿整体视为无效，按 AI 降级处理（对应 [Issue #17](https://github.com/l-library/fixhere/issues/17)）。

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

## 工单契约（SRS 0.9）

以下路径均相对于 `/api/v1`。职责与限制以 [SRS](docs/SRS.md) 为准，B 的报修与下表 C 流转接口均已实现。字段以 OpenAPI 为准。报修、评论和维修结果已按 [ac-contract](docs/ac-contract.md) §10 共用附件绑定与工单范围下载。

### 请求与响应

- **创建请求**：`areaId`、`categoryId`、`title`、`originalDescription`、`description`、`locationText` 必填；`attachmentIds` 可省略，默认空列表，按附件契约接受 0–5 个本人上传且尚未绑定的文件 ID。`priority` 可选 LOW / NORMAL / HIGH，省略或 null 为 NORMAL，未知值拒绝；SUBMITTED 事件记录实际初始值。身份、状态、版本和时间仍由后端设置，不允许客户端赋值。
- **TicketState**：`id`、`status`、`priority`、`assigneeId`、`pendingRepairResultId`、`version`、`updatedAt`；可空 ID 以 null 表达。
- **TicketDetail**：包含 SRS 4.1 的工单字段、可空 `firstReminderAt`、报修 `attachmentIds` 和可空 `pendingRepairResult`；另返回 `reporterName`、`assigneeName`、`areaName`、`categoryName`。当前结果包含 `id/ticketId/submittedById/submittedByName/description/createdAt/attachmentIds`；历史结果、事件和评论独立分页。
- **TicketListItem**：`id/title/areaId/categoryId/status/priority/assigneeId/version/createdAt/updatedAt/firstReminderAt` 及 `areaName/categoryName`，用于已有完整业务访问权限的列表；`firstReminderAt` 语义与详情相同。
- **TicketSummary**：`id/areaId/categoryId/status/priority/createdAt/updatedAt` 及 `title/description/locationText`、`areaName/categoryName`、`following`。三个公开文本字段须经规则脱敏；不返回报修人/处理人 ID 或显示名、原始描述、沟通、附件 ID 和内部事件。有效账号均可读该公开投影；完整详情、评论、事件及附件继续验证原有业务权限，关注不扩大权限。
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
| PUT / DELETE `/tickets/{id}/follow` | B | 当前账号关注/取消关注，可访问脱敏摘要即可 | 204，无响应体 |
| GET `/ticket-summaries` | B | 脱敏列表；列表参数 | 200 分页 TicketSummary |
| GET `/ticket-summaries/{id}` | B | 脱敏详情 | 200 TicketSummary |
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
- **历史保留**：每条维修结果独立保存其附件，退回再提交不覆盖旧结果及旧附件；转派、撤权、封禁不删除附件或绑定关系，区域/类别停用仅按既有规则冻结流程写入。未绑定文件的清理/保留与累计配额仍待 SRS §9 确认。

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
