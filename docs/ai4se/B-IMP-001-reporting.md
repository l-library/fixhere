# B-IMP-001 报修提交、查重与降级

关联 [#3](https://github.com/l-library/fixhere/issues/3)。初版独立演示见 `277ace9`，接入共享模型后的接口见 [API](../../API.md#报修工作台)。

## 目标与交流摘录

1. 用户要求同步代码，开始成员 B 的开发。分工涵盖报修表单、本人工单、补充沟通、关注、AI 草稿、查重、地点提示和降级。
2. AI 发现主分支未提供账号和地点数据，提出保留登录和 CSRF 校验，在测试中注入目录，并询问查重范围与交付方式。
3. 用户确认“先在本地开发，查重暂按同区域未关闭工单，等我看完再发 PR”。
4. AI 复核发现，仅按时间取最近 20 张会漏掉更早的同地点工单，查重失败也容易被当作没有重复。实现改为先对同一区域未关闭工单排序，再限制模型输入，并分别返回草稿和查重可用性。
5. 用户反馈“前端我测试基本没问题”，希望接入本校 DeepSeek。参照同一课程已有项目和[学校平台说明](https://nic.tongji.edu.cn/fwzn/kyfw/rgznfwpt.htm)预设同济网关和 DeepSeek-V4.1-Flash。演示使用独立账号与数据库，保留 Session 和 CSRF，校内模型需要明确启用。

## 实现取舍与待评审项

- [报修服务](../../backend/src/main/java/com/fixhere/tickets/ReportService.java) 从 [校园目录接口](../../backend/src/main/java/com/fixhere/tickets/ReportDirectory.java) 获取当前有效账号和可选项。提交与事件共用事务，不等待 AI。关注使用独立摘要，不能用关注关系取得本人详情权限。
- [查重候选](../../backend/src/main/java/com/fixhere/tickets/ReportSuggestions.java) 仅传递类别和提取的地点、设施及故障词。[模型调用](../../backend/src/main/java/com/fixhere/ai/ReportAssistant.java) 分开处理草稿和查重，避免他人的原始描述进入草稿。输入脱敏依赖规则，未标注的人名仍可能漏识别。20 条上限、关键词和模型输出格式是本地实现选择，尚待团队评审。
- [表单](../../frontend/src/features/reporting/ReportForm.tsx) 在编辑、提交及离开时使旧建议失效。采用草稿保留用户的原始描述。账号、地图和文件由校园模块提供，状态变化与验收由维修模块负责。联调结果见 [B-TST-001](B-TST-001-reporting.md)。

## 初版验证记录（2026-12-14）

- Java 21 下执行 `./mvnw -o -B -ntp test`，26 项通过。其中[模型测试](../../backend/src/test/java/com/fixhere/ai/ReportAssistantTest.java)使用本地 HTTP 替身验证请求格式、无效引用、超时、限流、部分失败和诊断日志脱敏。[配置测试](../../backend/src/test/java/com/fixhere/config/AiPropertiesTest.java)检查网关地址和凭据保护。后端不预设服务地址，避免在只提供密钥和模型时将请求发往非预期的网关。地址、模型或密钥缺失时均不调用 AI。
- 在临时副本中用独立的 PostgreSQL 17.11 替换 Testcontainers 数据源，保留其余测试逻辑。运行 [FoundationIT](../../backend/src/test/java/com/fixhere/FoundationIT.java) 与 [ReportFlowIT](../../backend/src/test/java/com/fixhere/tickets/ReportFlowIT.java)，共 10 项通过。包含同区域超过 20 张工单时的排序、重复关注、会话、跨账号访问、空配置和未接入目录的检查。
- 前端改版后在 Node 24 下执行 `npm test` 和 `npm run build`，18 项测试、类型检查及构建通过。新增测试覆盖类别超过六项时按目录 ID 提交，以及开关指南时保留表单。见 [交互测试](../../frontend/src/features/reporting/ReportPage.test.tsx) 和 [请求测试](../../frontend/src/features/reporting/api.test.ts)。
- 使用本机 Chrome 和 Vite 预览运行 [Playwright 报修用例](../../frontend/e2e/reporting.spec.ts)，1 项通过。用例拦截报修接口，生成[表单](evidence/reporting-form.png)、[助手](evidence/reporting-ai.png)、[详情](evidence/reporting-detail.png)及[我的工单](evidence/reporting-mine.png)截图，验证前端交互。
- 使用模拟数据在浏览器中检查桌面及手机布局，走通生成草稿、关注、采用、提交和补充说明。模拟 AI 不可用时仍可手动提交。
- 2026-12-14 通过[本地演示](../../scripts/demo.py)和[接口检查](../../scripts/check_demo.py)走通 Vite 代理、Spring Security 表单登录、CSRF 拒绝、提交、补充、关注和无密钥降级。停止并重启服务后能查回工单和评论。数据库查询确认有提交事件及关注记录。仅测试账号和目录是临时替身。
- 2026-12-14 用户允许一次真实联调，最多两次模型调用。复用两张虚构的图书馆照明工单，调用一次 `POST /api/v1/reports/assistance`。约 0.26 秒后返回 `available=false`、`matchingAvailable=false`，未生成草稿，工单总数保持两张。该样例不能计为漏报。另行只读查询 `GET /v1/models` 收到 HTTP 403。首次联调缺少上游错误码，不能据此认定生成接口同样返回 403。
- 为便于定位失败，在后端区分草稿与查重，日志只写阶段及受控的失败类别或 HTTP 状态码，不写请求内容、模型输出、认证信息或异常原文。使用本地替身验证了错误分类与降级行为。
- 2026-12-14 用户反馈“已经重新连接通过”。随后本地只读核对显示校内 AI 模式已启用，应用及数据库就绪。`python3 scripts/check_demo.py --verify-only` 成功读回原工单、评论和关注摘要，两张虚构工单均保留。此次核对未发起模型推理，尚无重连后的草稿字段和查重命中记录，不能据此计算查重效果。
- 2026-12-14 重连后，成员 B 反馈“我测试了都没有什么问题”。本轮人工试用未发现明显问题。尚未逐项记录输入、草稿和查重结果，查重准确率仍待评估。
- 2026-12-16 已在新基线上完成[人工标注与查重实测](evidence/report-duplicates.md)。跨模块人工验收和当前分支的 Docker 全套验证仍待完成。
