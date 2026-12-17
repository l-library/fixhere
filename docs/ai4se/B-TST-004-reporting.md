# B-TST-004 座板回弹漏报与模型超时

2026-12-16 · 成员 B · [Issue #9](https://github.com/l-library/fixhere/issues/9) 合并基线 `f5f9bc7` 加本地改动。实现判断待团队评审，待关联后续提交。

**离线回放只改变 G01A。** [第二轮实测](evidence/report-duplicate-groups-r2.md)有 19 条可计分，原先唯一的漏报已在回放中补回。G02、G06、G08 保留超时状态。这一离线阶段校内调用为 0。随后另行授权的[四组校内复测](evidence/report-duplicate-groups-focus4.md)均成功返回，G01A 得到提示，G08 仍有一漏一误。

## 漏报原因与修复边界

成员 B 要求“先解决G01A漏报和模型超时问题，先进行离线测试”。G01A 进入了候选列表。先前发出的摘要仅保留“桌椅”和“从后数第4排”，没有描述故障部件或排内位置。AI 建议保留原有检索范围和等待上限，先恢复必要的候选特征，分开检查规则和响应时限。

| 候选 | 现在保留的关键线索 | 处理 |
| --- | --- | --- |
| G01A | 从后数第 4 排、靠过道、座板回弹 | 同一阶梯厅共 6 排，换算为从前数第 3 排。与新报修位置、部件及故障一致，补充提示 |
| G01B | 从前数第 4 排、外侧、座板回弹 | 排号不同，排除 |
| G01C | 第 3 排、靠过道、椅背破损 | 明确坐板正常，本地核对后排除 |

[座位比较](../../backend/src/main/java/com/fixhere/ai/Seating.java)要求同一座区和计数轴。反向换算还要求总排数明确，排号有效。普通排号按从前数处理，仅适用于前后轴。总排数不明、存在多个座位或另有座号时不做反向补充。座区名称只在本地比对。[故障特征](../../backend/src/main/java/com/fixhere/ai/FaultEvidence.java)将回弹与座板关联，避免把回弹正常、无法回弹、椅背或桌板的动作当成同一故障。

[服务端](../../backend/src/main/java/com/fixhere/ai/ReportAssistant.java)仍要求先得到完整有效的查重结果，再在已发送候选内核对和补充。包括空列表在内的合法返回均可核对。超时、限流、截断、越界和格式无效时不做补充。工单始终由用户决定关注或新建。

## 第二轮固定提示回放

[虚构样本](evidence/report-duplicate-groups.csv)和[人工标注](evidence/report-duplicate-groups-review.csv)均未变。36 条中过滤跨区或已关闭的 5 条，31 条合格。4 条无法判定单列，27 条人工可判。历史超时涉及其中 8 条，G02C 只按无法判定统计一次。

| 口径 | [第二轮校内实测](evidence/report-duplicate-groups-2026-12-16-r2.json) | [本轮离线回放](evidence/report-duplicate-groups-r2-offline.json) |
| --- | ---: | ---: |
| 有效判定覆盖 | 19/27 | 19/27 |
| 判对 | 18/19 | 19/19 |
| 正确提示 | 7/8 | 8/8 |
| 正确排除 | 11/11 | 11/11 |
| 误报、漏报 | 0、1 | 0、0 |

[回放脚本](../../scripts/replay_grouped_duplicates.py)核验归档指纹和候选顺序，按当时服务端的最终提示重建模拟返回。历史超时用本机 503 检查不可用分支，计分保留原状态。修改前复现 18/19，修改后仅 G01 从空列表变为 G01A。两轮各自的 9 个有效组分别通过 89 种有序返回组合检查。样本已参与调试，回放无法衡量新样本准确率、模型自身能力或真实延迟。

## 超时与降级

- 参照同课程旧项目的同济网关请求格式，仅对同济标准地址和 `DeepSeek-V4.1-Flash` 组合请求关闭额外推理并限制输出长度。查重按实际候选数分配输出，草稿另设上限。其他配置保持原有请求字段。离线测试只校验序列化结果。后续四次查重均有完整响应，网关内部是否执行该开关无法单独确认。
- 草稿和查重并发时共用同一截止时间，默认仍为 25 秒。收到非 200 响应头就报告对应状态，避免正文卡住把 429 限流记成超时。单项失败保留另一项结果，无自动重试。[前端](../../frontend/src/features/reporting/ReportForm.tsx)等待 8 秒后可停止，65 秒后结束浏览器等待，覆盖服务端最长 60 秒和传输余量。手动提交始终可用。停止等待无法保证上游撤回已经受理的请求。
- 本机回环服务使用 450 毫秒测试时限。分别给 G02 模拟无响应头、G06 模拟部分正文后卡住、G08 模拟每 100 毫秒发少量正文。各 3 次，均报告超时，实耗 451–465 毫秒。另 3 次 429 正文卡住均在 2–4 毫秒报告限流，随后的 3 次正常请求均成功。加 1 次预热共 16 次本机请求。故障类型由测试注入，真实网关超时原因未知。

## 复现与验证

在仓库根目录使用 JDK 21、已缓存的 Maven 依赖、Python 3、Node 24 和已安装的前端依赖执行。命令无需模型密钥。

```sh
python3 -B scripts/replay_grouped_duplicates.py --round 2 --check-orders
python3 -B scripts/replay_grouped_duplicates.py --round 1 --check-orders
python3 -B scripts/score_grouped_duplicates.py --labels docs/ai4se/evidence/report-duplicate-groups-review.csv --results docs/ai4se/evidence/report-duplicate-groups-r2-offline.json
python3 -B -m unittest discover -s scripts -p 'test_*duplicates.py'
(cd backend && ./mvnw -o test)
(cd frontend && node_modules/.bin/tsc --noEmit && node_modules/.bin/vitest run && node_modules/.bin/vite build)
```

- 后端 350 项单元测试、前端 60 项测试、Python 20 项检查通过，类型检查与生产构建通过。见[部件与排号](../../backend/src/test/java/com/fixhere/ai/DuplicateFeaturesTest.java)、[多候选组合](../../backend/src/test/java/com/fixhere/tickets/DuplicateMatchingTest.java)、[响应校验](../../backend/src/test/java/com/fixhere/ai/ReportAssistantTest.java)和[界面降级](../../frontend/src/features/reporting/ReportPage.test.tsx)。
- 按 [B-TST-002](B-TST-002-reporting.md) 的隔离方式，用临时 PostgreSQL 17.11 和 8 个独立库跑通 108 项集成测试。另核对 12 组真实 SQL 查询与本机请求，31 条摘要和候选顺序一致，无人工标签或工单 ID。原版 Testcontainers 待 CI 核验。
- 本机 Chrome 跑通 6 项仓库端到端测试。附加临时场景用 Spring 和隔离库登录、创建三张座椅工单，模型服务仅在回环地址模拟。正常、仅查重超时、仅草稿超时、两项超时均符合预期，随后手工提交保留原始字段。另在手机宽度验证停止等待、超时和迟到响应。

## 后续四组校内实测

成员 B 接受先核对上次漏报和超时组的建议，限定“最多4次校内deepseek接口”，指定 G01、G02、G06、G08。2026-12-16 23:06 开始，实际调用 4 次，无探测、重试或草稿。候选范围和计分口径由[离线对比脚本](../../scripts/compare_grouped_duplicates.py)核实，[对比测试](../../scripts/test_compare_grouped_duplicates.py)覆盖范围错配、日志不一致和未知标注等情况。

[四组对照](evidence/report-duplicate-groups-focus4.md)中，四组均在 0.733–1.211 秒内完成，G01 从 40.154 秒降至 1.126 秒，G01A 已提示。G02、G06、G08 上次均超时，本次新增 8 条可计分候选。G08B 漏报、G08C 误报。AI 建议下一步离线验证座椅固定件松动和明确稳固的区别，待评审。
