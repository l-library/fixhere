# B-IMP-003 用户优先前端界面调整

- 阶段：IMP
- 状态：首轮人工验收未通过；修复及细节调整后，用户已明确确认本轮前端人工审核通过，并授权组织本地提交。未推送或合并
- 关联：[SRS 0.7](../SRS.md) · 首轮本地提交 `3d69184`、`366bdc8`、`a0a70a8`、`3b7f520`、`024c6db`（`feat/user-first-frontend`，未合并 `main`）
- 本轮实现提交：`9de1fb3`（账号范围与中文反馈）、`1f30940`（职责导航与独立提醒）、`a187ba6`（报修地图、独立助手、单一描述、初始优先级与公开故障信息）

> 工具：Pi / DeepSeek V4.1 Flash

## 首轮问题与关键判断

用户从报修人、维修人员和管理员的使用视角提出界面问题：首页偏离报修任务，品牌和导航辨识度不足，管理员与提醒入口缺少统一交互，静态用户名与可点击项难以区分，登录页缺少返回路径，以及免责声明和解释性文案过多。

AI 只读核对后确认问题存在，并补充发现：首页展示工程状态和 API 文档，报修手册与说明过长，空状态引导错误，维修详情和管理员页暴露内部 UUID 与英文职责枚举，地图标记要求输入比例坐标，无权限管理页缺少返回入口。必要操作约束与免责声明应分开处理：保留上传格式/大小、必填和真实权限失败原因，删除安全、责任、隐私和实现保证类说明。

首轮据此调整首页与导航、品牌、登录返回、空状态、人员显示名、中文职责、管理员地图点击/键盘选点和无权限页出口，并移除报修指南。SRS 升至 0.5，新增 AC-20；不新增依赖，不改变状态机或持久化结构。

## 人工验收后的修正

首轮自动检查通过，但用户人工验收发现报修地图缺失、AI 依赖主表单输入、账号范围字段无条件显示、公开故障信息不足以查重，以及优先级、提醒和维修导航、英文登录错误等问题。此前检查管理员地图和既有演示路径，不能证明报修人的实际路径可用；导航布局调整也没有充分区分基础报修与特殊职责。

AI 复核区分了实现问题与需求限制：公开浏览已有区域和类别，但固定关键词无法支撑辨认具体故障；不能选择初始优先级符合旧 SRS，却不符合用户本轮要求。用户进一步确认两项规则变更：

- **公开范围**：所有有效账号可查看标题、正式故障描述、具体位置及进度；继续限制人员身份、联系方式、原始描述、沟通、附件和内部事件。复用既有规则隐去常见联系方式和身份标识，不将自由文本规则脱敏宣称为完全匿名化，不扩大完整详情和受控资源权限。
- **初始优先级**：报修人创建时可选 LOW / NORMAL / HIGH，默认 NORMAL；省略或 null 仍取 NORMAL，非法值拒绝。后续调整仍限本区域管理员。回归发现提交事件仍写死 NORMAL，改为记录工单的实际初始值，保证工单与历史一致。

其余修正沿用现有业务边界：

- 报修页复用当前地图和标记接口，只显示有效区域、已确认且匹配当前版本的合法坐标；点击或键盘选点填写区域。无地图、加载失败或图片失败均不阻断区域列表报修，不从标记推断具体房间。
- AI 入口打开独立区域与问题输入，不要求主表单预填；明确采用才把助手原文、区域和建议字段写入主表单。保留取消请求和过期建议防护，手动提交不依赖 AI。
- 账号范围字段随职责显示，撤销职责同时清除对应授权；提交时再过滤无关范围，避免隐藏旧值继续授权。
- 报修服务、维修工作和系统管理分组；维修入口带图标，子标签按职责展示。提醒移至独立 `/reminders`，兼容原地址，不再附带维修标签；报修人查看维修详情不会被引向维修专用列表。
- 登录及身份/位置请求统一使用中文错误回退，错误密码给出明确中文反馈；后端认证错误也改为中文，不改变认证、CSRF 或账号封禁控制。

本轮将需求升至 0.6，同步接口、验收条件与六张图；没有新增依赖、迁移或业务状态。

## 后续界面细节修正（0.7）

用户基本认可 0.6 修复后，要求去除 AI 入口重复文案、地图名称胶囊遮挡，并支持复杂地图缩放。按钮改为“开始描述”；地图只保留圆点，名称仍通过区域表单及无障碍标签表达，选中状态同时以大小和颜色区分。缩放采用现有图片与原生滚动，不新增地图依赖；圆点随底图定位但不随缩放扩大点击区域，保留键盘选区和滚动、触屏滑动及失败降级。需求升至 0.7，同步 FR-02、AC-20 与图。

用户询问描述双输入的用途后，接受了简化为单一描述的建议，并明确要求移除入口和第二文本框。删除相应编辑状态及样式；手工报修的原始/正式描述均取当前输入，采用 AI 时内部保留助手原文，单一描述框可直接修改正式描述。既有双字段接口与原文保留规则不变，不让用户承担内部模型的管理成本。该项为落实既定用户优先交互的简化，沿用 0.7。

用户后续确认，AI 当前仅整理标题、类别与位置，尚未生成优化后的故障描述；这与原始/正式描述分字段存储是不同能力。按用户要求另建 [Issue #17](https://github.com/l-library/fixhere/issues/17)，记录后续 AI/后端范围和建议验收标准，不纳入本轮前端审核通过范围，也未在本轮实现或关闭。后续实现与自动检查见 [B-IMP-004](B-IMP-004-ai-draft-description.md)，用户已确认本轮修改验收通过，待团队评审。

## 主要产出

- 界面与导航：[App.tsx](../../frontend/src/App.tsx)、[ReportHeader.tsx](../../frontend/src/features/reporting/ReportHeader.tsx)、[MaintenancePage.tsx](../../frontend/src/features/maintenance/MaintenancePage.tsx)、[Reminders.tsx](../../frontend/src/features/maintenance/Reminders.tsx)。首轮首页和登录返回见 [FoundationPage.tsx](../../frontend/src/FoundationPage.tsx)、[LoginPage.tsx](../../frontend/src/features/identity/LoginPage.tsx)、[loginRedirect.ts](../../frontend/src/features/identity/loginRedirect.ts)。
- 报修与公开信息：[ReportMap.tsx](../../frontend/src/features/reporting/ReportMap.tsx)、[ReportForm.tsx](../../frontend/src/features/reporting/ReportForm.tsx)、[ReportRecords.tsx](../../frontend/src/features/reporting/ReportRecords.tsx)、[AccountAdminPage.tsx](../../frontend/src/features/identity/AccountAdminPage.tsx)、[problem.ts](../../frontend/src/api/problem.ts)。
- 共享后端：[ReportDtos.java](../../backend/src/main/java/com/fixhere/tickets/ReportDtos.java)、[ReportService.java](../../backend/src/main/java/com/fixhere/tickets/ReportService.java)、[Ticket.java](../../backend/src/main/java/com/fixhere/tickets/Ticket.java)、[TicketEvent.java](../../backend/src/main/java/com/fixhere/tickets/TicketEvent.java)、[TicketLists.java](../../backend/src/main/java/com/fixhere/tickets/TicketLists.java)、[TicketViews.java](../../backend/src/main/java/com/fixhere/tickets/TicketViews.java)。删除无调用的固定关键词摘要实现与旧测试。
- 契约：[SRS](../SRS.md)、[API.md](../../API.md)、[README.md](../../README.md)、[六张 PUML/SVG](../diagrams/)。首轮提交关联已补入 SRS 0.5 变更行，本轮实现关联已补入 0.6 / 0.7，人工审核状态同步更新。

## 实际验证与局限

0.6 修复验证记录如下；不沿用前一轮从历史测试报告混合汇总的后端 188 项数字。

- 前端：`npm run typecheck`、`npm test -- --reporter=dot`、`npm run build` 通过，13 个测试文件、88 项测试。仍有既存的单 chunk 超过 500 kB 警告，未在本任务中扩展为打包优化。
- 后端：`./mvnw verify` 通过，本次输出为单元/MVC 145 项、PostgreSQL 集成 109 项，均无失败、错误或跳过。覆盖三档初始优先级及提交事件一致性、null 默认、非法值拒绝、公开字段白名单及完整详情/评论/事件/附件的访问限制。
- 浏览器：隔离 Compose 项目 `fixhere-userfirst-recheck`，`npm run test:e2e` 7 项通过。[真实链路测试](../../frontend/e2e/identity-reporting.spec.ts)覆盖上传地图、读取真实图片、键盘选区、手机宽度无横向溢出、高优先级提交、公开故障详情、独立提醒与中文错误密码；[AI 演示测试](../../frontend/e2e/reporting.spec.ts)使用模拟响应验证独立输入、未采用不改表单、采用后提交及跟踪。
- 图：六张 PlantUML 源文件重新生成 SVG。9 张原界面截图更新，新增[桌面报修地图](evidence/reporting-map.png)、[手机报修地图](evidence/reporting-map-mobile.png)、[公开故障详情](evidence/reporting-public-detail.png)。地图与工单均为虚构测试数据；[AI 截图](evidence/reporting-ai.png)不代表真实模型效果。
- 0.7 补充验证：`npm run typecheck`、`npm test -- --reporter=dot`（13 文件、90 项）、`npm run build` 通过。新增缩放上下限、还原与滚动复位测试，以及单一描述的空白校验、失败保留和 AI 原文保留测试；隔离项目 `fixhere-map-polish` 上 E2E 7 项通过，桌面与 390px 宽度均检查实际图片缩放、点位比例不变、点击尺寸不变、键盘滚动与区域选择、页面无横向溢出。E2E 同时确认描述拆分入口及第二文本框已移除。相关截图已更新，受影响图重新生成；仍有既有 chunk 体积警告。提交整理前再次通过前端类型检查、90 项测试和构建，并复跑后端 `./mvnw verify`：单元/MVC 145 项、PostgreSQL 集成 109 项，均无失败、错误或跳过。E2E 记录为此前同一实现的最近一次隔离全量运行，本次提交整理未重复启动。
- 验收与局限：用户已确认本轮前端人工审核通过，不代表整个项目、真实模型效果或生产部署验收通过。AI 描述整理缺口由 Issue #17 后续处理。未调用真实外部模型，未验证真实校园地图和生产账号数据。隔离容器已停止并移除，数据库与上传卷保留；本轮实现已整理为本地提交，未推送或合并。
