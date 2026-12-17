# B-TST-005 座椅支架松动与椅背划痕查重

2026-12-16 · 成员 B · [Issue #9](https://github.com/l-library/fixhere/issues/9) 合并基线 `f5f9bc7` 加本地改动。实现判断待团队评审，后续提交待关联。

**离线回放中，G08 由只提示 C 变为只提示 B。** 其余三组提示与顺序均保持。成员 B 要求“先解决G08B漏报和G08C误报问题，先进行离线测试”。本轮校内调用为 0。

## 查重依据

[上次四组实测](evidence/report-duplicate-groups-focus4.md)中，三个候选都已检索到。原候选摘要只保留“桌椅”或“桌椅 椅”，不足以区分支撑部件松动与表面划痕。AI 建议保留原检索范围，补足故障部件和明确正常的证据，复用已有的[排号换算](../../backend/src/main/java/com/fixhere/ai/Seating.java)。

新报修称北看台共八排，从南往北第六排最左边的座椅支架松动。反向计数得到从北数第三排（8 + 1 − 6 = 3）。

| 候选 | 本机核对的新版故障摘要 | 判定依据 |
| --- | --- | --- |
| G08A | 桌椅 座椅支架松动 椅 | 同样松动，但从北数第四排，继续排除 |
| G08B | 桌椅 座椅支架松动 椅 | 从北数第三排左端，座椅下方连接地面的螺丝松动，补充提示 |
| G08C | 桌椅 椅背划痕 座椅支架稳固 | 同一位置，原文明确支架很稳，与新报修的支架松动冲突，排除 |

[故障特征](../../backend/src/main/java/com/fixhere/ai/FaultEvidence.java)区分支架、底座、地面固定件与靠背。单说“坐着晃”“螺丝松了”不足以补充，单说“靠背有划痕”也不足以认定支架稳固。疑问、历史描述、相互矛盾或指向另一把椅子的表述不能单独决定支架状态。[位置核对](../../backend/src/main/java/com/fixhere/ai/DuplicateFeatures.java)要求双方故障唯一且相同、座区和排号可核实、排内位置一致。未发送的候选、超时和无效响应均不补充。不自动合并工单。

## 四组固定提示回放

[回放脚本](../../scripts/replay_grouped_duplicates.py)核验[虚构样本](evidence/report-duplicate-groups.csv)、[人工标注](evidence/report-duplicate-groups-review.csv)和归档指纹。历史记录只保存服务端最终提示，按当时的候选顺序重建模拟返回。修复前先复现四组原提示，再用相同输入核对新代码。G02C 仍按人工无法判定单列。

| 指标 | [原校内实测](evidence/report-duplicate-groups-2026-12-16-focus4.json) | [修复后离线回放](evidence/report-duplicate-groups-focus4-offline.json) |
| --- | ---: | ---: |
| 判对 | 9/11 | 11/11 |
| 正确提示 | 3/4 | 4/4 |
| 正确排除 | 6/7 | 7/7 |
| 漏报 | 1（G08B） | 0 |
| 误报 | 1（G08C） | 0 |

- G08 的三个候选可组成 16 种有效有序回复，包含空列表。只提示 B 的情况从 3 种增至 16 种。再交换候选输入顺序，6 × 16 种组合均只提示 B。这些是同一组的规则检查，不能算作新增样本。
- G01、G02、G06 各 16 种有序回复的处理与修复前相同。G02 原实测提示为空，回放也为空。额外模拟中，若错误选中 G02A 或 G02B，现有规则仍会保留该选择。G02 的灯具问题留待单独评估。
- 两轮历史 12 组回放各 19 条可计分，结果与既有离线记录相同，每轮各 89 种有效回复通过。历史超时组仍记作不可用。本轮不能推断真实网关的原始选择、响应时间或新样本表现。

## 复核

在仓库根目录使用 JDK 21、Python 3 和已缓存的 Maven 依赖，无需配置模型密钥。

```sh
python3 -B scripts/replay_grouped_duplicates.py --focus --check-orders G08
python3 -B scripts/score_grouped_duplicates.py --labels docs/ai4se/evidence/report-duplicate-groups-review.csv --results docs/ai4se/evidence/report-duplicate-groups-focus4-offline.json
python3 -B -m unittest discover -s scripts -p 'test_*duplicates.py'
(cd backend && ./mvnw -o test)
```

[特征边界](../../backend/src/test/java/com/fixhere/ai/DuplicateFeaturesTest.java)和[模拟响应测试](../../backend/src/test/java/com/fixhere/tickets/DuplicateMatchingTest.java)包含在 422 项后端单元测试中，全部通过。24 项查重脚本测试通过。临时 PostgreSQL 17.11 替代容器后，108 项集成测试通过。另核对 12 组共 31 个候选的检索与脱敏，只有 G08 的故障摘要改变。6 项仓库浏览器测试与 1 项临时 G08 场景通过。模拟服务仅返回 C 时，报修页面仅收到 B。查重超时时仍可手动提交。原版容器测试待 CI 核验。
