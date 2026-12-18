# A-IMP-002 账号口令与文件生命周期实现

**状态：AI 实现判断，待人工评审。** 规则由团队在 [Issue #16](https://github.com/l-library/fixhere/issues/16) 授权 A 定值并写入 [SRS 1.0](../SRS.md)，自动检查不等于人工验收。

## 问题与 AI 建议

1. 依据 [A-REQ-001](A-REQ-001-password-and-file-lifecycle-proposal.md) 的定稿值与 SRS 1.0 FR-01、§4.3、AC-22/AC-23，A 需补齐口令改密/重置与文件配额/清理。
2. 会话失效方案取舍：不枚举并失效所有 `HttpSession`（分布式下不可靠、实现重），改为给 `account` 增加 `credentials_version`（迁移 V6）。登录时把版本写入 `AccountPrincipal`，安全过滤链每次请求比对 principal 版本与数据库当前版本，不一致即 401。改密/重置在同一事务内 `changePassword()` 递增版本，旧 Session 自然全部失效，包括发起改密的那个。
3. 口令策略：建号仍要求 ≥8 字符；自助改密与管理员重置统一要求 8–64 位且不与当前口令相同（`PasswordEncoder.matches`），不引入复杂度规则、失败锁定、邮件/短信。自助改密验当前口令，管理员重置不验目标口令但不能改自己（账号管理无改自己口令入口，走自助）。
4. 文件配额：只统计 `bound=false` 的未绑定文件（按 uploader），上限 20 张 / 200 MiB；上传时先 `cleanupExpiredForUploader`，再用标量 `sumUnboundBytes`/`countUnbound` 校验余量，失败不留半上传。已绑定文件属业务记录，不计入、不清理。
5. 清理：`findExpiredUnboundIds` 按 `(created_at, id)` 取候选，共用删除路径 `deleteExpired` 在加锁前按 UUID 字符串升序重排，与 `bindFiles` 一致；逐行 `lockOne`（PESSIMISTIC_WRITE）后**复查** `bound=false` 且 `createdAt < cutoff`（now − 7 天）才删除行；物理字节通过 `afterCommit` 回调删除，避免事务回滚后元数据与字节不一致。管理员 `POST /files/cleanup` 先锁账号行再锁文件行，遵循既有「账号先于文件」锁序。
6. 地图专属限制放在 `LocationService.uploadMap`（已要求系统管理员）：先 `lockOne` 文件行，拒绝已绑定与 >10 MiB；4000 万像素在上传时统一校验，不重复解码。
7. AI 判断：不改 V1–V5 迁移，新增 V6；`AccountPrincipal` 保留旧 4 参数构造以兼容 B/C 测试夹具，不改队友模块。
8. PR #22 本地审查修正（实现判断待评审）：BCrypt 的 72 UTF-8 字节上限不能覆盖既定的 8–64 位口令规则，不能只拒绝中文口令或截断。复用已有 Spring Security `DelegatingPasswordEncoder`，新口令用 `{pbkdf2@SpringSecurity_v5_8}`（PBKDF2-HMAC-SHA256、16 字节随机盐、310000 次迭代），旧的无前缀 BCrypt 哈希仍可验证；不新增依赖、不改表、不批量重写旧哈希。重置成功统一为 204 无响应体，后端拒绝本人重置，前端隐藏本人按钮。并发复现表明仅有稳定候选顺序不足以防止死锁，清理必须与绑定使用相同文件锁序。均为落实 SRS 1.0 AC-22/AC-23，不改变需求或升版。

## 团队决定

**已授权。** 团队在 Issue #16 回复「由你决定即可……之后如果有问题再做修改也没有太大的成本」，未逐项勾选，整体授权保守默认值。取值已写入 SRS 1.0，本记录的实现按该基线执行；未经人工业务验收不标通过。

## 产出与实际验证

- 迁移：[V6__credential_version_and_file_lifecycle.sql](../../backend/src/main/resources/db/migration/V6__credential_version_and_file_lifecycle.sql)。
- 账号：[Account](../../backend/src/main/java/com/fixhere/identity/Account.java)（`changePassword`/版本）、[AccountPrincipal](../../backend/src/main/java/com/fixhere/identity/AccountPrincipal.java)、[AccountAdminService](../../backend/src/main/java/com/fixhere/identity/AccountAdminService.java)（`changeOwnPassword`/`resetPassword`/`validateNewPassword`）、[AuthController](../../backend/src/main/java/com/fixhere/identity/AuthController.java)（`POST /auth/change-password`）、[AccountController](../../backend/src/main/java/com/fixhere/identity/AccountController.java)（`POST /accounts/{id}/reset-password`）、[SecurityConfig](../../backend/src/main/java/com/fixhere/config/SecurityConfig.java)（版本比对）。
- 文件：[FileStorageService](../../backend/src/main/java/com/fixhere/files/FileStorageService.java)（配额、`cleanupExpired`/`deleteExpired`）、[StoredFileRepository](../../backend/src/main/java/com/fixhere/files/StoredFileRepository.java)（标量统计与过期候选）、[FileController](../../backend/src/main/java/com/fixhere/files/FileController.java)（`POST /files/cleanup`）、[LocationService](../../backend/src/main/java/com/fixhere/locations/LocationService.java)（地图 10 MiB）。
- 前端：[api.ts](../../frontend/src/features/identity/api.ts)、[ChangePasswordPage.tsx](../../frontend/src/features/identity/ChangePasswordPage.tsx)、[AccountAdminPage.tsx](../../frontend/src/features/identity/AccountAdminPage.tsx)、[ReportHeader.tsx](../../frontend/src/features/reporting/ReportHeader.tsx)、[App.tsx](../../frontend/src/App.tsx)。
- 实际执行：后端 `./mvnw -o test` 153 项无失败；前端 `npm run build`（含 typecheck）与 `npm test -- --run`（92 项）通过。CI 与真实 PostgreSQL 集成测试状态见 [A-TST-002](A-TST-002-password-and-file-lifecycle.md)。
