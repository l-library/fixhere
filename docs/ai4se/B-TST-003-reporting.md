# B-TST-003 多候选查重的误报与漏报回归

2026-12-16 · 成员 B · [Issue #9](https://github.com/l-library/fixhere/issues/9) 合并基线 `f5f9bc7` 加本地改动。待团队评审和关联后续提交。

## 判断与取舍

[上次校内实测](evidence/report-duplicate-groups.md)取到了全部 11 条已知重复候选。问题集中在比较环节，包含部件混淆、否定词丢失、同一组漏掉多个匹配。模型内部原因无法从最终提示推断。AI 建议保留查询范围，先修复特征表达，再用原来的错误提示检验服务端规则。成员 B 要求“先把这次发现的误报和漏报问题处理掉，先进行离线测试”。

- [候选摘要](../../backend/src/main/java/com/fixhere/tickets/ReportSuggestions.java)继续使用类别和受控词汇。[故障特征](../../backend/src/main/java/com/fixhere/ai/FaultEvidence.java)区分当前故障、正常部件和已恢复的现象。[位置特征](../../backend/src/main/java/com/fixhere/ai/PlaceEvidence.java)只在本地比对归一化地点，任意地标和本地比较键均不进入查重请求。保留原来的查询、排序和 20 条上限。
- [查重服务](../../backend/src/main/java/com/fixhere/ai/ReportAssistant.java)要求逐一比较。只有整个返回列表校验成功后，才按[比较规则](../../API.md#查重与提示约定)过滤冲突，保留模型相对顺序，再按原候选顺序补充具体位置与单一故障均一致的工单。提示仍需用户核对，工单不自动合并。
- 只写楼名、方向不明、同一描述出现多个设备编号、修复后再次发生等情况可能无法确定同一次故障。补充规则取保守范围。超时、无效结果、被排除的候选不触发补充。原有饮水台卡住的唯一匹配条件保持独立。

## 同一批候选的离线对照

使用冻结的[虚构报修](evidence/report-duplicate-groups.csv)、[人工标注](evidence/report-duplicate-groups-review.csv)和[校内最终提示](evidence/report-duplicate-groups-2026-12-16.json)。校内评估没有保存模型原始文本。回放把当时最终提示的候选编号映射为模拟返回下标，通过本机 HTTP 服务交给现有比较流程。改动前回放复现了原有 4 条误报和 8 条漏报。修复后的[独立结果文件](evidence/report-duplicate-groups-offline.json)标记为 `mock`。

| 指标 | 原校内实测 | 固定旧提示的离线回放 |
| --- | ---: | ---: |
| 有效判定覆盖 | 19/27 | 19/27 |
| 正确提示 | 1/9 | 9/9 |
| 正确排除 | 6/10 | 10/10 |
| 误报 | 4/10 | 0/10 |
| 漏报 | 8/9 | 0/9 |

| 处理方式 | 涉及候选 | 依据 |
| --- | --- | --- |
| 排除误报 | G04A、G07B | 窗锁与窗扇推拉不同，冷水口与热水口也不同 |
| 排除误报 | G09A、G11A | 明确没有异响，实际问题分别是无法关门、制冷失效 |
| 补回漏报 | G03B、G05B | 水槽下软管渗漏，地下楼层相同且从东数第二个柜门打不开 |
| 补回漏报 | G06A、G06B、G07C | 同侧吹风机不加热可同时命中两条，冷水口无水单独核对 |
| 补回漏报 | G09B、G10C | 玻璃门开合异响，左侧灯架朝向偏移 |
| 补回漏报 | G12B | 保留 G12A，追加同楼层、同一角落的顶部渗水工单 |

原有 7 条正确判定均保持。5 条跨区域或已关闭工单仍被过滤。G02C、G04B、G05A、G09C 的人工判断仍为“无法判定”。G01、G02、G08 共 3 组超时，覆盖 8 条可判候选及已单列的 G02C。回放以本机 HTTP 503 快速检查不可用分支，保留历史超时状态，真实超时路径由本机延迟测试覆盖。

**适用范围**　上述离线回放的校内调用为 0。这批样本已用于规则调试，结果只能验证已知场景。回放无法衡量新提示词对真实模型的影响、网关耗时或未见过的故障。

## 后续校内复测

成员 B 随后要求“用原来的 12 组样本重新评估优化后的查重效果”，另行授权最多 12 次。AI 建议固定候选和标签，单列两轮都能计分的候选，避免把超时组变化当作错误修正。2026-12-16 执行 12 次查重，未重试。详见[两轮校内实测对比与复核命令](evidence/report-duplicate-groups-r2.md)。

共同计分的 16 条从判对 6 条变为 16 条，修正 4 条误报和 6 条漏报。两条吹风机漏报所在的 G06 本次超时，未获得实测修复证据。G01A 首次有效时发生漏报。本轮 19 条可计分候选中最终判对 18 条。对排次与座椅特征、响应时限的后续建议待评审，本次评估未改业务代码。

## 复现与验证

在仓库根目录使用 JDK 21、Python 3 和已缓存的 Maven 依赖。脚本不读取校内密钥。省略 `--check-orders` 可只回放历史结果。追加 `--output` 和一个不存在的文件名可另存结果。

```sh
python3 -B scripts/replay_grouped_duplicates.py --check-orders
python3 -B scripts/score_grouped_duplicates.py --labels docs/ai4se/evidence/report-duplicate-groups-review.csv --results docs/ai4se/evidence/report-duplicate-groups-offline.json
python3 -B -m unittest discover -s scripts -p 'test_*duplicates.py'
(cd backend && ./mvnw -o test)
```

- [离线回放](../../scripts/replay_grouped_duplicates.py)在 9 个有效组中枚举空列表、部分选择、全选及各自的排列。5 组各 2 个候选，4 组各 3 个候选，合计 5 × 5 + 4 × 16 = 89 种组合。已知标签及返回顺序均符合预期。人工标签只用于计分。18 项 Python 检查通过。
- 后端 273 项单元测试通过。见[特征边界](../../backend/src/test/java/com/fixhere/ai/DuplicateFeaturesTest.java)、[多候选回归](../../backend/src/test/java/com/fixhere/tickets/DuplicateMatchingTest.java)和[模型响应校验](../../backend/src/test/java/com/fixhere/ai/ReportAssistantTest.java)。[历史单候选](evidence/report-duplicates.md)第二轮 20 个有效判定仍仅修正 D003、D013、D015、D018、D020，第三轮 23 个判定保持。D019 仍单列。
- 按 [B-TST-002](B-TST-002-reporting.md) 的本机隔离方式，以临时 PostgreSQL 17.11 替代容器启动，8 个测试库的 108 项集成测试通过，0 跳过。另对 12 组虚构数据运行实际候选查询，逐项核对 31 条脱敏摘要与顺序，未传人工标签、工单编号，也未生成草稿。本机未运行原版 Testcontainers，待 CI 验证。
