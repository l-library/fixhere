# B-TST-012 逐项实测与故障证据核对

2026-12-17 · 成员 B · FR-07 / FR-09 · 关联 [Issue #9](https://github.com/l-library/fixhere/issues/9) · 实现待团队评审

本页记录接入新版主线前的实测和回放。与新版公开字段、独立助手和 AI 描述草稿的兼容性验证见 [B-TST-013](B-TST-013-reporting.md)。

## 问题与决策

[B-TST-010](B-TST-010-reporting.md) 发现了证据缺失和同请求结果波动。[B-TST-011](B-TST-011-reporting.md) 引入了逐项校验和共用截止时间。之后对六组各实测两次，逐项回答仍有 3 次漏报、2 次误报。AI 建议分开检查模型原答、冲突剔除及本地补入，保留待定标签和失败请求。本轮实施了以下修改。

- [ReportAssistant](../../backend/src/main/java/com/fixhere/ai/ReportAssistant.java) 在已配置的同济 Flash 地址默认用逐项协议。一次请求内每个已发送候选必须有且只有一个合法判定。校内逐项查重设 `temperature=0`，草稿不变。沿用 [MatchAnswer](../../backend/src/main/java/com/fixhere/ai/MatchAnswer.java) 的整体验证和失败降级。没有切换供应商、追加请求或延长应用的 25 秒时限。
- [ReportSuggestions](../../backend/src/main/java/com/fixhere/tickets/ReportSuggestions.java) 按协议默认开启受控观察摘要。新 [ReferenceEvidence](../../backend/src/main/java/com/fixhere/ai/ReferenceEvidence.java) 将物理编号与显示内容分开比较，考虑观察方向、相对次序及入口。只向候选附加受控关系词，不将其他人的原文、任意标识、比较键或工单 ID 传给模型。类别名不选择处理模板。
- [DuplicateFeatures](../../backend/src/main/java/com/fixhere/ai/DuplicateFeatures.java) 和新 [FailureSequence](../../backend/src/main/java/com/fixhere/ai/FailureSequence.java) 联合核对具体对象和异常过程。缺字段保留为未知。仅在位置与独立异常证据同时成立、没有已知冲突时补充。明确否定仅在座区、总排数、相反起点、换算后排号、侧别及故障部件都可核实时允许纠正。详见 [API 约定](../../API.md#查重与提示约定)。
- 保留两项 Spring 回退开关。`fixhere.ai.complete-decisions=false` 和 `fixhere.ai.general-evidence=false` 可切回仅列命中项的协议与原摘要。其他供应商默认使用该组合。回退保留输入检查、超时降级及确定冲突检查。没有修改业务响应、权限、状态、候选排序或数据库。

## 实测与回放

只用 G、H、I、J 既有虚构数据，按题号交错，固定顺序。每轮 48 个请求，139 对候选，40 正、79 负、20 待定，计分 119 对。另有 G 业务过滤 5 对。每次仅查重，不生成草稿、不传标签、不重试。校内 `DeepSeek-V4.1-Flash` 共 144 次，其中 48 次排查，冻结版本后两轮各 48 次。验证时限 60 秒，应用默认时限另作敏感性分析。原始请求和回答均留在仓库外。

| 版本和来源 | TP / FP / FN / TN | 准确率 | 精确率 | 召回率 | F1 | 均值 / P95（毫秒） |
| --- | --- | --- | --- | --- | --- | --- |
| 上次全量 P4 实测 | 29 / 1 / 11 / 78 | 89.92% | 96.67% | 72.50% | 82.86% | 3786 / 29562 |
| 本轮排查实测 | 35 / 2 / 5 / 77 | 94.12% | 94.59% | 87.50% | 90.91% | 1068 / 2359 |
| 冻结版实测一 | 39 / 0 / 1 / 79 | 99.16% | 100% | 97.50% | 98.73% | 2451 / 11258 |
| 冻结版实测二 | 39 / 0 / 1 / 79 | 99.16% | 100% | 97.50% | 98.73% | 1926 / 8109 |
| 交付版回放第一轮原答 | 40 / 0 / 0 / 79 | 100% | 100% | 100% | 100% | 无新增调用 |
| 交付版回放第二轮原答 | 40 / 0 / 0 / 79 | 100% | 100% | 100% | 100% | 无新增调用 |

两轮校内验证的 96 个回复均通过逐项校验，278 项齐全，20 对待定每轮仅 H06A 被提示。人工未确定场地编号，不计对错。人评明确的 119 对中，两次提示一致 117 对。G、J 两轮均为 27/27、31/31，H 为 29/30、30/30，I 为 31/31、30/31。原先波动的六组两次共 32 个可判观测均正确。重复请求只验证稳定性。

**重要差异**。第一轮 H07C、第二轮 I02A 的原答为 `UNKNOWN`，冻结版缺少足够的本地补入条件。修后分别联合核对同一具体场所的唯一停滞读数，以及同一入口松手时的冲击与连杆垂落后需手扶缓闭的关系。叙述中的观察者座位不当成设备排号。补充反例发现相同读数会掩盖设备编号和恢复状态，已分别核验位置标识、对象唯一性和维修后的实际异常。模拟反例修前失败 48/162 对，修后 162/162 通过，含 9 对正对照。重复换场景的构造只用于测试边界。

**固定回答的对照**。两轮模型原选合计 55 TP、6 FP、25 FN、152 TN。冻结版补回 23 次，剔除 6 次，余 2 次漏判。交付版在本地重建的 96 份逻辑请求与实测参数、提示和顺序一致，直接回放同一批原答补回剩余 2 次。将同一批答案交给本轮修改前的代码则有 12 FN、4 FP。旧代码会生成不同消息，最后一项对照仅用于判断后处理。固定交付版而把所有 `UNKNOWN` 改成 `DIFFERENT` 产生 23 FN。反向假设全部选中会留下 49/79 个误报，不能放宽全局条件。

**局限**。一项校内请求耗时 25.409 秒，其中 25.403 秒在等响应头。按 25 秒模拟，该组应降级，正例计漏判，失败负例单列。不能把 60 秒实测外推成默认时限下不会失败。交付版未再发起校内调用。上述数据均已参与调试，尚不能据此证明独立泛化，也没有测量全库前 20 条的检索召回率。

## 验证和复现

使用 JDK 21、Python 3 及项目现有依赖。可在仓库根目录复现自动化检查。

```sh
(cd backend && ./mvnw -o -B -ntp test)
python3 -B -m unittest discover -s scripts
(cd frontend && npm test && npm run build)
```

后端 827 项、脚本 30 项、前端 74 项通过，类型检查和构建成功。另用本机临时 PostgreSQL 17.11 和模拟助手运行 `ReportFlowIT`，仅在隔离副本替换容器夹具，19 项通过。未运行 Docker 全套集成。前端仍有主包体积告警。

- [ReferenceEvidenceTest](../../backend/src/test/java/com/fixhere/ai/ReferenceEvidenceTest.java)、[FailureSequenceTest](../../backend/src/test/java/com/fixhere/ai/FailureSequenceTest.java)、[ObservationSummaryTest](../../backend/src/test/java/com/fixhere/tickets/ObservationSummaryTest.java) 和 [ReportAssistantTest](../../backend/src/test/java/com/fixhere/ai/ReportAssistantTest.java) 覆盖未见设备、模糊描述、否定与恢复、同号异物、多个正例、20 项乱序回复和协议开关。
- [诊断入口](../../scripts/diagnose_duplicates.py) 为历史对照保留独立参数。只有显式传入两个参数才模拟当前校内默认组合。有原受控文件时，设 `DATA` 为冻结数据目录，`OUT` 为仓库外尚不存在的输出目录。下列命令仅用本机回环服务。`fixed` 用历史提示模拟原答，不能重现校内评分。
- 264 份既有原答及逆序、漏项、重复项共 732 次本地回放通过。另穷举 2,832 种四态组合及发送顺序、正反回复顺序共 33,344 次，未见 ID 错映或集合漂移。未测试模型对换序的敏感性。
- 本轮修改前、冻结实测、交付代码指纹前缀分别为 `409aa6b921e1`、`1f4d324408d7`、`dcbcc576e78e`。这些是诊断源码指纹，Git 提交待关联。下一轮应冻结代码和配置，按独立事件隔离样本。先测检索覆盖，再测逐项判断、端到端误报漏报与降级。

```sh
python3 -B scripts/diagnose_duplicates.py --mode offline --datasets GHIJ \
  --data "$DATA" --out "$OUT" --experiment fixed --complete-decisions --general-evidence
```
