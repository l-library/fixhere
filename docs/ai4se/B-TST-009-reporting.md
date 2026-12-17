# B-TST-009 行进方向、多候选与超时降级

2026-12-17 · 成员 B · [Issue #9](https://github.com/l-library/fixhere/issues/9) 后续优化 · 本地实现，待评审与关联提交

## 问题与判断

[B-TST-008](B-TST-008-reporting.md) 后的校内实测中，H、I 合计 61 条可判候选，正确 52 条、误报 1 条、漏报 8 条。I10C 的两人从桥的相反两端数板，描述都写了第二块。H09 整组候选摘要和顺序没有变化，H09C 却从命中变成漏报。H04 耗时 43.445 秒，超过生产默认的 25 秒，仍在评估的 60 秒上限内。单次耗时无法证明延迟发生在哪一段。

用户要求“继续按照计划处理优化”。AI 建议保留计数起点，结合位置和当前异常核对多条候选，并隔离超时影响。当前方案只在校验完整模型回复后补充提示。I02A 只有二楼大阶梯教室和门上连杆异常的线索，缺少能对应到 201 教室的证据，暂不自动补入。

## 修改与边界

- [RoutePosition](../../backend/src/main/java/com/fixhere/ai/RoutePosition.java) 在本地比较起终点、入桥位置及板号。候选中不传地标名称。反向行走本身不足以区分桥中部的板。
- [LocatedFault](../../backend/src/main/java/com/fixhere/ai/LocatedFault.java) 和 [AssetPosition](../../backend/src/main/java/com/fixhere/ai/AssetPosition.java) 核对设施位置、故障现象和部件。多台设备共享同一相对位置、跨楼同房号、手动冲水也失败、不同跑道等反例限制补充。规则见 [API](../../API.md)。
- [ReportAssistant](../../backend/src/main/java/com/fixhere/ai/ReportAssistant.java) 在两个分支完成处理时分别校验截止时间。慢响应不能补入工单，已完成的草稿可保留。[ReportForm](../../frontend/src/features/reporting/ReportForm.tsx) 在查重状态缺失时提示不可用，等待中防重复请求，允许停止后重新检查。未改默认超时和候选检索条件。

## 离线验证

本轮校内调用 0 次。历史日志只保留最终提示，回放将它们作为固定选择模拟有效回复。G 沿用第三轮，H 用第三轮，I 用第二轮。另枚举各组全部选择子集，按候选顺序回放。过滤 5 条，人工无法判定 15 条，均不计分。

| 样本 | 固定回放判对数 | 误报 | 漏报 |
|---|---:|---:|---:|
| G | 27 → 27 / 27 | 0 → 0 | 0 → 0 |
| H | 25 → 30 / 30 | 0 → 0 | 5 → 0 |
| I | 27 → 30 / 31 | 1 → 0 | 3 → 1 |
| H、I | 52 → 60 / 61 | 1 → 0 | 8 → 1 |

I10C 被排除。补回 H02A、H04A、H09C、H11B、H11C、I02C、I12B。268 种选择中 30 种输出有变化，未发现错拦已选正例、误补负例或颠倒保留项顺序。对 H、I 模拟全空列表会漏掉 8/18 个正例，模拟全选仍会误报 33/43 个负例。三组已用于开发，不能据此估计新版真实准确率、耗时或泛化能力。

- 在 `backend` 执行 `./mvnw -o test`，675 项通过。见 [方向和位置反例](../../backend/src/test/java/com/fixhere/ai/LocatedFaultTest.java)、[有效回复与顺序](../../backend/src/test/java/com/fixhere/tickets/DuplicateMatchingTest.java) 及 [响应超时](../../backend/src/test/java/com/fixhere/ai/ReportAssistantTest.java)。
- 在 `frontend` 使用已安装的 Vitest、TypeScript 和 Vite 执行测试、类型检查与生产构建，65 项测试通过。见 [页面降级测试](../../frontend/src/features/reporting/ReportPage.test.tsx)。构建仍有大文件提示。
- 在仓库根目录执行 `python3 -B -m unittest discover -s scripts`，24 项通过。本地评估目录 `方向与多候选离线回归` 中的 `回归.py` 和 `核对请求.py` 分别核对固定输入及本机模拟服务。36 组请求的 103 条候选与重建摘要相符。外部样本和原始记录保留在本地。
