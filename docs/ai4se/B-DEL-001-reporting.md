# B-DEL-001 成员 B 交付与依赖

[Issue #9](https://github.com/l-library/fixhere/issues/9) 的本地联调基于 [#13](https://github.com/l-library/fixhere/pull/13) 已合并版本 `e03d69e` 和 [#12](https://github.com/l-library/fixhere/pull/12) 的合并版本 `1a459d7`。校内查重第一轮基于 `00ce530`，第二轮和第三轮在 `1a459d7` 及本地 B 修改上完成，两次查重实现由源码指纹区分。详见[实测记录](evidence/report-duplicates.md)。实现与自动化测试见本次评审分支提交 [`c0477ff`](https://github.com/l-library/fixhere/commit/c0477ff4db4be979fc05d892059925c4419ab826)。本地验证、CI 和团队评审分别记录。

| 阶段 | 现有证据和可追溯的提交 |
| --- | --- |
| 需求 | [B-REQ-001](B-REQ-001-reporting.md) 对照主分支 `1a459d7` 的 SRS 0.4 |
| 设计 | [B-DES-001](B-DES-001-reporting.md) 对照主分支 `cd0f4b5` 的附件契约 |
| 实现 | [B-IMP-001](B-IMP-001-reporting.md)、[B-IMP-002](B-IMP-002-shared-tickets.md) 的文字报修与 AI 基线在 `b93af29` |
| 测试 | [B-TST-001](B-TST-001-reporting.md) 扩展 `b93af29` 已有测试，本轮新增检查见 [`c0477ff`](https://github.com/l-library/fixhere/commit/c0477ff4db4be979fc05d892059925c4419ab826) |
| 交付 | [Issue #3](https://github.com/l-library/fixhere/issues/3) 与 [PR #4](https://github.com/l-library/fixhere/pull/4) 已交付至 `b93af29`。[Issue #9](https://github.com/l-library/fixhere/issues/9) 随 [PR #14](https://github.com/l-library/fixhere/pull/14) 合入主分支 [`f5f9bc7`](https://github.com/l-library/fixhere/commit/f5f9bc7747c9fc7098ec3e80c7be38deb39f19cb) 后关闭 |

共享提交作为上下文依据。团队评审时请核对以下内容。

- 已接入 C 的 V5、工单下载接口与站内提醒。仅保留主分支下载实现。维修结果上传及到期提醒见已关闭的 [#10](https://github.com/l-library/fixhere/issues/10)。
- 参照[查重约定](../../API.md#查重与提示约定)确认候选排序与提示方式。成员 B 已复核样本。优化前的校内第二轮实测有 20 组可计分，误报 4 组、漏报 1 组。优化后校内复测有 23 组可计分，误报 0 组、漏报 0 组。详情见[评估结果](evidence/report-duplicates.md)第 8 节。
- 2026-12-16，[合并后 CI](https://github.com/l-library/fixhere/actions/runs/49779461066) 在 `f5f9bc7` 通过 146 项后端单元测试、104 项集成测试、53 项前端测试和 6 项浏览器测试。评审分支 `af402ee` 和 `b1929ea` 的方向修复仅作离线回归。合并后新增工作的验证见 [B-TST-002](B-TST-002-reporting.md)。
- 另见成员 B 后续[独立多候选实测](evidence/report-duplicate-groups.md)。本地版本的 12 组校内实测中 3 组超时，19 条可计分，误报 4 条、漏报 8 条。后续 [B-TST-003](B-TST-003-reporting.md) 在固定提示的离线回放中修正这些错误，待评审补充提示的边界。历史单候选实测和离线回放均不能替代新样本的真实评估。
- [优化后校内复测](evidence/report-duplicate-groups-r2.md)确认上轮 12 条错误中 10 条已修正，另 2 条因 G06 超时未验证。G01A 首次有有效结果，出现漏报。两轮共同可计分的 16 条均判对，后端规则在这部分样本上对最终结果有决定性作用。
- [B-TST-004](B-TST-004-reporting.md)用第二轮归档离线补回 G01A，验证反向计数、单项超时和保留手工报修。离线阶段未调用校内模型。[后续四组实测](evidence/report-duplicate-groups-focus4.md)按单独授权共调用 4 次，均成功。G01A、G06A 和 G06B 均已命中，G08B 漏报、G08C 误报。
- [B-TST-005](B-TST-005-reporting.md)在同一批四组提示的离线回放中补回 G08B、排除 G08C。其余三组保持原结果。支架与地面固定件的归类待评审。
- [B-TST-006](B-TST-006-reporting.md)验证 G02 的灯罩、开关和灯杆编号。修复后能排除模拟错选的 G02A、G02B，保留 G02C 的原选择。当时仅做离线测试，灯具部件的排除条件待团队评审。
- [第三轮校内实测](evidence/report-duplicate-groups-r3.md)于 2026-12-17 按授权完成 12 次查重，无超时或重试。两轮全量共同可判的 19 条中找回 G01A，原先超时的 8 条可判候选本轮全部判对。与最近四组补测相比，G08 由提示 C 改为只提示 B。G02C 本轮被提示，人工无法判定，仍不计分。
- 报修和评论图片的跨角色人工验收、团队对查重口径的确认仍待记录。最终源码包按 [CONVENTIONS](../../CONVENTIONS.md#ai4se) 保存所引提交的原始 Git 证据。

## 逐候选查重与新版报修流程

- [B-TST-007](B-TST-007-reporting.md)、[B-TST-008](B-TST-008-reporting.md) 和 [B-TST-009](B-TST-009-reporting.md) 记录从新表达、位置关系和候选语义中发现的错误。
- [B-TST-010](B-TST-010-reporting.md) 与 [B-TST-011](B-TST-011-reporting.md) 记录同版本诊断、逐项判定和超时处理。两轮校内实测与离线修复效果分开列在 [B-TST-012](B-TST-012-reporting.md)。
- [B-TST-013](B-TST-013-reporting.md) 记录适配主线公开字段、独立助手和新版描述草稿后的回归结果。新样本验证和团队人工验收仍待完成。
