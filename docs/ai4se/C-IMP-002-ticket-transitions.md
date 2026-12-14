# C-IMP-002 工单内部状态流转

**问题与建议：** 用户要求继续 C 的工作；仓库仍无 A 的真实身份、授权、引用和配置能力。AI 建议先在现有共享模型中实现 SRS 0.3 的内部状态变化，不创建 A 的空接口或假身份，也不提前开放业务 API。

**实现判断：已经过人工评审。** 沿用已确认的状态和规则，不升需求版本、不改迁移。

- [Ticket](../../backend/src/main/java/com/fixhere/tickets/Ticket.java) 增加包内领取、指派/转派、提交结果、通过/退回方法；先校验再修改，检查已持久化版本、状态、目标差异、当前处理人/结果、工单归属、自验收、理由和文本边界。非报修人通过须有管理员依据，但其职责和管理范围仍由 Service 验证。
- [TicketEvent](../../backend/src/main/java/com/fixhere/tickets/TicketEvent.java) 在修改前捕获前后状态与处理人、操作者、结果和原因，返回独立待保存事件；不引入事件溯源或通用状态机。退回清空当前指针而不覆盖旧结果；两种验收均保留处理人。版本只由 JPA 在 flush 时维护，不手动递增。
- [内部单元测试](../../backend/src/test/java/com/fixhere/tickets/TicketWorkflowTest.java) 覆盖状态矩阵、过期版本、结果跨单/跨轮、自验收、必填与长度、失败不部分修改。测试仅设置 JPA 初始版本，不在生产中注入身份替身。
- [PostgreSQL 集成测试](../../backend/src/test/java/com/fixhere/tickets/TicketPersistenceIT.java) 演练完整两轮维修与转派的提交、结果/事件快照、各阶段版本和在办状态集合计数；flush 后失败时工单、结果、事件共同回滚。两个真实事务同时领取同单，只有一个提交且不留下失败方事件。

**实际验证：** 在 `backend/` 执行 `./mvnw -B verify`，39 个单元/MVC/配置测试和 32 个隔离 PostgreSQL 集成测试通过，无失败、错误或跳过；其中新增 26 个单元测试、3 个集成测试。README、API 与 SRS 仅同步实现现状，需求版本仍为 0.3。

**边界：** 同单竞争测试证明的是 JPA 乐观锁兜底，不是 A/C 行锁协议、同人跨单上限或撤权/停用竞态已验证。身份、配对范围、引用停用、人员级锁与上限、附件、优先级调整、授权列表、历史查询及业务 HTTP 错误映射仍待相应入口接入；本轮未改安全配置、未新增 Controller，未执行前端或端到端测试。

> 工具：Pi / GPT-6.1 Sol
