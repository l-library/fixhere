# C-IMP-006 站内到期提醒

关联 [#6](https://github.com/l-library/fixhere/issues/6) · [#10](https://github.com/l-library/fixhere/issues/10) · [SRS 0.4](../SRS.md) · [C-IMP-005](C-IMP-005-repair-attachments.md)

## 问题、交流与判断

- SRS §9 原先将三类超时阈值与提醒方式列为待确认，代码不实现提醒。用户确认：无人领取在提交后 1 小时提醒、每 1 小时一次；处理中与待验收采用建议值；渠道为站内提醒。
- 实现选择按当前工单阶段、事件和结果时间实时派生，不新增提醒表、迁移、任务调度器或后台推送。理由是提醒内容可由既有状态和操作时间完整还原，没有已确认的已读/忽略或跨设备送达需求；避免引入额外状态与一致性负担。代价是用户未打开页面时不会收到通知，符合本次“站内”范围。
- 处理中起点取最近一次进入处理中的事件（领取、指派、转派、退回），避免把早先等待领取的时间算入处理时限；换处理人后旧处理人因实时权限检查不再命中，新处理人按新阶段起点计算。区域/类别停用时列表不含该工单，避免提示无法执行的流转。
- 区域管理员与当前处理人/报修人可能重合，返回列表按工单一行，同一人只看到一条；不额外拆分“按职责”的多条提醒。

## 实现与验证

- 后端：[ReminderService](../../backend/src/main/java/com/fixhere/tickets/ReminderService.java) 以一条 SQL 限定当前账号可见的待领取/处理中/待验收到期工单并计算阶段起点、首次/最近/下次提醒；[ReminderController](../../backend/src/main/java/com/fixhere/tickets/ReminderController.java) 提供 `GET /api/v1/reminders`，[ReminderIT](../../backend/src/test/java/com/fixhere/tickets/ReminderIT.java) 在真实 PostgreSQL 覆盖阈值、角色对象、转派重算、验收关闭、停用引用与撤权。
- 前端：[ReminderBell](../../frontend/src/features/reporting/ReminderBell.tsx) 顶部提醒标记；[Reminders](../../frontend/src/features/maintenance/Reminders.tsx) `/maintenance/reminders` 列表与分页；[Reminders.test.tsx](../../frontend/src/features/reporting/Reminders.test.tsx) 覆盖总数、条目跳转与空状态。契约见 [API 到期提醒](../../API.md#到期提醒srs-04已实现待人工验收)。
- 已执行：`./mvnw -q -Dtest=ReminderIT -Dit.test=ReminderIT failsafe:integration-test failsafe:verify`，4 项通过；完整 `./mvnw -B -ntp verify`，78 项单元/MVC、101 项隔离 PostgreSQL 集成全部通过（含 `ReminderIT` 4 项）。`npm run typecheck`、`npm test` 38 项、隔离输出目录生产构建通过。
- 六张 PUML 已同步 SRS 0.4，`plantuml -checkonly` 与 SVG 再生成通过。文档同步 SRS 0.4、API 与 README。
- 局限：未做浏览器/人工验收，未测提醒徽标每 60 秒轮询的端到端网络行为，未发邮件、短信或后台推送；不宣称人工验收通过。
