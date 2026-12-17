# B-IMP-004 AI 草稿整理后的故障描述

- 阶段：IMP
- 状态：已实现并通过自动检查；用户已确认本轮修改验收通过；待团队评审，未合并
- 关联：[Issue #17](https://github.com/l-library/fixhere/issues/17) · [SRS 0.8](../SRS.md) · [API.md](../../API.md) · 分支 `fix/17-ai-draft-description`

> 工具：Pi / DeepSeek V4.1 Flash

## 问题与关键判断

[Issue #17](https://github.com/l-library/fixhere/issues/17) 指出，AI 草稿只整理标题、类别和位置，没有整理故障描述。核对确认问题存在：`ReportAssistant.Draft` 只有 `title/categoryId/locationText`，提示词不要求描述输出，解析器只接受三个字段，前端采用草稿时把助手原文直接填入正式描述。原实现因此无法实现“整理后描述供用户确认，同时内部保留助手原文”的语义。

用户进一步明确字段用途：`originalDescription` 保留用户在助手输入区提供的原始描述；`description` 是 AI 整理后的正式故障描述，用户采用草稿后可在唯一描述框继续编辑。手工报修仍将当前输入同时用于两者。该判断记录的是用户对 Issue #17 的实现要求，不代表需求或界面已获人工验收。

实现取舍：

- 草稿 JSON 增加必填字符串 `description`，整理时只表达原文已有的故障现象和影响，不补造位置、故障原因、时间、严重程度等事实，不含个人信息；上限 5000 字。
- 后端保留“结构化草稿整体有效”的校验边界：缺失、空白、超长、敏感内容或含 `[已隐去]` 的描述使整份草稿无效，按 AI 降级处理；独立查重结果仍可用。避免向前端展示不完整或不应展示的描述，也不阻断手工报修。
- 前端只在明确采用后写入主表单；整理后的描述填入唯一可编辑的描述框，内部仍保存该次助手原文，用户后续编辑只修改正式描述。未配置、失败或无效草稿不清除输入。
- 不新增依赖、数据库迁移或工单持久化结构；只扩展 AI 建议响应中的草稿对象，沿用既有接口和降级机制。

## 主要产出

- 后端：[ReportAssistant.java](../../backend/src/main/java/com/fixhere/ai/ReportAssistant.java) 增加 `Draft.description`、提示词约束、字段存在性/长度/非空白/敏感校验；[ReportAssistantTest.java](../../backend/src/test/java/com/fixhere/ai/ReportAssistantTest.java) 更新边界样例并增加缺失、空白、超长、敏感与 null 描述拒绝测试，确认草稿降级时查重仍可用。
- 前端：[types.ts](../../frontend/src/features/reporting/types.ts) 增加草稿描述字段；[ReportForm.tsx](../../frontend/src/features/reporting/ReportForm.tsx) 在预览中展示描述，采用时优先填入整理结果，保留助手原文供提交；[ReportPage.test.tsx](../../frontend/src/features/reporting/ReportPage.test.tsx) 更新采用、编辑后提交和缺省描述回退断言；[reporting.spec.ts](../../frontend/e2e/reporting.spec.ts) 更新模拟 AI 流程和提交载荷断言。
- 文档：[SRS 0.8](../SRS.md) 更新 FR-03、FR-08、FR-09、核心模型、AC-21 与版本记录；[API.md](../../API.md) 和 [README.md](../../README.md) 同步草稿契约与当前说明；六张 PlantUML 图版本更新并重生成 SVG，其中[报修时序图](../diagrams/report-sequence.puml)补充描述整理、采用与降级语义。

## 实际验证与局限

- 后端：`./mvnw verify` 通过；单元/MVC 146 项、PostgreSQL 集成 109 项，均无失败、错误或跳过。
- 前端：`npm run typecheck`、`npm test -- --run --reporter=dot`、`npm run build` 通过；13 个测试文件、90 项测试。构建仍有既存单 chunk 超过 500 kB 警告，未在本任务处理。
- 浏览器：启动本地 Vite 后运行 `npx playwright test e2e/reporting.spec.ts --project=chromium --grep "reporter reviews AI suggestions"`，1 项通过，覆盖独立输入、未采用不改表单、采用后描述取自草稿及提交载荷；未运行完整 E2E 套件或隔离 Compose 全链路。
- 图：`plantuml -tsvg -charset UTF-8 docs/diagrams/*.puml` 重新生成六张 SVG。
- 验收与局限：用户已确认本轮修改验收通过，尚待团队评审与合并，不代表整个项目、真实模型效果或生产部署验收通过。未调用真实外部模型，自动测试和 E2E 使用模拟响应，只验证解析、边界、采用流程与降级，不代表真实模型整理质量。
