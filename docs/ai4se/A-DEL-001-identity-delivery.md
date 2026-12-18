# A-DEL-001 · A 阶段交付记录

- 阶段：DEL
- 状态：交付记录整理；自动检查已通过，人工业务验收仍待完成
- 关联：[Issue #8](https://github.com/l-library/fixhere/issues/8) · [PR #5](https://github.com/l-library/fixhere/pull/5) · [PR #13](https://github.com/l-library/fixhere/pull/13) · [SRS 0.4](../SRS.md) · [ac-contract](../ac-contract.md)
- 分支/合并：功能分支 `feat/a-identity-foundation`（#5）、`feat/8-attachment-binding`（#13）均已合并进 `main`，分支已删除
- 真实提交：[8c01543](https://github.com/l-library/fixhere/commit/8c01543)（初版）、[87e8e3b](https://github.com/l-library/fixhere/commit/87e8e3b)（#5 合并）、[22ed6aa](https://github.com/l-library/fixhere/commit/22ed6aa)、[3f64d32](https://github.com/l-library/fixhere/commit/3f64d32)、[3887f0a](https://github.com/l-library/fixhere/commit/3887f0a)、[e03d69e](https://github.com/l-library/fixhere/commit/e03d69e)（#13 合并）

> 工具：WorkBuddy / Claude Opus 4.6

## 交付范围

A 交付账号与校园配置底座，供 B（报修）与 C（维修流转）复用：

- 数据与实体：[V4__identity_locations_files.sql](../../backend/src/main/resources/db/migration/V4__identity_locations_files.sql)（账号、职责、配对范围、管理区域、区域、类别、地图、标记、受控文件、在办上限策略）。初版占 V3，因与 B 的 V3 评论迁移撞号，合并时改为 V4，未改写既有迁移。
- 身份与授权：[AuthController](../../backend/src/main/java/com/fixhere/identity/AuthController.java)、[IdentityService](../../backend/src/main/java/com/fixhere/identity/IdentityService.java)、[AccountController](../../backend/src/main/java/com/fixhere/identity/AccountController.java)、[RepairPolicyController](../../backend/src/main/java/com/fixhere/identity/RepairPolicyController.java)：Session + CSRF 登录、账号职责与配对范围、在办上限策略，以及 A→C 内部锁契约（`requireCurrentAccountId`、`findEnabledAccess`、`lockAccountsForUpdate`、`lockActiveTicketLimitForRead`、`lockActiveReferences`、`findEligibleTechnicians`），统一锁顺序。
- 位置与文件：[LocationController](../../backend/src/main/java/com/fixhere/locations/LocationController.java)、[FileController](../../backend/src/main/java/com/fixhere/files/FileController.java)、[FileStorageService](../../backend/src/main/java/com/fixhere/files/FileStorageService.java)：区域/类别启停、单张校园地图与版本化标记、受控上传下载；内部 `bindFiles` / `requireBoundFile` 供 B/C 绑定与按工单读取附件。
- 页面：`/login`、`/admin/accounts`、`/admin/locations`（[features/identity](../../frontend/src/features/identity)、[features/locations](../../frontend/src/features/locations)），仅管理员可见配置入口，通过真实 `/api` 请求，不含伪造数据。

## 阶段提交追溯

| 阶段 | 记录/产出 | 真实提交/PR |
| --- | --- | --- |
| REQ | 需求见 SRS 0.3/0.4 与仓库分工 | [SRS](../SRS.md)、[项目方案](../项目方案.md) |
| DES | `A-DES-001` 身份/范围/文件设计取舍；A/C 接入契约 | [644e6ab](https://github.com/l-library/fixhere/commit/644e6ab)、[cd0f4b5](https://github.com/l-library/fixhere/commit/cd0f4b5)、[ac-contract](../ac-contract.md) |
| IMP | `A-IMP-001` 受控附件绑定与内部读取；身份/位置/文件实体与接口 | [8c01543](https://github.com/l-library/fixhere/commit/8c01543)、[22ed6aa](https://github.com/l-library/fixhere/commit/22ed6aa)、[PR #13](https://github.com/l-library/fixhere/pull/13) |
| TST | `A-TST-001` 并发缺陷与验证；单元/MVC/真实 PostgreSQL IT | [3f64d32](https://github.com/l-library/fixhere/commit/3f64d32)、[3887f0a](https://github.com/l-library/fixhere/commit/3887f0a)、[e03d69e](https://github.com/l-library/fixhere/commit/e03d69e) |
| DEL | 本记录、README/API 交付状态 | 本记录；初始身份交付见 [PR #5](https://github.com/l-library/fixhere/pull/5)、[87e8e3b](https://github.com/l-library/fixhere/commit/87e8e3b) |

## Issue #8 验收标准逐条状态

| # | 验收标准 | 状态 | 说明 |
| --- | --- | --- | --- |
| 1 | 报修/评论/维修结果可绑定本人合法图片，拒绝他人/过期/超限引用 | 已实现 | [TicketAttachments](../../backend/src/main/java/com/fixhere/tickets/TicketAttachments.java) 复用 `bindFiles`；V5 共享表由 C 主责（契约 §10.1），A 不建迁移 |
| 2 | 有权限者按工单下载，关注者/无关/停用账号不可读，覆盖 AC-10/16 | 已实现 | `downloadAttachment` 先做工单 `readable` 权限再校验归属；`requireBoundFile` 不做裸 fileId 放行 |
| 3 | 单次 5 张/100 MiB、单张 50 MiB 与类型校验前后端一致 | 已实现 | 后端魔数+像素校验、`bindFiles` 合计校验；前端报修与维修页均有同款提示；multipart 配 55/110 MB 留封装余量 |
| 4 | 账号改密/重置、文件配额/清理规则先写 SRS 新版再实现 | **已实现** | 团队在 [Issue #16](https://github.com/l-library/fixhere/issues/16) 授权定值，SRS 升 1.0；实现见 [A-IMP-002](A-IMP-002-password-and-file-lifecycle.md)，验证见 [A-TST-002](A-TST-002-password-and-file-lifecycle.md) |
| 5 | 新迁移通过 `./mvnw verify` 真实 PostgreSQL，旧库升级隔离验证 | 已通过 | CI 上 `verify` 全绿（含 Testcontainers）；V4 与隔离升级路径见 README；A 侧不新增迁移 |
| 6 | 补 A-TST/DEL 记录并关联真实提交，更正 A-DES-001 过时说明 | 本记录完成 | `A-TST-001`、本记录；`A-DES-001` 验证状态已同步 |

## 实际验证与证据

- 后端：本机 `./mvnw test` 单元/MVC 78 项无失败；CI（GitHub Actions）`./mvnw verify` 含 Testcontainers 真实 PostgreSQL 全绿，Backend / Frontend / Compose browser smoke 三项检查均 `success`。
- 前端：`npm run build`、`npm test` 通过（随 B/C 合并增长）。
- 约束：初始管理员由 `FIXHERE_BOOTSTRAP_ADMIN_USERNAME/PASSWORD` 显式配置，未配置不建号，无默认账号或演示数据。

## 交付限制与遗留

- **需团队确认后再实现（SRS §9）**：账号初始密码交付/重置/首次改密、图片解码像素上限定稿（当前保守取 40 MP）、全工单累计文件配额、未绑定文件清理与保留、地图上传专属限制。本轮不猜测阈值、不改 SRS 版本。
- 人工业务验收尚未进行；自动检查通过不等于人工验收。对外部署仍需另行确认 TLS、Cookie Secure 与备份恢复。
