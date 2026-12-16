# A-TST-001 · 附件绑定测试与并发缺陷验证

- 阶段：TST
- 状态：测试证据整理；自动检查通过不等于人工验收
- 关联：[Issue #8](https://github.com/l-library/fixhere/issues/8) · [PR #13](https://github.com/l-library/fixhere/pull/13) · [A-IMP-001](A-IMP-001-attachment-binding.md)
- 真实提交：[22ed6aa](https://github.com/l-library/fixhere/commit/22ed6aa)（实现）、[3f64d32](https://github.com/l-library/fixhere/commit/3f64d32)（fixture 修复）、[3887f0a](https://github.com/l-library/fixhere/commit/3887f0a)（并发修复）、[e03d69e](https://github.com/l-library/fixhere/commit/e03d69e)（PR #13 合并）

> 工具：WorkBuddy / Claude Opus 4.6

## 问题与 AI 建议

Issue #8 要求附件绑定在真实 PostgreSQL 上验证并发不重复绑定，并补齐 A-TST 记录。初版只有单元测试与未运行的集成测试，评审者在 CI 与本地 `./mvnw verify` 连续发现两个问题：

1. **`FileBindingIT.fixture` 外键失败**：评审者运行 `./mvnw verify`，5 个用例全部报 `stored_file_uploader_id_fkey`（`Key (uploader_id)=... is not present in table "account"`）。AI 判断：fixture 用随机 `uploader` 直接插 `stored_file`，但 V4 外键要求该 id 在 `fixhere.account` 存在；本机无 Docker 从未跑过 IT，才漏到本地验证之外。修复：fixture 先插 account 再插 file（提交 `3f64d32`）。
2. **`bindFiles` 并发重复绑定**：评审评论（[PR #13](https://github.com/l-library/fixhere/pull/13)，2026-12-16 06:44Z）指出初版 `bindFiles` 先用 `files.findById` 求合计大小，实体进入 JPA 一级缓存；`lockOne` 虽拿到 `PESSIMISTIC_WRITE` 行锁，却返回缓存里的旧实体（`bound=false`）。评审者用真实 PostgreSQL 复现：事务1 `update ... set bound=true` 未提交、事务2 等锁，事务1 提交后事务2 仍成功绑定，未抛 `VALIDATION_FAILED`。AI 建议：改为先按 fileId 升序对全部文件加锁，再从已锁定实体读 `size_bytes` 与 `bound`。修复见 `3887f0a`。

## 团队决定

评审者 l-library 明确要求两点修完才可合并，并在第二条评论（06:46Z）更正第 1 点已由 `3f64d32` 修复、第 2 点在 `3f64d32` 上仍存在。AI 按评审意见实现修复并补回归测试；两项修复后 PR #13 由评审者合并（`e03d69e`）。未新增任何需求，SRS 版本不变。

## 产出与实际验证

- 测试代码：[FileStorageServiceTest](../../backend/src/test/java/com/fixhere/files/FileStorageServiceTest.java)（12 项，含 `bindFilesUsesLockedEntityStateNotCachedCopy` 回归）、[FileBindingIT](../../backend/src/test/java/com/fixhere/files/FileBindingIT.java)（真实 PostgreSQL：`bindFiles` 等锁后必须看到已提交状态 `batchBindSeesTheCommittedStateAfterWaitingForTheRowLock`、并发绑定仅一次成功、行锁持有至提交、失败回滚）。
- 修复代码：[FileStorageService](../../backend/src/main/java/com/fixhere/files/FileStorageService.java) 的 `bindFiles` 先锁后读 + `bindLocked`。
- 实际执行：本机 `./mvnw -B -q test` 全部单元/MVC 测试 78 项无失败；推送修复后 GitHub Actions 的 Backend / Frontend / Compose browser smoke 三项检查全部 `success`，`./mvnw verify` 在 CI 上带 Testcontainers 真实 PostgreSQL 跑过并全绿。
- 未执行/限制：本机无 Docker，IT 由 CI 而非本机验证；A 与 B/C 的跨模块并发验收由各模块集成测试与 Compose 浏览器检查覆盖，自动检查不等于人工业务验收。
