# C-DEL-001 · C 阶段交付记录

- 阶段：DEL
- 状态：交付记录整理，待人工验收；本轮变更待评审提交
- 关联：[Issue #6](https://github.com/l-library/fixhere/issues/6) · [Issue #10](https://github.com/l-library/fixhere/issues/10) · [PR #7](https://github.com/l-library/fixhere/pull/7) · [PR #12](https://github.com/l-library/fixhere/pull/12) · [SRS 0.4](../SRS.md)
- 分支：`feat/c-repair-attachments-parallel`（基于 `main`/`00ce530`；本记录及 Issue #10 实现尚未提交）

> 工具：Pi / DeepSeek V4.1 Flash

## 交付范围

C 的交付物覆盖工单核心模型与迁移、状态流转与历史、身份/范围集成、文字维修闭环、维修结果图片绑定与受控下载，以及站内到期提醒：

- 数据与接口：[V2 工单表](../../backend/src/main/resources/db/migration/V2__ticket_core.sql)、[V3 评论与关注](../../backend/src/main/resources/db/migration/V3__ticket_comments_and_follows.sql)、[V5 附件共享表](../../backend/src/main/resources/db/migration/V5__ticket_attachments.sql)，[MaintenanceController](../../backend/src/main/java/com/fixhere/tickets/MaintenanceController.java)、[MaintenanceService](../../backend/src/main/java/com/fixhere/tickets/MaintenanceService.java)、[TicketAttachments](../../backend/src/main/java/com/fixhere/tickets/TicketAttachments.java)、[ReminderController](../../backend/src/main/java/com/fixhere/tickets/ReminderController.java)、[ReminderService](../../backend/src/main/java/com/fixhere/tickets/ReminderService.java)。
- 页面与交互：`/maintenance/pool`、`/maintenance/assigned`、`/maintenance/managed`、`/maintenance/reminders`、`/maintenance/tickets/:id`；领取、指派/转派、优先级、结果提交、图片选择/上传/清除、验收/退回、历史与附件链接、顶部提醒标记及到期提醒列表。
- 已确认规则：真实职责与配对范围授权、区域/类别停用冻结流程、账号封禁仍拒绝本人、结果提交人不能自验收、在办上限计入处理中和待验收、配置/账号/区域/类别/工单锁顺序、维修结果独立保留及工单范围下载；到期提醒阈值/频率/对象与站内渠道见 [C-IMP-006](C-IMP-006-reminders.md)。
- 交付记录与证据：各阶段 AI4SE 记录（见下方追溯）、[C-IMP-005](C-IMP-005-repair-attachments.md)、[桌面截图](evidence/c-repair-attachments-desktop.png)、[手机截图](evidence/c-repair-attachments-mobile.png)、[C-IMP-004](C-IMP-004-text-repair-workflow.md) 文字流程截图。

## 阶段提交追溯

| 阶段 | 记录/产出 | 真实提交/PR |
| --- | --- | --- |
| REQ | `C-REQ-001` 角色与需求边界 | 初始提交 [9d25995](https://github.com/l-library/fixhere/commit/9d25995)；成员前缀整理 [204f408](https://github.com/l-library/fixhere/commit/204f408) |
| DES | `C-DES-001` 基础领域；`C-DES-002` 工单契约；`C-DES-003` 身份接入；`C-DES-004` 附件契约 | [9d25995](https://github.com/l-library/fixhere/commit/9d25995)、[33f5dba](https://github.com/l-library/fixhere/commit/33f5dba)、[204f408](https://github.com/l-library/fixhere/commit/204f408)、[644e6ab](https://github.com/l-library/fixhere/commit/644e6ab)、[cd0f4b5](https://github.com/l-library/fixhere/commit/cd0f4b5)、[PR #11](https://github.com/l-library/fixhere/pull/11) |
| IMP | `C-IMP-001` 持久化；`C-IMP-002` 流转；`C-IMP-003` 集成；`C-IMP-004` 文字维修；`C-IMP-005` 结果附件；`C-IMP-006` 到期提醒 | [b5c2a29](https://github.com/l-library/fixhere/commit/b5c2a29)、[1339f23](https://github.com/l-library/fixhere/commit/1339f23)、[87e8e3b](https://github.com/l-library/fixhere/commit/87e8e3b)、[2bf9954](https://github.com/l-library/fixhere/commit/2bf9954)、[PR #7](https://github.com/l-library/fixhere/pull/7)、`00ce530`（附件投影预置）；C-IMP-005/C-IMP-006 待提交（当前分支，PR #12） |
| TST | `C-TST-001` Flyway 历史；各模块单元/MVC/隔离 PostgreSQL 集成/E2E 检查 | [204f408](https://github.com/l-library/fixhere/commit/204f408)、[1339f23](https://github.com/l-library/fixhere/commit/1339f23)、[2bf9954](https://github.com/l-library/fixhere/commit/2bf9954)；本轮检查随 C-IMP-005 待提交 |
| DEL | 本记录、SRS §10 提交引用、README/API 交付状态 | 本记录待随 Issue #10 变更提交；提交后以该提交补齐此处引用 |

## 实际验证与证据

- 后端完整验证通过：`./mvnw -B -ntp verify` —— 78 项单元/MVC、101 项隔离 PostgreSQL 集成检查，无失败、无跳过；其中 `MaintenanceIT` 31 项、`ReminderIT` 4 项。完整日志保留在本地 `/tmp/fixhere-verify.log`（不入库）。
- 前端检查通过：`npm test` 38 项、`npm run typecheck`、隔离输出目录生产构建；默认构建清理工作区 root 所有的忽略 `frontend/dist` 时遇到权限限制，未修改该外部残留，使用仓库外输出目录完成构建。
- Compose 浏览器检查：隔离项目 `fixhere-c-attachments` 上 Issue #10 的 `npm run test:e2e` 此前 5 项通过；本轮新增提醒后未重跑该套 Compose 浏览器检查。此前覆盖登录、报修、领取、上传维修图片、下载字节校验、退回、转派、第二轮独立结果附件、验收关闭、历史附件与 390px 手机视图，截图见 [桌面](evidence/c-repair-attachments-desktop.png) 与 [手机](evidence/c-repair-attachments-mobile.png)。
- 交付限制：到期提醒已实现站内列表与顶部标记，不发送邮件/短信、不做后台推送、不持久化通知记录，也不自动关闭工单；报修/评论附件绑定由各自模块推进；提醒页面与人工业务验收尚未进行，不能把自动检查通过写成已验收。当前分支的 C-IMP-005/C-IMP-006、测试、文档和证据尚未提交或推送，提交/合并需另行获得授权。
