# A-TST-002 口令与文件生命周期验证

**状态：AI 测试记录，待人工评审。** 自动检查不等于人工业务验收；本机无 Docker，真实 PostgreSQL 集成测试需在 CI 执行。

## 问题与 AI 建议

1. 需为 SRS 1.0 AC-22/AC-23 留下最小可运行检查：口令策略与凭证版本、配额边界、清理的行锁后复查竞态、改密/重置后会话失效。
2. AI 建议分层：快速单元测试覆盖纯逻辑与 mock 交互；真实浏览器级 IT 用既有 `IdentityReportingIT` 的 Session + CSRF + Testcontainers 夹具验证会话失效端到端，避免仅凭 mock 声称安全行为通过。

## 团队决定

**待评审。** 团队授权 A 定值，未对本记录的检查范围单独表态；自动检查结果如实记录，人工验收仍待进行。

## 产出与实际验证

- 新增单元测试 [AccountPasswordTest](../../backend/src/test/java/com/fixhere/identity/AccountPasswordTest.java)（5 项）：当前口令校验、8–64 与不同旧口令策略、成功后哈希与版本递增、管理员重置、非管理员拒绝。
- 扩展 [FileStorageServiceTest](../../backend/src/test/java/com/fixhere/files/FileStorageServiceTest.java)：未绑定配额超额不保存、清理在行锁后跳过已绑定与未过期文件。上传改为先校验图片内容再访问仓储，保留「损坏图片不产生仓储交互」的既有断言。
- 扩展 [IdentityReportingIT](../../backend/src/test/java/com/fixhere/tickets/IdentityReportingIT.java)（真实 PostgreSQL + 真实 Session/CSRF）：自助改密后发起会话与其他会话均 401、旧口令失败新口令成功；管理员重置使目标会话失效但管理员自身不受影响。
- 实际执行：后端 `./mvnw -o test` **153 项无失败**（含新增 7 项单元/MVC 测试）；前端 `npm run build`（typecheck + Vite）成功、`npm test -- --run` **92 项通过**。本机 Docker 不可用，`IdentityReportingIT` 与其余 `*IT` 未在本机执行，**CI `./mvnw verify` 结果待推送后确认**，不把未执行的检查写成通过。
- 人工业务验收：改密/重置页面交互、清理提示与配额提示尚未人工验收；不因自动测试存在而标记已验收。
