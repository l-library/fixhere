# B-REQ-001 报修、关注和重复提示的验收边界

[Issue #9](https://github.com/l-library/fixhere/issues/9) 追踪 [PR #4](https://github.com/l-library/fixhere/pull/4) 文字报修之后的缺项。依据 [SRS 0.4](../SRS.md) FR-07、AC-04、AC-06 至 AC-11 及[附件契约](../ac-contract.md) §10 核对。

- 成员 B 指定“查重暂按同区域未关闭工单”。AI 建议在模型返回后再核对一次，以排除推理期间已验收关闭的工单。查重只提示，用户仍可关注或继续新建。
- 关注不能获取他人原文、身份、沟通、精确位置、附件或验收权。摘要无法安全生成时保留类别与进度。可选图片由本人上传，绑定失败保留文本，手工报修不依赖 AI。维修结果附件归 C。
- 成员 B 已独立复核，导出的 24 组候选中有 9 组重复、14 组不同。D019 缺少具体灯位，成员 B 确认为“无法判定”。[复核表](evidence/report-duplicates-review.csv)含上述 24 组及 6 组业务过滤结果。只用有人工判定且模型返回有效结果的样本计分。样本、过滤及实测边界见[评估说明](evidence/report-duplicates.md)。

本轮按已有规则修复，未新增业务角色、状态或权限。[API 补充说明](../../API.md#查重与提示约定)固定本次候选排序、模型输出及提醒口径，团队尚未确认的细节继续待评审。最初需求基线为 `644e6ab`，当前 SRS 0.4 见 `1a459d7`，附件契约为 [#11](https://github.com/l-library/fixhere/pull/11) 的 `cd0f4b5`。
