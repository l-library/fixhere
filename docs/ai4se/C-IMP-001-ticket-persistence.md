# C-IMP-001 共享工单持久化边界

**目标：** 按 SRS 0.2 开始 C 的工作，先提供 B/C 共用的工单、维修结果和事件模型，不把尚未接入授权的模型开放为业务接口。

## 关键交流与判断

1. 用户要求（摘要）：阅读项目并制定 C 的实施计划。
2. AI 建议：先落地共享模型与数据库检查；账号、范围授权、文件模块目前不存在，不能用虚构账号或放宽 SecurityConfig 来绕过依赖。
3. AI 判断（人工评审通过）：只保留一个 Ticket，状态与优先级用稳定枚举，JPA `@Version` 保护旧版本覆盖；RepairResult、TicketEvent 无公共修改入口并标记 ORM 不可变，不提供删除仓库接口。
4. AI 实现判断（人工评审通过）：以复合外键约束待验收结果和事件结果属于本工单。待验收指针外键延迟到事务提交检查，避免强迫 ORM 采用特定插入/更新顺序；状态/处理人/指针组合、枚举和文本边界由数据库同时约束。

## 产出与实际验证

- [共享模型](../../backend/src/main/java/com/fixhere/tickets/)、[V2 迁移](../../backend/src/main/resources/db/migration/V2__ticket_core.sql)。保留 V1 不变，历史仍在 `public`，业务表在 `fixhere`。
- [单元测试](../../backend/src/test/java/com/fixhere/tickets/TicketTest.java)：初始值、原始/正式描述、必填及文本边界。
- [PostgreSQL 集成测试](../../backend/src/test/java/com/fixhere/tickets/TicketPersistenceIT.java)：映射、独立结果记录、跨工单/不存在结果引用、非法状态组合、延迟外键真实提交、工单/事件共同回滚，以及旧版本写入冲突。测试直接改字段仅用于持久化检查，不表示已实现业务流转。
- [基础检查](../../backend/src/test/java/com/fixhere/FoundationIT.java)：不再假定业务表为零或历史永远只有一条，继续检查迁移位置、幂等和 OpenAPI；现有 MVC 测试继续验证业务路径默认拒绝及 CSRF。
- 实际执行 `cd backend && ./mvnw -B verify`：13 个单元/MVC/配置测试、29 个集成测试通过，失败/错误/跳过均为 0；数据库仅用 Testcontainers PostgreSQL 17.12 隔离实例。未执行前端、完整 Compose 或业务端到端验收。
- README、SRS 和 API 仅同步实现状态，未改变需求基线，不升版。不修改 PUML/SVG，因为概念模型与业务规则未变。

> 工具：Pi / GPT-6.1 Sol
