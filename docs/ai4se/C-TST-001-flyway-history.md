# C-TST-001 Flyway 历史位置漂移

**问题：** Compose 容器重建后，迁移安装时间变化，看似持久化失败。AI 检查发现 PostgreSQL 集群 ID 未变，原 public 历史仍在；真正原因是默认 `search_path` 含 `$user`，与账号同名的 `fixhere` schema 建立后，Flyway 第二次启动换了历史表位置。删除卷重试会掩盖问题并丢失数据。

关键指令来自用户的初始约定（摘要）：实际验证重启持久化，不删除现有数据。AI 排查与回复（摘要）：先比较集群及两张历史表，确认数据未丢；固定历史位置并增加同名账号场景的回归检查，再重建容器验证。

**处理：** 设置 `spring.flyway.default-schema: public`；回归测试使用 fixhere 账号/数据库，确认历史固定 public，重复 migrate 执行数为 0。属于既定持久化要求的实现纠错，无需升级 SRS；修复的人工评审仍待完成。

产出与验证：

- [配置](../../backend/src/main/resources/application.yaml)、[FoundationIT](../../backend/src/test/java/com/fixhere/FoundationIT.java)：回归检查随 `./mvnw verify` 实际通过。
- [重启证据](evidence/persistence.txt)：重建前后集群 ID 与原历史行时间相同，没有删卷或重置。
- [基础检查输出](evidence/checks.txt)：已有实测摘要；Windows、远程 CI、真实 AI 和备份恢复未执行，不据此宣称通过。

为保留诊断，本机把重复历史表移动到 `skeleton_diagnostics.flyway_schema_history`，未删除原始历史或数据。该 schema 不属于迁移，新环境不会产生；后续清理由操作者决定。

> 工具：Pi / GPT-6.1 Sol
