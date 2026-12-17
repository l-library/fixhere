# B-TST-007 独立样本漏报与候选摘要回归

2026-12-17 · 成员 B · [Issue #9](https://github.com/l-library/fixhere/issues/9) 合并后的本地优化，待团队评审和关联提交。

## 问题与判断

[第三轮实测](evidence/report-duplicate-groups-r3.md)的 G 组 27 条可判候选全部正确。另一次同版本校内实测使用独立构造、先人工标注的 H 组。12 组全部返回，10 条重复均被检索到，但最终提示全空。20 条不同均正确排除，6 条无法判定单列。H 组的可判准确率等于全部判不同的 20/30，存在明显泛化风险。

原系统只保留最终提示。离线重建发现旧规则对 G 的 11 条重复均提取到具体故障，对 H 的 10 条重复均没有提取到。H09A、H09B 的设备编号不同，旧摘要均为“办公设备 / 东侧”。用户要求“按照方案计划进行优化”。AI 建议将设备、位置、故障和时间信息分别归一化，避免根据单条样本追加特例。

## 修改范围

- [AssetPosition](../../backend/src/main/java/com/fixhere/ai/AssetPosition.java) 在位置中识别带设备上下文的短编号、共用座位和隔间计数起点。[PlaceEvidence](../../backend/src/main/java/com/fixhere/ai/PlaceEvidence.java) 区分房间和设备号。未给出可靠编号时不作同号推断。
- [IncidentEvidence](../../backend/src/main/java/com/fixhere/ai/IncidentEvidence.java) 将现象归入受控词汇，标明间歇、已修复及维修后再次发生。遇到否认、多个故障或信息不足时限制自动补充。[候选提取](../../backend/src/main/java/com/fixhere/tickets/ReportSuggestions.java) 保留原有部件提示，其他候选可使用通用现象。外发字段不放入他人原始描述或任意地标。
- [查重逻辑](../../backend/src/main/java/com/fixhere/ai/DuplicateFeatures.java) 仅在模型返回有效列表、设备与故障均有充分证据时补充。编号、同房间同侧设备及时间处理的边界仍待评审。不调整同区未关闭过滤、查询排序、20 条上限、工单写入或用户操作。

## 离线验证

本轮未请求校内模型。以归档的系统最终提示模拟模型返回，G 组沿用 31 条候选，4 条无法判定，其余 27 条保持判对。H 共 36 条候选，其中 30 条可判。

| H 组检查 | 修改前 | 修改后 |
|---|---:|---:|
| 重复候选具体故障特征非空 | 0/10 | 10/10 |
| 同组人工结论不同但摘要相同 | 1 对 | 0 对 |
| 固定历史空提示时判对 | 20/30 | 23/30 |
| 固定历史空提示时误报 | 0/20 | 0/20 |
| 固定历史空提示时漏报 | 10/10 | 7/10 |
| 极端模拟全部选中时误报 | 20/20 | 12/20 |

空提示下补回 H08B、H08C、H09A，仍漏报 H02A、H03A、H04A、H07C、H09C、H11B、H11C。真实模型看到新版摘要后的判断和耗时尚未测量。H 已用于调试，后续泛化复核另用独立数据。两批外部回归数据保留在本地交付目录，原始 H 样本指纹为 `4694f211f11dfd310eb1ec6929e4ab61682582b65d87b1f54a5309f79553503d`。

- [新增反例与归一化测试](../../backend/src/test/java/com/fixhere/ai/EquipmentEvidenceTest.java)及[模拟服务测试](../../backend/src/test/java/com/fixhere/tickets/DuplicateMatchingTest.java)在 603 项后端测试中通过。评估脚本 24 项测试通过。G 前两轮与四组补测分别通过 89、89、64 种有序返回组合检查。
- 本地交付目录的 `优化后离线回归/回归.py --check` 枚举 G 的 76 种、H 的 96 种无序提示集合，另有指标与逐项 CSV。归档和当前代码指纹分别以 `cda2b7ed`、`cebf0125` 开头。
- 仓库内可用 JDK 21 在 backend 运行 `./mvnw -o test`，在仓库根目录运行 `python3 -B -m unittest discover -s scripts` 和 `python3 -B scripts/replay_grouped_duplicates.py --check-orders`。上述命令无需真实模型或密钥。
