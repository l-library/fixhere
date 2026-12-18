# B-TST-001 报修联调和查重验证

2026-12-16，[Issue #9](https://github.com/l-library/fixhere/issues/9)。AI 指出，模拟上传成功不足以证明数据库回滚和权限隔离。增加真实账号、文件、评论、跨工单下载和禁用 Session 的检查，同时保留离线用例覆盖超限与网络失败。

| 检查 | 实测结果与边界 |
| --- | --- |
| 后端 `./mvnw -o -B -ntp test` | 146 项通过。包含固定短语摘要、模型响应校验、查重错例回归与文件服务。 |
| 数据库 | 104 项通过。机器没有 Docker，临时副本中把 8 个测试类的数据源改到各自独立的 PostgreSQL 17.11 数据库，保留业务测试和 Flyway 迁移，使用原项目 V1 至 V5。未执行原版 Testcontainers 验证。 |
| 前端 `vitest run`、`tsc --noEmit`、`vite build` | 53 项通过，包含提醒在 401、403 后清零停查及 503 后恢复轮询。类型检查和生产构建通过。Vite 仍提示主包超过 500 kB。 |
| 浏览器 | 以临时账号、本地 Spring Boot、Vite 和 Chrome 运行 6 项 Playwright 用例，全部通过。真实链路含图片报修与评论、按需预览、按工单下载和访问拒绝、附图维修退回与重新指派。[移动端上传重试](evidence/reporting-photos-mobile.png)和 [AI 建议](evidence/reporting-ai.png)使用模拟响应。 |
| 查重回归 | [位置与故障边界](https://github.com/l-library/fixhere/blob/19dc6363a0c8cb9cce413c85e92a942620a34d99/backend/src/test/java/com/fixhere/ai/DuplicateFeaturesTest.java) 52 项、[模拟模型回归](https://github.com/l-library/fixhere/blob/19dc6363a0c8cb9cce413c85e92a942620a34d99/backend/src/test/java/com/fixhere/tickets/DuplicateMatchingTest.java) 13 项均已计入后端测试。固定第二轮 20 个有效判定做离线回放，5 个错例得到修正，其他 15 个判定未变。 |
| 评估工具 | 10 项 Python 离线测试通过，覆盖超时排除、共同样本和零分母。校内 DeepSeek 第二轮实测共 24 次尝试，20 组可计分，误报 4 组、漏报 1 组。第三轮共 24 次尝试，23 组可计分，误报 0 组、漏报 0 组。D019 人工复核为无法判定，另有 6 组业务过滤。见[评估记录](evidence/report-duplicates.md)。 |

[ReportFlowIT](../../backend/src/test/java/com/fixhere/tickets/ReportFlowIT.java) 在推理回调内关闭候选，确认只返回其余有效工单。[IdentityReportingIT](../../backend/src/test/java/com/fixhere/tickets/IdentityReportingIT.java) 验证越权或重复绑定、失败回滚、摘要不含附件、普通关注者和跨工单读取受限、转派撤权后的历史只读与封禁失效。[浏览器测试](../../frontend/e2e/identity-reporting.spec.ts) 核对下载字节。

首次浏览器检查发现旧首页断言失效，且移动端下载文件名不符合响应头。更新首页断言，改由服务端的 Content-Disposition 提供文件名，复测通过。测试基线为 [#4](https://github.com/l-library/fixhere/pull/4) 的 `b93af29` 与本次联调的 `1a459d7`，初版实现与测试见 [`c0477ff`](https://github.com/l-library/fixhere/commit/c0477ff4db4be979fc05d892059925c4419ab826)。以上自动化结果仍需人工验收。

根据 [PR #14 评审](https://github.com/l-library/fixhere/pull/14#discussion_r4944261393)补充排次回归。共四排时，“从前数第二排”和“从后数第三排”指向同一排。模拟模型同时返回“从后数第三排”和“从前数第三排”时，后端保留前者，剔除后者。

[复查](https://github.com/l-library/fixhere/pull/14#discussion_r4944462766)发现“从北往南数第二排”和“从南往北数第三排”仍会误判。补充东南西北和未知起点用例，验证起点相反时保留匹配，起点无法识别时不按排号否决，也不向模型传递该排次或起点原文。两次评审修复均使用离线验证，表中校内模型实测数据来自修复前的评估。
