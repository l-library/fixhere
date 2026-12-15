# B-IMP-002 报修接入共享工单

[Issue #3](https://github.com/l-library/fixhere/issues/3) · [PR #4](https://github.com/l-library/fixhere/pull/4) · [初版](B-IMP-001-reporting.md)

## 问题与选择

2026-12-15，成员 B 提出完成剩余工作后将草稿转为可评审。初版 `277ace9` 和已合入主分支的 [#2](https://github.com/l-library/fixhere/pull/2) 各自创建了 V2 工单表和事件表。AI 复核发现，单独调整版本号仍会重复建表，旧报修实体也无法和共享实体同时工作。

本次实现保留主分支 V2 和 [Ticket](../../backend/src/main/java/com/fixhere/tickets/Ticket.java)，用 `TicketEvent.submitted` 与工单一起提交。新增 [V3](../../backend/src/main/resources/db/migration/V3__ticket_comments_and_follows.sql) 只维护评论、关注和查询索引。旧演示库原样保留，独立演示改用新目录和新库。此方案待团队评审，不能将旧实验库当作共享迁移的起点。

## 接口与权限

- [查询](../../backend/src/main/java/com/fixhere/tickets/TicketLists.java) 在数据库中限定本人记录或可见摘要，再组合筛选和分页。优先级使用业务顺序，排序同值按 ID 稳定返回。
- [访问判断](../../backend/src/main/java/com/fixhere/tickets/TicketViews.java) 分离历史可读和当前可评论的条件。原处理人只靠历史关系不能写评论，关注者无权读取他人详情。每个业务请求重新解析账号，写入时先锁账号再重验，提交另锁有效区域和类别。
- 复核发现发送评论前的总数可能已过期。[沟通区](../../frontend/src/features/reporting/Conversation.tsx) 现在根据回读的分页结果定位新消息，回读失败后重试不会再次提交。

## 验证与局限

- Java 21 离线运行 `./mvnw -o -B -ntp test`，60 项通过。在临时副本中仅替换 Testcontainers 的连接配置，使用本机 PostgreSQL 17.11 为每个测试类建立独立空库。47 项集成测试通过，其中 [ReportFlowIT](../../backend/src/test/java/com/fixhere/tickets/ReportFlowIT.java) 14 项，覆盖权限、账号失效、提交事件、评论、关注、筛选和 AI 降级。
- Node 24 执行 `npm test`、`npm run build`，26 项测试、类型检查与构建通过。用隔离演示端口和本机 Chrome 运行仓库的三项 Playwright 用例。报修用例使用模拟接口，四张[页面截图](../../README.md)均来自虚构数据。
- 另用临时演示服务执行 `check_demo.py --manual`，重启后执行 `--verify-only`。用 390 像素宽的浏览器实测表单登录、原始与正式描述、提交、评论、筛选、关注和取消关注。均通过。
- 正式账号、目录行锁、地图与受控附件依赖 A，维修流转接口依赖 C。演示使用不可变测试目录，无法证明正式账号表上的锁竞争行为。本轮关闭校内推理，未测查重准确率。Docker 与 Testcontainers 原版检查以 PR 中的 CI 结果为准。
