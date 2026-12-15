# FixHere

校园设施故障定位与协同维修系统 · [CST3492 Assignment B](docs/AY202627S1-CST3492-Assignment-B.md) · [GitHub 仓库](https://github.com/l-library/fixhere)

**当前是可运行的工程骨架，已增加共享工单模型、内部状态流转和 A 的账号/位置/文件能力。** 已有状态接口、Session 登录与 CSRF、账号与配对范围授权、区域/类别/地图标记、受控上传下载、安全与错误处理、OpenAPI、数据库迁移和测试；工单业务 API、B/C 维修流程及 AI 业务接口尚未实现。目标需求见 [SRS 0.3](docs/SRS.md)。[原项目方案](docs/项目方案.md)保留为背景。

## 技术结构

单仓库、模块化单体：Java 21 / Spring Boot / Maven Wrapper，React / TypeScript / Vite / Ant Design / Node 24，PostgreSQL / Flyway / JPA validate。具体依赖版本以构建文件和 lockfile 为准。

```text
浏览器 → Vite（开发）或 Nginx（Compose）→ /api → Spring MVC → PostgreSQL
```

- `backend/`：`system` 状态接口与 `config` 基础设施；`identity` 提供 Session 登录、账号/职责/配对范围授权和在办上限策略，`locations` 提供区域、类别、地图与标记，`files` 提供受控上传下载；`tickets` 已有共享 Ticket、RepairResult、TicketEvent 持久化模型及 V2 迁移和包内流转方法，尚无工单 Controller/流程 Service。业务按职责逐步增加，使用 Controller → Service → Repository。
- `frontend/`：中文页面，通过 fetch 请求真实后端；`features/identity` 与 `features/locations` 为 A 的登录与配置界面，不展示伪造业务数据。
- `compose.yaml`：数据库和上传卷持久化；后端不暴露宿主机端口。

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

Windows Maven 命令换成 `.\mvnw.cmd`。Playwright 若提示缺系统库，交由操作者确认安装，不自动提权。

## 必要提醒

- `.env`、密钥和备份不提交 Git，不把 AI 密钥放进 `VITE_*`。新增容器配置须显式传入 Compose，不能只写进 `.env`。
- `down` 保留卷，**`down -v` 会删除数据库与文件**。修改 `.env` 也不会修改已有数据库账号的密码。
- 无默认账号或演示数据；首次启动前如需初始管理员，须显式设置 `FIXHERE_BOOTSTRAP_ADMIN_USERNAME` 与 `FIXHERE_BOOTSTRAP_ADMIN_PASSWORD`，未设置则不创建账号。Flyway 历史固定在 `public`，业务实体显式使用 `fixhere` schema。
- 工单模型已通过 V3 补齐账号/区域/类别外键，但仍未接入受控附件、授权服务或业务 Controller，不能作为可用业务入口。内部流转检查版本、状态、当前处理人/结果、自验收及文本约束，并返回待保存事件，不自行持久化或授权。创建工单与 SUBMITTED 事件须由 B 的业务 Service 同事务保存；C 的共同业务入口仍须先按契约加锁并重验授权、引用与在办上限，再原子保存工单/结果/事件，`version` 不能代替人员级并发控制。
- A 已提供 `requireCurrentAccountId`、`findEnabledAccess`、`lockAccountsForUpdate`、`lockActiveTicketLimitForRead`、`lockActiveReferences` 与 `findEligibleTechnicians` 内部调用，B/C 须加入同一外层事务，不得新增反向补锁。受控文件绑定与下载须复用上传者/权限判断，不能凭任意 fileId 读取他人文件。
- V3 的图片解码上限为 4000 万像素，属于 A 的保守实现判断（SRS 第 9 节仍待细化）；区域/类别停用、撤权与降限的并发锁协议尚未通过真实数据库竞争测试。
- 默认配置仅供本地演示；对外部署另行确认 TLS、Cookie Secure 和备份恢复。Windows、远程 CI、真实 AI 与恢复流程尚未实测。

## 协作文档

- [SRS](docs/SRS.md)：需求与图；[API](API.md)：接口约定，具体接口看 OpenAPI；[A/C 协作契约](docs/ac-contract.md)：已确认的身份、范围、配置与行锁接入约定；A 侧内部调用已实现，联调与并发验收待完成。
- [CONVENTIONS](CONVENTIONS.md)：Git、PR、需求变更和 AI4SE 规则；[AGENTS](AGENTS.md)：agent 执行边界。
- [AI4SE 记录](docs/ai4se/)：关键判断及必要证据。正式报告和幻灯片使用英文，按课程要求整理，不把骨架当作最终产品交付。
