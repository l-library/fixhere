# B-TST-006 灯具部件和灯杆编号查重

2026-12-16 · 成员 B · [Issue #9](https://github.com/l-library/fixhere/issues/9) 合并基线 `f5f9bc7` 加本地改动。下列识别规则待团队评审，后续提交待关联。

**G02 的 16 种有效模拟回复中，最终提示含 A 或 B 的组合从 14 种降到 0 种。** G02C 仍由模型选择，保留原人工标签“无法判定”。成员 B 要求“先解决G02A和G02B潜在的误报问题，优化灯具部件识别和灯杆编号匹配，先进行离线测试”。本轮校内调用为 0。

## 为什么要改

[四组校内实测](evidence/report-duplicate-groups-focus4.md)的 G02 最终提示为空。[上一版离线检查](B-TST-005-reporting.md)发现，假如模型选中 A 或 B，原规则会直接保留。新报修在园艺室外第 5 号路灯，灯罩掉了一角，夜里仍能正常发光。AI 建议分开核对灯具部件、开关状态和设备编号，保留人工无法确定的候选供用户核对。

| 候选 | 新版候选摘要中的关键线索 | 服务端处理 |
| --- | --- | --- |
| G02A | 灯杆 5 号、照明无法关闭、灯具外壳完好 | 同号。关不掉且外壳明确完好，与本次灯罩破损不符，排除 |
| G02B | 灯杆 6 号、灯罩破损 | 故障相似，编号不同，排除 |
| G02C | 灯杆 5 号、灯罩破损、门口 | 同号和相似描述不足以确认同一次故障。选中时保留，未选时不补充 |

[编号提取](../../backend/src/main/java/com/fixhere/ai/DuplicateFeatures.java)将“第 5 号路灯”“路灯杆 05 号”“灯杆五号”归到同一编号。前后缀均可识别，数字编号限 1 至 3 位正整数，中文数词支持一至九十九。只有双方编号都明确、唯一且不同时，才据此排除。楼号、日期、从某处数第几盏、多个编号或模糊指代不作为确定的灯杆号。灯杆编号从[房间号判断](../../backend/src/main/java/com/fixhere/ai/PlaceEvidence.java)和[候选的普通位置词](../../backend/src/main/java/com/fixhere/tickets/ReportSuggestions.java)中分离。检索范围、排序和候选上限保持不变。

[部件识别](../../backend/src/main/java/com/fixhere/ai/FaultEvidence.java)区分灯罩、照明开关、灯架和闪烁。“能正常发光”无法证明可以关灯。“外壳完好”单独出现时也不能推断灯罩状态。只有同一灯具的唯一已识别故障是无法关闭，才把明确的外壳完好作为排除灯罩破损的依据。明确提到另一盏灯、编号冲突、存疑或描述前后矛盾时不据此排除。查重失败仍允许手动报修。

## 验证结果

使用同一份[虚构样本](evidence/report-duplicate-groups.csv)和[人工标签](evidence/report-duplicate-groups-review.csv)，在本机模拟服务枚举空列表、部分、全部及不同顺序的有效回复。编号和人工标签均不进入模拟请求正文。

| 观察项 | 修复前 | 修复后 |
| --- | ---: | ---: |
| 原候选顺序下最终提示含 A 或 B | 14/16 | 0/16 |
| 6 种候选顺序交叉检查，最终提示含 A 或 B | 84/96 | 0/96 |
| 模拟选中 A 时仍提示 A | 66/66 | 0/66 |
| 模拟选中 B 时仍提示 B | 66/66 | 0/66 |
| C 的选择与模拟回复一致 | 96/96 | 96/96 |

同一回复可以同时选中 A 和 B，各行不能相加。96 种组合来自同一条报修，只检验规则，不能作为模型误报率或新样本准确率。固定上次服务端最终提示时，[前一版回放](evidence/report-duplicate-groups-focus4-offline.json)和[本版回放](evidence/report-duplicate-groups-g02-offline.json)均判对 11/11，G02C 不计分。本次未测真实模型表现或延迟。

- [特征测试](../../backend/src/test/java/com/fixhere/ai/DuplicateFeaturesTest.java)和[模拟响应测试](../../backend/src/test/java/com/fixhere/tickets/DuplicateMatchingTest.java)包含在 530 项后端单元测试中，全部通过。另核对 5,193 种灯杆编号写法，同号及相邻异号双向比较通过。
- 四组 64 种有效回复及两轮历史记录各 89 种有效回复通过。两轮各 19 条可计分，结果与上一版相同。历史超时仍按不可用处理。24 项评估脚本测试通过。
- 临时 PostgreSQL 17.11 替代容器后，108 项集成测试通过。另核对 12 组共 31 个候选，检索顺序保持，只有 G02 的候选故障摘要改变。原版容器测试待 CI 核验。
- 6 项仓库浏览器测试及 1 项临时 G02 场景通过。模拟服务选 A、B 时页面无相似提示，选 A、B、C 时只显示 C。模拟超时后仍可手动提交。

## 复现

在仓库根目录使用 JDK 21、Python 3 及已缓存的 Maven 依赖执行。命令无需模型密钥。第一条核对 G02 原候选顺序的 16 种回复，第二条扩展到四组全部有效回复。

```sh
python3 -B scripts/replay_grouped_duplicates.py --focus --check-orders G02
python3 -B scripts/replay_grouped_duplicates.py --focus --check-orders
python3 -B scripts/score_grouped_duplicates.py --labels docs/ai4se/evidence/report-duplicate-groups-review.csv --results docs/ai4se/evidence/report-duplicate-groups-g02-offline.json
python3 -B -m unittest discover -s scripts -p 'test_*duplicates.py'
(cd backend && ./mvnw -o test)
```
