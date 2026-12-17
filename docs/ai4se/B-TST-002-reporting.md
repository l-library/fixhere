# B-TST-002 合并后的报修边界与批量查询验证

2026-12-16。基线为 [Issue #9](https://github.com/l-library/fixhere/issues/9) 对应的 [PR #14](https://github.com/l-library/fixhere/pull/14) 合并版本 [`f5f9bc7`](https://github.com/l-library/fixhere/commit/f5f9bc7747c9fc7098ec3e80c7be38deb39f19cb)。本页保留当时的本地验证结果。主线后续改用脱敏的公开故障字段，已移除固定短语摘要。当前投影和独立助手的复验见 [B-TST-013](B-TST-013-reporting.md)。

## 问题与取舍

1. 成员 B 要求复查合并后的问题和可独立进行的工作。AI 在 19 个定向场景中复现 6 个失败，另有 2 项体验问题，建议先修复排次误排除、否定词误标和末页空白，再验证草稿保留和批量查询。
2. 成员 B 回复“按照计划进行优化修复”。实现沿用[现有查重约定](../../API.md#查重与提示约定)，保留人工选择和手工提交。不同方向的两排可能指同一位置，后端只取消不可靠的排号否决，仍由用户核对。公开摘要仍只能取固定短语或留空。实现细节及跨角色人工验收待团队评审。
3. 历史样本已参与调优。成员 B 此前对 D019 的判断为“信息不足，明确标成无法判定”，本轮沿用这一判断。新样本另行保存，避免混算，也未补写人工标签。

## 回归结果

| 检查 | 原有表现 | 本地复测与证据 |
| --- | --- | --- |
| 9 个排次场景 | “从北往南数，第二排”和“从南往北数，第三排”丢失起点，括号注释也会被忽略 | 两种反向计数均保留匹配，同向异排仍排除。未知或冲突起点不生成排次提示。见[特征测试](../../backend/src/test/java/com/fixhere/ai/DuplicateFeaturesTest.java)和[模拟模型回归](../../backend/src/test/java/com/fixhere/tickets/DuplicateMatchingTest.java) |
| 7 个摘要场景 | “水管没漏水，阀门松动”显示渗漏，“漏水已修好，窗户关不上”仍显示渗漏 | 分别显示“部件松脱”和“开合异常”。“灯不亮”和“空调不制冷”保留正常提示。旧版固定短语摘要及其测试已随新版公开字段移除，现行测试见 [B-TST-013](B-TST-013-reporting.md) |
| 3 个界面场景 | 从详情取消末页唯一关注后返回空页，采用标题后丢失查重建议，空白描述缺少反馈 | 返回有效页并保留筛选和排序。未改变查重输入时保留建议，位置改变后提示可再查。空白描述聚焦并播报原因。见[页面测试](../../frontend/src/features/reporting/ReportPage.test.tsx)及[新版采用草稿后的模拟页面](evidence/reporting-applied.png) |

同一组 19 个场景从 11 项符合预期提升至 19 项。扩测发现“没在漏水”“未继续滴水”及后一分句“问题已解决”等 7 个反例，补充了语气词和空格处理。当时的 27 项摘要单元测试均通过。旧版 [ReportFlowIT](../../backend/src/test/java/com/fixhere/tickets/ReportFlowIT.java) 还核对列表、摘要详情和查重结果三处都只显示当前症状。

固定历史第二轮 20 个有效判定的离线回放仍修正 D003、D013、D015、D018 和 D020，其余 15 个未变。加入按组查重入口后，重新回放得到的 20 组特征与判定均与改动前一致。本次回放不消耗校内额度。

随后成员 B 完成[独立评估](evidence/report-duplicate-groups.md)的 31 条人工标注并授权最多 12 次校内查重。为避免逐条调用和重复生成草稿，评估共用正式查重逻辑，每组一次，最多 20 个候选。先用隔离 PostgreSQL 确认顺序，再以本地模拟服务核对请求字段，保留实测中的失败和超时记录。详见[只查重测试](../../backend/src/test/java/com/fixhere/ai/ReportAssistantTest.java)和[离线计分测试](../../scripts/test_grouped_duplicates.py)。

## 关注状态查询

使用相同的 [ReportFlowIT](../../backend/src/test/java/com/fixhere/tickets/ReportFlowIT.java) 数据，在隔离数据库分别测量旧、新查询实现。计数范围为本次查重中经 `JdbcClient` 读取 `ticket_follow` 的 SQL，未计入其他 SQL 或模型耗时。

| 命中工单数 | 原实现 | 批量查询后 |
| --- | --- | --- |
| 0 | 0 | 0 |
| 1 | 1 | 1 |
| 20 | 20 | 1 |

[批量读取](../../backend/src/main/java/com/fixhere/tickets/TicketLists.java)同时核实当前账号、原始候选范围、区域和未关闭状态。[建议组装](../../backend/src/main/java/com/fixhere/tickets/ReportSuggestions.java)保留匹配顺序。测试还核对不同账号的关注标记，以及推理期间已关闭的候选不会返回。

## 本地验证范围

- 后端初次 181 项单元测试通过，新增多候选请求检查后 182 项全部通过。108 项数据库测试通过，未跳过。本机无 Docker，使用临时副本将 8 个集成测试类分别连接至隔离的 PostgreSQL 17.11 数据库，保留项目迁移及业务断言。原版 Testcontainers 待 CI 运行。
- 前端 58 项测试、TypeScript 类型检查和生产构建通过。Vite 仍提示入口包超过 500 kB。[浏览器用例](../../frontend/e2e/reporting.spec.ts)等共 6 项通过，覆盖模拟 AI、上传失败重试及本地服务的[真实跨角色链路](../../frontend/e2e/identity-reporting.spec.ts)。
- 16 项 Python 离线测试通过，包含[多候选计分](../../scripts/test_grouped_duplicates.py)的漏召回、误报、超时、无法判定、样本完整性、标签隔离和重复执行保护。[B-DEL-001](B-DEL-001-reporting.md)单列合并基线的远程 CI。
