# FixHere

校园设施故障定位与协同维修系统 · [CST3492 Assignment B](docs/AY202627S1-CST3492-Assignment-B.md) · [GitHub 仓库](https://github.com/l-library/fixhere)

**报修工作台** 已接入共享工单模型。登录后可在 `/reports` 新建报修，查看自己的工单、补充说明、浏览脱敏摘要、关注和取消关注。AI 建议可选。正式登录、校园目录、地图、受控附件和维修流程 API 待对应模块接入。需求见 [SRS 0.3](docs/SRS.md)，背景见[原项目方案](docs/项目方案.md)。

[独立演示](#成员-b-独立演示) · [接口示例](API.md#报修工作台) · [Issue #3](https://github.com/l-library/fixhere/issues/3) · [PR #4](https://github.com/l-library/fixhere/pull/4)

[新建报修](docs/ai4se/evidence/reporting-form.png) · [AI 草稿与查重](docs/ai4se/evidence/reporting-ai.png) · [我的工单](docs/ai4se/evidence/reporting-mine.png) · [详情与沟通](docs/ai4se/evidence/reporting-detail.png)

截图由 [Playwright 测试](frontend/e2e/reporting.spec.ts) 使用虚构工单和模拟模型响应生成。

## 技术结构

单仓库、模块化单体：Java 21 / Spring Boot / Maven Wrapper，React / TypeScript / Vite / Ant Design / Node 24，PostgreSQL / Flyway / JPA validate。具体依赖版本以构建文件和 lockfile 为准。

```text
浏览器 → Vite（开发）或 Nginx（Compose）→ /api → Spring MVC → PostgreSQL
```

- `backend/`：`system` 状态接口、`config` 基础设施、`tickets` 共享工单、报修查询及内部流转、`ai` 建议服务。创建工单与提交事件在同一事务写入。
- `frontend/`：首页保留工程连接检查，`/reports` 下提供新建报修、我的工单、工单摘要和我的关注。
- `compose.yaml`：数据库和上传卷持久化；后端不暴露宿主机端口。

## 报修联调

- [ReportDirectory](backend/src/main/java/com/fixhere/tickets/ReportDirectory.java) 由校园模块适配当前有效账号、区域、类别、维修资格配对和管理区域。提交在事务内按[协作契约](docs/ac-contract.md)先锁账号并重验身份，再调用 `lockActiveReferences` 依次锁区域和类别。未登录或账号停用返回 401，已认证但尚无目录适配器返回 503。独立演示使用固定测试目录。
- 保留主分支 [V2](backend/src/main/resources/db/migration/V2__ticket_core.sql) 的工单、维修结果与事件表，[V3](backend/src/main/resources/db/migration/V3__ticket_comments_and_follows.sql) 增加评论、关注及查重索引。详情与评论共用访问判断，历史处理人可以只读访问，普通关注者只能看到摘要。受控文件服务接入前只能提交文字，非空附件列表会被拒绝。
- **从旧评审版升级** 已执行过 `V2__reporting.sql` 的实验库与共享 V2 不兼容。请保留旧库并另用新库或独立 Compose 项目，例如 `docker compose -p fixhere-v3 --profile app up -d --build --wait`。勿删除卷或改写 Flyway 历史。旧演示请在原启动终端按 Ctrl+C，等待端口释放。新版使用独立目录和数据库，不会迁移或覆盖旧演示数据。如编译目录残留旧报修包或迁移，在 `backend` 执行 `./mvnw clean` 后再构建。
- AI 使用兼容 Chat Completions 的服务。[同济大学信息办](https://nic.tongji.edu.cn/fwzn/kyfw/rgznfwpt.htm)列出了校内服务与可用模型示例。`.env.example` 预填 `https://agi.tongji.edu.cn/v1`、`DeepSeek-V4.1-Flash` 和 25 秒超时，实际可用模型以本人的校内账号为准。密钥 `FIXHERE_AI_API_KEY` 只交给后端。后端仅在地址、模型和密钥全部配置时才调用 AI，缺少其中任一项时仍可手动报修。[API 约定](API.md)说明了查重边界。

### 成员 B 独立演示

正式账号和校园目录接入前，可在 macOS 或 Linux 上运行[测试入口](backend/src/test/java/com/fixhere/demo/LocalDemo.java)。需要 Java 21、Node 24、Python 3.10+ 及 PostgreSQL 17 命令行工具，先在 `frontend` 下执行 `npm ci`。以下命令在仓库根目录执行。

1. 运行 `python3 scripts/demo.py`，依赖已缓存时可追加 `--offline`。入口使用 Maven 测试类路径，自动创建独立数据库和演示密码，默认完全关闭模型调用。
2. 打开 [本机登录页](http://127.0.0.1:15173/login)，用户名为 `demo`，随机密码保存在本机 `.demo-v3/login.txt`。只填写虚构报修内容。前端、接口、独立数据库分别在 127.0.0.1 的 15173、18081、55439 端口运行。演示账号和地点仅存在于测试代码，工单保存到 `fixhere_b_demo_v3`。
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

Windows Maven 命令换成 `.\mvnw.cmd`。Playwright 若提示缺系统库，交由操作者确认安装，不自动提权。

## 必要提醒

- `.env`、密钥和备份不提交 Git，不把 AI 密钥放进 `VITE_*`。新增容器配置须显式传入 Compose，不能只写进 `.env`。
- `down` 保留卷，**`down -v` 会删除数据库与文件**。修改 `.env` 也不会修改已有数据库账号的密码。
- 正式启动无默认账号或演示数据。Flyway 历史固定在 `public`，后续业务实体显式使用 `fixhere` schema。
- 默认配置仅供本地演示；对外部署另行确认 TLS、Cookie Secure 和备份恢复。本地演示记录见 [B-IMP-001](docs/ai4se/B-IMP-001-reporting.md)。Windows、完整恢复流程和查重效果仍待验证。

## 协作文档

- [SRS](docs/SRS.md)：需求与图；[API](API.md)：接口约定，具体接口看 OpenAPI。
- [CONVENTIONS](CONVENTIONS.md)：Git、PR、需求变更和 AI4SE 规则；[AGENTS](AGENTS.md)：agent 执行边界。
- [AI4SE 记录](docs/ai4se/)：关键判断及必要证据。正式报告和幻灯片使用英文，按课程要求整理，不把骨架当作最终产品交付。
