# A-IMP-001 受控附件绑定与内部读取实现

**状态：AI 实现判断，待人工评审。** 本文记录 Issue #8 中 A 负责的文件层能力；B/C 的实际场景接入与跨模块联调不在本文范围，自动测试不等于人工验收。

## 问题与 AI 建议

1. 依据 [ac-contract §10](../ac-contract.md) 与 SRS 0.3，A 原有 `requireBindable` 只用 `findById` 读行、无行锁且不检查 `bound`，B/C 无法安全地把它用于工单场景；Issue #8 还要求提供“已通过工单权限校验的调用方”可用的元信息与字节读取。
2. AI 建议：
   - `requireBindable` 改为 `Propagation.MANDATORY`，加入调用方写事务，用 `StoredFileRepository.lockOne` 的 `PESSIMISTIC_WRITE` 锁文件行至提交，并拒绝 `bound=true`，从而让同一文件并发绑定只有一个成功。
   - 新增 `bindFiles(fileIds, actorId)` 在应用层统一执行“1–5 张、去重、合计 ≤100 MiB”，再按 fileId 升序逐行加锁绑定；升序锁定避免与其他文件写入形成反向锁顺序。
   - 单张 50 MiB 与 JPEG/PNG/WebP 内容/像素校验仍只在 `POST /files` 完成，绑定时按已存 `size_bytes` 计合计，不重复解码。
   - 内部读取 `requireBoundFile(fileId)` 只做存在与 `bound` 校验、不做文件所有权判断，必须由 tickets 模块的 `TicketViews.requireReadable` 先完成工单权限校验；不新增公开下载路由，`GET /files/{id}` 权限不放宽。
3. AI 判断：**不在 A 侧建 `V5__ticket_attachments.sql`**。契约 §10.1 明确该共享表由 C 主责，C 的 Draft PR #12 已占用 V5 编号；A 只维护 `stored_file`，避免迁移编号冲突。
4. **评审发现并修复的并发缺陷**：初版 `bindFiles` 先 `files.findById(id)` 求合计大小，实体进入 JPA 一级缓存；随后 `lockOne` 虽拿到 `PESSIMISTIC_WRITE` 行锁，却返回缓存中的旧实体（`bound=false`）。评审者在真实 PostgreSQL 复现：事务1 `update set bound=true` 未提交、事务2 等锁，事务1 提交后事务2 仍成功重复绑定。修复改为**先按 fileId 升序对全部文件 `lockOne`，再从已锁定的实体读取 `size_bytes` 与 `bound`**，用 `bindLocked` 统一校验，不再用 `findById` 预读。新增 `bindFilesUsesLockedEntityStateNotCachedCopy` 单元测试与 `batchBindSeesTheCommittedStateAfterWaitingForTheRowLock` IT 回归。

## 团队决定

**待评审。** 用户确认 Issue #8 由 A 实现后端，但上述接口签名、锁顺序与错误映射尚未经 B/C 逐项确认；C 的 PR #12 明确在等待这些接口落地后再补齐绑定与下载端点。

## 产出与实际验证

- 接口：[FileStorageService](../../backend/src/main/java/com/fixhere/files/FileStorageService.java) 的 `requireBindable`、`bindFiles`、`requireBoundFile`；[StoredFileRepository](../../backend/src/main/java/com/fixhere/files/StoredFileRepository.java) 的 `lockOne`。
- 测试：[FileStorageServiceTest](../../backend/src/test/java/com/fixhere/files/FileStorageServiceTest.java)（非上传者 403、已绑定 400、去重、合计超限、升序加锁、未绑定不可读）；[FileBindingIT](../../backend/src/test/java/com/fixhere/files/FileBindingIT.java)（真实 PostgreSQL：事务要求、提交后可见、失败回滚、行锁持有至提交、并发绑定仅一次成功）。
- 实际执行：`./mvnw -B -q compile`、`./mvnw -B -q test-compile`、`./mvnw -B -q test` 通过；`FileStorageServiceTest` 12 项，全部单元测试 78 项无失败。评审修复后本机单元测试同样全通过。
- CI（GitHub Actions，`./mvnw verify` 含 Testcontainers）：Backend / Frontend / Compose browser smoke 三项检查在修复 fixture 外键后全部通过，`FileBindingIT` 已在真实 PostgreSQL 上执行。B/C 的场景接入与跨模块并发验收待其模块完成后进行。
- 账号改密/重置、文件累计配额、未绑定文件清理与保留、地图上传专属限制与 40 MP 像素上限定稿，已由团队在 [Issue #16](https://github.com/l-library/fixhere/issues/16) 授权 A 定值并写入 SRS 1.0，实现与验证见 [A-IMP-002](A-IMP-002-password-and-file-lifecycle.md) 与 [A-TST-002](A-TST-002-password-and-file-lifecycle.md)；本记录结论不变。
