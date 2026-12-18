# A-TST-002 口令与文件生命周期验证

**状态：AI 测试记录，待人工评审。** 自动检查不等于人工业务验收。最初实现环境无 Docker；PR #22 本地修正已在隔离 PostgreSQL 上验证，结果追加于文末。

## 问题与 AI 建议

1. 需为 SRS 1.0 AC-22/AC-23 留下最小可运行检查：口令策略与凭证版本、配额边界、清理的行锁后复查竞态、改密/重置后会话失效。
2. AI 建议分层：快速单元测试覆盖纯逻辑与 mock 交互；真实 HTTP 集成测试用既有 `IdentityReportingIT` 的 Session + CSRF + Testcontainers 夹具验证会话失效端到端，避免仅凭 mock 声称安全行为通过。

## 团队决定

**待评审。** 团队授权 A 定值，未对本记录的检查范围单独表态；自动检查结果如实记录，人工验收仍待进行。

## 产出与实际验证

以下为最初实现阶段的结果，后续修正见文末。

- 新增单元测试 [AccountPasswordTest](../../backend/src/test/java/com/fixhere/identity/AccountPasswordTest.java)（5 项）：当前口令校验、8–64 与不同旧口令策略、成功后哈希与版本递增、管理员重置、非管理员拒绝。
- 扩展 [FileStorageServiceTest](../../backend/src/test/java/com/fixhere/files/FileStorageServiceTest.java)：未绑定配额超额不保存、清理在行锁后跳过已绑定与未过期文件。上传改为先校验图片内容再访问仓储，保留「损坏图片不产生仓储交互」的既有断言。
- 扩展 [IdentityReportingIT](../../backend/src/test/java/com/fixhere/tickets/IdentityReportingIT.java)（真实 PostgreSQL + 真实 Session/CSRF）：自助改密后发起会话与其他会话均 401、旧口令失败新口令成功；管理员重置使目标会话失效但管理员自身不受影响。
- 实际执行：后端 `./mvnw -o test` **153 项无失败**（含新增 7 项单元/MVC 测试）；前端 `npm run build`（typecheck + Vite）成功、`npm test -- --run` **92 项通过**。本机 Docker 不可用，`IdentityReportingIT` 与其余 `*IT` 未在本机执行，**CI `./mvnw verify` 结果待推送后确认**，不把未执行的检查写成通过。
- 人工业务验收：改密/重置页面交互、清理提示与配额提示尚未人工验收；不因自动测试存在而标记已验收。

## PR #22 本地审查修正验证

- 修正前补充检查已复现：空 200 响应造成前端 JSON 解析失败、管理员本人重置返回 200、25 个汉字的新口令返回 500，以及清理与绑定反向加锁触发 PostgreSQL `40P01`。
- 回归检查：[PasswordEncoderTest](../../backend/src/test/java/com/fixhere/config/PasswordEncoderTest.java) 验证 8/25/64 个汉字、完整口令匹配（不截断尾部）、随机盐和旧无前缀 BCrypt 兼容；[AccountPasswordTest](../../backend/src/test/java/com/fixhere/identity/AccountPasswordTest.java) 验证本人重置被拒绝且哈希/凭证版本不变。
- [IdentityReportingIT](../../backend/src/test/java/com/fixhere/tickets/IdentityReportingIT.java) 验证重置返回空 204、本人重置失败不使当前 Session 失效、旧 BCrypt 账号可改为 25/64 个汉字并重新登录，以及中文口令重置和会话失效；[FileBindingIT](../../backend/src/test/java/com/fixhere/files/FileBindingIT.java) 用两个真实事务、锁等待检测和相反的创建时间/UUID 顺序验证清理等待绑定提交，双方成功且不删除刚绑定的文件；单元测试同时校验加锁顺序。
- 前端 [api.test.ts](../../frontend/src/features/identity/api.test.ts) 验证空 204 不触发 JSON 解析，并携带 CSRF；[AccountAdminPage.test.tsx](../../frontend/src/features/identity/AccountAdminPage.test.tsx) 验证本人无重置按钮、他人可重置并显示成功提示。
- 实际执行：Java 21 下在 `backend/` 执行 `./mvnw verify`，**160 项单元/MVC + 116 项 PostgreSQL 集成测试全部通过，无失败、错误或跳过**。数据库为 Testcontainers `postgres:17.12-alpine`，不使用已有业务库。
- 前端使用现有 `node:24-bookworm-slim` 容器（Node 24.24.0）执行 `npm test -- --run`（**95 项通过**）和 `npm run build`（类型检查与构建通过）。仍有既有的压缩后 chunk 超过 500 kB 警告。
- 补充浏览器界面检查：Playwright 使用本地生产构建、模拟 API 与虚构账号，确认本人无重置按钮、他人重置的空 204 显示成功提示且弹窗关闭；[截图](evidence/pr22-password-reset-admin.png)。该检查不代表真实后端浏览器 E2E。
- 本次未运行真实后端浏览器 E2E，远程 CI 状态以修复 PR 为准，人工业务验收待进行。口令编码取舍见 [A-IMP-002](A-IMP-002-password-and-file-lifecycle.md)。
