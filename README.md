# FixHere

校园设施故障定位与协同维修系统 · [CST3492 Assignment B](docs/AY202627S1-CST3492-Assignment-B.md) · [GitHub 仓库](https://github.com/l-library/fixhere)

**已集成 A 的账号/位置/文件能力、B 的报修工作台与 C 的维修闭环；尚非完整需求交付。** A 提供状态接口、Session 登录与 CSRF、账号与配对范围授权、区域/类别/地图标记、受控上传下载；B 提供报修工作台：登录后可在 `/reports` 新建报修，查看自己的工单、补充说明、浏览脱敏摘要、关注和取消关注，AI 建议可选。已具备安全与错误处理、OpenAPI、数据库迁移及回归测试；C 已提供维修闭环：维修池、指派/转派、结果提交（可附图片）、验收/退回、优先级、站内到期提醒与历史，入口 `/maintenance/pool`。目标需求见 [SRS 0.9](docs/SRS.md)，[原项目方案](docs/项目方案.md)保留为背景。

[独立演示](#成员-b-独立演示) · [接口示例](API.md#报修工作台) · [Issue #3](https://github.com/l-library/fixhere/issues/3) · [PR #4](https://github.com/l-library/fixhere/pull/4) · [报修附件与查重 #14](https://github.com/l-library/fixhere/pull/14)

[新建报修](docs/ai4se/evidence/reporting-form.png) · [AI 草稿与查重](docs/ai4se/evidence/reporting-ai.png) · [采用草稿后核对相似工单](docs/ai4se/evidence/reporting-applied.png) · [我的工单](docs/ai4se/evidence/reporting-mine.png) · [详情与沟通](docs/ai4se/evidence/reporting-detail.png) · [手机端附件](docs/ai4se/evidence/reporting-photos-mobile.png)

以上截图由 [Playwright 测试](frontend/e2e/reporting.spec.ts) 使用虚构工单和模拟模型响应生成；[报修地图](docs/ai4se/evidence/reporting-map.png)、[手机地图](docs/ai4se/evidence/reporting-map-mobile.png)和[公开故障详情](docs/ai4se/evidence/reporting-public-detail.png)来自隔离库的[真实链路测试](frontend/e2e/identity-reporting.spec.ts)，地图及工单均为虚构测试数据。

## 技术结构

单仓库、模块化单体：Java 21 / Spring Boot / Maven Wrapper，React / TypeScript / Vite / Ant Design / Node 24，PostgreSQL / Flyway / JPA validate。具体依赖版本以构建文件和 lockfile 为准。

```text
浏览器 → Vite（开发）或 Nginx（Compose）→ /api → Spring MVC → PostgreSQL
```

- `backend/`：`system` 状态接口与 `config` 基础设施；`identity` 提供 Session 登录、账号/职责/配对范围授权和在办上限策略，`locations` 提供区域、类别、地图与标记，`files` 提供受控上传下载；`tickets` 提供共享工单、报修查询、评论/关注及授权流转事务，`ai` 建议服务。V3 增加评论/关注与查重索引，V4 增加 A 的身份/位置/文件表；创建工单与提交事件在同一事务写入。业务按职责逐步增加，使用 Controller → Service → Repository。
- `frontend/`：中文页面，通过 fetch 请求真实后端；`features/identity` 与 `features/locations` 为 A 的登录与配置界面，`features/maintenance` 为 C 的维修与验收工作台，`features/reporting` 为 B 的报修工作台，`/reports` 下提供新建报修、我的工单、工单摘要和我的关注。不展示伪造业务数据。
- `compose.yaml`：数据库和上传卷持久化；后端不暴露宿主机端口。

## 维修闭环

- 系统管理员可从首页、报修页和管理页顶部进入“账号与职责”“区域与地图”。账号页用中文展示职责，仅在选择对应职责时展示配对维修范围或管理区域，支持创建、启停、替换范围，并配置维修人员在办数量上限；区域页支持新增、修改、清空背景说明，以及在地图上点击或用方向键定位区域标记。非系统管理员打开管理页会看到原因和返回首页入口。系统管理职责本身不授予工单读取或维修权限。
- 维修人员进入 `/maintenance/pool` 领取，或在 `/maintenance/assigned` 提交维修说明与可选图片；区域管理员在 `/maintenance/managed` 指派/转派及调整优先级。报修人在自己的工单详情点击“维修进度与验收”，通过或说明原因退回；每轮结果及其图片与事件独立保留，退回再提交不覆盖旧结果。
- 领取、指派/转派共用真实在办计数，计入处理中和待验收。按配置 → 有序账号 → 区域 → 类别 → 工单行锁协调，锁后重验范围、引用、版本和上限；结果提交人不能自验收，系统管理职责不自动获得工单权限。结果图片先经 `POST /files` 上传，再在提交结果时绑定；沿用单张 50 MiB、最多 5 张且合计 100 MiB 及 JPEG/PNG/WebP 限制。上传或绑定失败会回滚本轮写入并保留文字输入，可清除图片后仅提交文字。
- 详情与历史只在对应结果展示附件，下载复用工单读取权限；关注者、无关账号及停用账号不可下载。系统提供站内到期提醒，入口 `/reminders` 和顶部提醒标记（原 `/maintenance/reminders` 重定向兼容）：待领取提交满 1 小时后每 1 小时提醒本区域管理员；处理中自最近一次领取/指派/转派/退回满 4 小时后每 2 小时提醒当前仍具维修职责及对应区域/类别配对范围的处理人与本区域管理员；待验收自结果提交满 24 小时后每 24 小时提醒报修人与本区域管理员。提醒按当前阶段、权限和有效引用动态计算，提醒页列表上方说明阈值、频率与对象，个人/维修工单列表和详情显示首次提醒时间与后续频率，关闭或停用时有说明，不发送邮件/短信、不持久化通知记录，也不自动关闭工单。
- [Issue #6](https://github.com/l-library/fixhere/issues/6) · [Issue #10](https://github.com/l-library/fixhere/issues/10) · [实现判断与验证](docs/ai4se/C-IMP-005-repair-attachments.md) · [到期提醒验证](docs/ai4se/C-IMP-006-reminders.md) · [交付记录](docs/ai4se/C-DEL-001-delivery.md) · [桌面截图](docs/ai4se/evidence/c-text-workflow-desktop.png) · [手机截图](docs/ai4se/evidence/c-text-workflow-mobile.png)；自动测试不替代人工验收。截图来自隔离库的真实 A/B/C 浏览器测试，使用虚构账号与工单，不调用 AI。

## 报修联调

- [ReportDirectory](backend/src/main/java/com/fixhere/tickets/ReportDirectory.java) 已由 A 的 `IdentityReportDirectory` 适配当前有效账号、区域、类别、维修资格配对和管理区域；系统管理职责不自动扩大工单权限。提交在事务内按[协作契约](docs/ac-contract.md)先锁账号并重验身份，再调用 `lockActiveReferences` 依次锁区域和类别。未登录或账号停用返回 401，生产运行使用真实目录，不再因缺少适配器返回 503。独立演示也通过隔离库中的测试账号与目录行复用这一适配器。
- 保留主分支 [V2](backend/src/main/resources/db/migration/V2__ticket_core.sql) 的工单、维修结果与事件表，[V3](backend/src/main/resources/db/migration/V3__ticket_comments_and_follows.sql) 增加评论、关注及查重索引，[V5](backend/src/main/resources/db/migration/V5__ticket_attachments.sql) 增加共享工单附件绑定表；V4 保留 A 的身份/位置/文件表。文件服务支持 JPEG/PNG/WebP，按实际内容解码并校验像素上限；报修、评论与维修结果按各自权限绑定并读取附件。
- [Issue #9](https://github.com/l-library/fixhere/issues/9) 的报修和补充说明每次最多可附 5 张 JPEG、PNG 或 WebP，单张最多 50 MiB，每次合计最多 100 MiB。图片只在提交时上传，失败可重试或移除后提交文字。有完整工单权限的账号可按需预览和下载，公开浏览及关注可查看经规则脱敏的标题、正式描述、具体位置与进度，不开放人员、沟通或附件。
- **从旧评审版升级** 已执行过 `V2__reporting.sql` 的实验库与共享 V2 不兼容。请保留旧库并另用新库或独立 Compose 项目，例如 `docker compose -p fixhere-v3 --profile app up -d --build --wait`。勿删除卷或改写 Flyway 历史。旧演示请在原启动终端按 Ctrl+C，等待端口释放。新版使用独立目录和数据库，不会迁移或覆盖旧演示数据。如编译目录残留旧报修包或迁移，在 `backend` 执行 `./mvnw clean` 后再构建。
- AI 使用兼容 Chat Completions 的服务。[同济大学信息办](https://nic.tongji.edu.cn/fwzn/kyfw/rgznfwpt.htm)列出了校内服务与可用模型示例。`.env.example` 预填 `https://agi.tongji.edu.cn/v1`、`DeepSeek-V4.1-Flash` 和 25 秒超时，实际可用模型以本人的校内账号为准。密钥 `FIXHERE_AI_API_KEY` 只交给后端。后端仅在地址、模型和密钥全部配置时才调用 AI，缺少其中任一项时仍可手动报修。[API 约定](API.md)说明了查重边界。
- 上述同济配置默认一次请求判定全部候选，逐项校验后再提示。其他服务默认沿用仅列匹配项的格式。Spring 参数 `fixhere.ai.complete-decisions` 控制协议，`fixhere.ai.general-evidence` 控制受控观察摘要，未指定时跟随协议。显式将两项设为 `false` 可恢复原格式及摘要。查重不可用时仍可手动提交，不会自动合并工单。

报修页使用圆点选择当前地图的已确认区域，可放大、缩小、还原，放大后通过原生滚动查看；没有地图或地图失败仍可用区域列表报修。AI 入口使用独立输入区，采用草稿前不改变主表单。AI 草稿可整理标题、类别、位置和故障描述；明确采用后整理后的描述填入唯一描述框，用户可继续编辑，内部保留该次助手原文。草稿质量待人工验收，结构校验和降级由自动测试覆盖。创建可选低/普通/高优先级，默认普通；提交后仍由本区域管理员调整。维修工作与报修服务分组，工作标签按职责显示，提醒独立展示。

### 成员 B 独立演示

本地联调可在 macOS 或 Linux 上运行[测试入口](backend/src/test/java/com/fixhere/demo/LocalDemo.java)。需要 Java 21、Node 24、Python 3.10+ 及 PostgreSQL 17 命令行工具，先在 `frontend` 下执行 `npm ci`。以下命令在仓库根目录执行。演示现在使用真实 A 表与授权目录；尚未补齐 A 引用的旧实验库不能直接应用 V4，请保留原库，改用新的隔离环境，不要清库或改写迁移历史。

1. 运行 `python3 scripts/demo.py`，依赖已缓存时可追加 `--offline`。入口使用 Maven 测试类路径，自动创建独立数据库和演示密码，默认完全关闭模型调用。
2. 打开 [本机登录页](http://127.0.0.1:15173/login)，用户名为 `demo`，随机密码保存在本机 `.demo-v3/login.txt`。只填写虚构报修内容。前端、接口、独立数据库分别在 127.0.0.1 的 15173、18081、55439 端口运行。测试入口将演示账号和地点写入隔离库的真实 A 表，工单保存到 `fixhere_b_demo_v3`；正式应用不自动装载演示数据。
3. 另开终端运行 `python3 scripts/check_demo.py --manual`。脚本新增一张虚构报修，检查登录、CSRF、提交、沟通、关注、取消关注和 AI 降级。按 Ctrl+C 或另运行 `python3 scripts/demo.py --stop` 正常退出。重启后运行 `python3 scripts/check_demo.py --verify-only` 复查原工单，不新增记录。
4. 如需校内实测，先停止当前演示。没有 `.env` 时从 `.env.example` 复制，填写个人密钥，再运行 `python3 scripts/demo.py --campus`。该模式限定同济网关。点击 AI 助手或主动执行 `python3 scripts/check_demo.py --live` 才会消耗额度。每次辅助请求最多发起两次模型调用，分别生成草稿和查重。测试使用虚构工单，输出仅显示检查结果。效果评估另见[样本与标注说明](docs/ai4se/evidence/report-duplicates.md)。

本机的 `.env`、`.demo/` 和 `.demo-v3/` 含凭据或数据库文件，已被 Git 忽略。打包源码时同样必须排除。不要将演示端口转发到公网。

## 完整启动

需要 Docker Engine / Docker Desktop（Linux containers）与 Compose v2+，无需本机 Java 或 Node。

1. 复制 `.env.example` 为 `.env`（Linux：`cp .env.example .env`；PowerShell：`Copy-Item .env.example .env`）。
2. 设置独立随机的 `POSTGRES_PASSWORD`，AI 配置可留空。
3. 在根目录执行：

```text
docker compose --profile app up -d --build --wait
```

首页：http://127.0.0.1:8080 · API 文档：http://127.0.0.1:8080/api/docs

查看状态用 `docker compose --profile app ps`，停止用 `docker compose --profile app down`。端口在 `.env` 修改；默认前端 8080、数据库 55432，均只绑定 loopback。

## 本机开发

需要 Java 21、Node 24、Docker。

先准备上述 `.env`，在根目录启动数据库：

```text
docker compose up -d database --wait
```

**后端不会自动读取根 `.env`**，须通过终端或 IDE 传入数据库环境变量。Linux 可导入自己维护的配置：

```sh
set -a
. ./.env
set +a
export DB_URL="jdbc:postgresql://127.0.0.1:${DB_PORT:-55432}/${POSTGRES_DB:-fixhere}"
cd backend
./mvnw spring-boot:run
```

PowerShell 可安全输入密码，用户名、数据库和端口须与 `.env` 一致：

```powershell
$env:POSTGRES_USER = 'fixhere'
$credential = Get-Credential -UserName $env:POSTGRES_USER -Message '输入与 .env 一致的数据库密码'
$env:POSTGRES_PASSWORD = $credential.GetNetworkCredential().Password
$env:DB_URL = 'jdbc:postgresql://127.0.0.1:55432/fixhere'
Set-Location backend
.\mvnw.cmd spring-boot:run
```

另一终端在 `frontend/` 执行 `npm ci`、`npm run dev`，访问 http://127.0.0.1:5173 。Vite 将 `/api` 代理至后端 8081，不需要放开 CORS。

## 检查

| 位置 | 命令 | 范围 |
| --- | --- | --- |
| `backend/` | `./mvnw test` | 单元/MVC 测试，不需 Docker |
| `backend/` | `./mvnw verify` | 加上临时 PostgreSQL 集成测试，需 Docker |
| `frontend/` | `npm test`、`npm run build` | 组件测试、类型检查和构建 |
| `frontend/` | `npx playwright install chromium`、`npm run test:e2e` | 先启动完整 Compose，验证真实链路；改端口时设置 `PLAYWRIGHT_BASE_URL` |
| 根目录 | `plantuml -tsvg -charset UTF-8 "docs/diagrams/*.puml"` | 修改 PUML 后重新生成 SVG，需 PlantUML / Graphviz |

`frontend/e2e/admin.spec.ts` 验证管理导航、账号职责/范围、区域背景和在办上限配置；`frontend/e2e/identity-reporting.spec.ts` 与 `frontend/e2e/maintenance.spec.ts` 验证报修和维修闭环。这些测试不模拟业务接口，验证真实登录、报修和评论图片预览与下载、维修结果图片上传与下载及旧 Session 拒绝。仅在隔离环境导出 `FIXHERE_BOOTSTRAP_ADMIN_USERNAME` 和 `FIXHERE_BOOTSTRAP_ADMIN_PASSWORD` 后运行；未提供时会明确跳过这些测试。CI 自动生成独立凭据并执行，不调用真实 AI。

Windows Maven 命令换成 `.\mvnw.cmd`。Playwright 若提示缺系统库，交由操作者确认安装，不自动提权。

## 必要提醒

- `.env`、密钥和备份不提交 Git，不把 AI 密钥放进 `VITE_*`。新增容器配置须显式传入 Compose，不能只写进 `.env`。
- `down` 保留卷，**`down -v` 会删除数据库与文件**。修改 `.env` 也不会修改已有数据库账号的密码。
- 无默认账号或演示数据；首次启动前如需初始管理员，须显式设置 `FIXHERE_BOOTSTRAP_ADMIN_USERNAME` 与 `FIXHERE_BOOTSTRAP_ADMIN_PASSWORD`，未设置则不创建账号。Flyway 历史固定在 `public`，业务实体显式使用 `fixhere` schema。
- 工单模型已通过 V4 补齐账号/区域/类别外键。内部流转检查版本、状态、当前处理人/结果、自验收及文本约束，并返回待保存事件，不自行持久化或授权。创建工单与 SUBMITTED 事件须由 B 的业务 Service 同事务保存；C 的共同业务入口仍须先按契约加锁并重验授权、引用与在办上限，再原子保存工单/结果/事件，`version` 不能代替人员级并发控制。
- A 已提供 `requireCurrentAccountId`、`findEnabledAccess`、`lockAccountsForUpdate`、`lockActiveTicketLimitForRead`、`lockActiveReferences` 与 `findEligibleTechnicians` 内部调用，B/C 须加入同一外层事务，不得新增反向补锁。受控文件绑定与下载须复用上传者/权限判断，不能凭任意 fileId 读取他人文件。
- V4 的图片解码上限为 4000 万像素，属于 A 的保守实现判断（SRS 第 9 节仍待细化）；已用隔离 PostgreSQL 验证锁后停用/撤权重查、账号锁持有范围及配置共享锁阻止并发降限；C 的分配/验收竞争与结果附件绑定已有隔离集成测试及真实 Compose 浏览器检查，人工验收待完成。
- 默认配置仅供本地演示；对外部署另行确认 TLS、Cookie Secure 和备份恢复。本地演示记录见 [B-IMP-001](docs/ai4se/B-IMP-001-reporting.md)。当前分支的远程 CI、Windows 和完整恢复流程仍待核验。[校内查重评估](docs/ai4se/evidence/report-duplicates.md)在同一批 23 组已标注的虚构样本上复测。共同有效的 20 组中，正确率从 15/20（75.0%）变为 20/20（100.0%），纠正 5 组，新增错误 0 组。这些样本参与过调试，结果仅供回归验证。交付状态见[成员 B 交付记录](docs/ai4se/B-DEL-001-reporting.md)。

### 多候选查重验证

- 同济 DeepSeek 两轮实测各 48 个请求。每轮 119 个可判候选中判对 118 个，误报 0 个，漏报 1 个。另有 20 个无法判定的候选。修复后用原答离线回放，两轮各判对 119 个。G、H、I、J 均已用于诊断，尚需新样本检验泛化能力。详见 [B-TST-012](docs/ai4se/B-TST-012-reporting.md) 和 [B-TST-013](docs/ai4se/B-TST-013-reporting.md)。
- [历史分组评估](docs/ai4se/evidence/report-duplicate-groups.md)及[查重诊断](docs/ai4se/B-TST-010-reporting.md)区分检索、模型判断和后处理。依赖已缓存时运行 `python3 -B scripts/replay_grouped_duplicates.py --check-orders` 可以离线复核 G 组首轮已存提示，无需模型密钥。

## 协作文档

- [SRS](docs/SRS.md)：需求与图；[API](API.md)：接口约定，具体接口看 OpenAPI；[A/C 协作契约](docs/ac-contract.md)：已确认的身份、范围、配置与行锁接入约定；A 侧内部调用与真实报修目录已接通，C 工作流联调、结果附件绑定与真实 Compose 浏览器检查已通过，人工验收待完成。
- [CONVENTIONS](CONVENTIONS.md)：Git、PR、需求变更和 AI4SE 规则；[AGENTS](AGENTS.md)：agent 执行边界。
- [AI4SE 记录](docs/ai4se/)：关键判断及必要证据。正式报告和幻灯片使用英文，按课程要求整理，不把骨架当作最终产品交付。
