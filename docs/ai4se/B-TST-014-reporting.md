# B-TST-014 查重建议交由报修人核对

[PR #21 评审](https://github.com/l-library/fixhere/pull/21#issuecomment-7810476957)指出，不同学校的设施和表述不同，专项规则可能隐藏有用建议。成员 B 同意按 [FR-07](../SRS.md#fr-07-重复提示与关注) 由用户决定是否关注或新建。

## 复现与修订

用固定模型响应运行 [ReportAssistantTest](../../backend/src/test/java/com/fixhere/ai/ReportAssistantTest.java) 的三项回归。修订前两项失败，修订后三项通过。

| 模型返回 | 原版 `04152d2` | 本次修订 |
| --- | --- | --- |
| 建议匹配，双方填写的楼层有差异 | 本地规则剔除 | 展示建议供用户核对 |
| 座位描述相近，判定 `UNKNOWN` | 本地规则补成匹配 | 不补选 |
| 判定 `DIFFERENT` | 未选中 | 不补选 |

移除专项语义判定和补选。保留同区域未关闭范围、摘要脱敏、下标与响应完整性校验、返回前的状态复查及超时降级。关键词仍用于候选排序和限制外发信息。没有建议或查重不可用时，用户可另开同区域未关闭工单列表，原表单保留。

## 验证与限制

- 后端 `./mvnw -o -B -ntp test` 通过 140 项。前端 `tsc --noEmit`、`vite build` 和 `vitest run` 通过，含 125 项测试。`python3 -B -m unittest discover -s scripts` 通过 10 项。集成和浏览器测试见 [PR 检查](https://github.com/l-library/fixhere/pull/21/checks)。
- 以上验证固定输入下的处理行为。候选上限、摘要信息损失和模型误判仍可能导致漏报或误报。此次未调用校内模型，不能用[旧版实验和样本](https://github.com/l-library/fixhere/tree/04152d27291bf78e9a7fae9bfae297381464fa47/docs/ai4se)的准确率描述当前版本。
