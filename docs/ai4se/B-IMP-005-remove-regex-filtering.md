# B-IMP-005：取消 AI 正则内容筛选与公开摘要脱敏

## 判断与确认

候选工单此前按故障和地点词表抽词。复核发现，`灯坏了` 与 `灯没坏` 得到相同片段，座椅描述可能被抽成空串，路灯杆编号也会丢失。隐私正则同时误判 `电话线路断了`、`手机充电插座松动`、`请找维修工具检查门锁`，使普通描述被隐去或整份草稿被拒绝。继续扩充词表不能可靠保留语义。

AI 建议区分内容筛选与结构、权限校验。用户明确要求删除 AI 链路中的正则处理，个人信息由用户负责；确认连带范围后，又明确要求“公开摘要的脱敏也一起取消”。据此将需求更新为 [SRS 1.1](../SRS.md)。范围已获用户确认；完成实现与自动检查后，用户明确确认本轮修改验收通过，待团队评审。

## 实现边界

- [ReportSuggestions](../../backend/src/main/java/com/fixhere/tickets/ReportSuggestions.java) 删除词表和抽词，候选使用类别、完整正式描述与具体位置。[ReportCandidates](../../backend/src/main/java/com/fixhere/tickets/ReportCandidates.java) 删除正则关键词排序，保留同区域未关闭、非空位置全文相等优先、创建时间降序及 ID 升序、最多 20 条。
- [ReportAssistant](../../backend/src/main/java/com/fixhere/ai/ReportAssistant.java) 删除规则脱敏、NFKC/不可见字符处理、敏感候选排除和输出内容拒绝；所有候选按原顺序发送。保留响应结构、长度、非空、类别和下标校验、地点原文引用、截止时间及独立降级。草稿仍只整理故障，不将模型提示词当作隐私保证。
- [TicketViews](../../backend/src/main/java/com/fixhere/tickets/TicketViews.java) 与 [TicketLists](../../backend/src/main/java/com/fixhere/tickets/TicketLists.java) 原样返回保存的公开文本；[ReportForm](../../frontend/src/features/reporting/ReportForm.tsx) 不再因 `[已隐去]` 拒绝草稿。
- 公开投影仍不增加人员字段、内部原始描述、沟通、附件或事件。候选只发给返回下标与枚举的查重请求，不进入自由文本草稿请求。状态复查、Session/CSRF、受控下载和不记录正文/密钥的日志边界不变。
- 不修改数据库、依赖、URL 规范化及防 NUL 等无关校验。API 和受影响的领域图、报修时序图已同步；旧 AI4SE 记录及模型评估描述的是历史版本，不能用来宣称本次改动提高了准确率。

## 实际验证

- `backend/./mvnw verify`：164 项单元/MVC 测试及 121 项集成测试通过；集成测试只使用 Testcontainers 临时 PostgreSQL。
- [ReportAssistantTest](../../backend/src/test/java/com/fixhere/ai/ReportAssistantTest.java) 覆盖输入原样发送、所有候选下标、普通故障词/联系方式/占位符输出可用，以及既有无效结构与超时降级。
- [DuplicateMatchingTest](../../backend/src/test/java/com/fixhere/tickets/DuplicateMatchingTest.java) 覆盖否定、词表外描述、长文本、设施编号和房间方向保留；[ReportFlowIT](../../backend/src/test/java/com/fixhere/tickets/ReportFlowIT.java) 覆盖公开列表/详情/匹配摘要一致、不扩大字段和权限、取消关键词排序后的候选上限。
- `frontend/npm test`：128 项通过；`frontend/npm run build`：类型检查及构建通过，仍有大体积 chunk 提示。当前环境为 Node 26.15.0，尚未在项目约定的 Node 24 下复测。
- 两张受影响的 PUML 已用 `plantuml -tsvg -charset UTF-8` 重新生成 SVG。
- PR #24 的浏览器 CI 暴露出一条遗漏的旧 NFKC 断言：[identity-reporting.spec.ts](../../frontend/e2e/identity-reporting.spec.ts) 仍期待中文逗号转成半角。已改为精确断言原文，不恢复已取消的归一化，也不放宽为模糊匹配。独立 Compose 项目、随机凭据和全新卷中执行 `CI=true npm run test:e2e -- --workers=1`，7 项浏览器测试全部通过；使用本地 Node 26，远程 Node 24 的修复后 CI 尚待重跑。
- 未调用真实模型。原功能改动已获用户验收；本次只同步与该契约一致的浏览器断言。真实提交关联留待阶段整理。
