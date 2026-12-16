# C-IMP-005 · 维修结果附件绑定与受控下载

- 阶段：IMP / TST
- 状态：AI 实现与自动检查完成，待人工评审与业务验收
- 关联：[Issue #10](https://github.com/l-library/fixhere/issues/10) · [SRS 0.3](../SRS.md) · [A/C 契约 §10](../ac-contract.md) · [A-IMP-001](A-IMP-001-attachment-binding.md)
- 分支：`feat/c-repair-attachments-parallel`（PR #12）；评审与验收前不提交或推送。

> 工具：Pi / DeepSeek V4.1 Flash

## 关键判断

1. 复用 A 已实现的文件上传、绑定与内部读取能力，以及 V5 的共享 `ticket_attachment` 表；C 只补齐维修结果提交时绑定图片、按工单读取权限下载，不新增公开文件路由，不改变文件元信息与上传限制。维修结果、事件与附件绑定在同一外层事务中保存；任一步失败整体回滚，避免出现有结果无绑定或部分绑定。
2. 前端沿用“先上传文件，再提交维修结果”的契约：用户选择图片时只做 1–5 张、单张 50 MiB、合计 100 MiB 的前端预检；点击提交才上传，成功后再提交结果。上传或绑定失败保留文字输入和已选文件，不自动重试；失败后用户可清除图片改为纯文字提交。结果冲突时已上传文件仍可复用，避免重复上传。
3. 维修结果图片只属于对应结果，不随工单或其他结果共享可见性；报修人验收、退回及历史查看都通过已有工单读取权限校验。每轮结果独立绑定自己的文件，退回后再提交不会覆盖上一轮结果或附件。`GET /api/v1/tickets/{ticketId}/attachments/{fileId}` 先复用 `TicketViews.requireReadable`，再校验文件属于该工单的工单附件、评论附件或维修结果附件，最后读取已绑定文件字节；响应使用附件下载与 `nosniff`，不暴露存储路径。
4. 结果提交人仍不能验收自己的结果；维修职责不自动获得验收权限，系统管理职责不自动获得工单权限。不新增迁移、依赖或 AI 调用。现有 A 的上传大小/图片解码/像素上限继续生效，C 不复制另一套文件校验规则。
5. 超时阈值与提醒方式仍未确认，本轮不猜测数值，不实现无人领取/处理超时/待验收提醒或自动关闭；[SRS 第 9 节](../SRS.md#9-明确待细化事项)只明确“确认前不实现”。文字与附件绑定完成不代表提醒需求已实现。

## 产出与实际验证

- 后端：[MaintenanceController](../../backend/src/main/java/com/fixhere/tickets/MaintenanceController.java) 的工单范围附件下载端点；[MaintenanceService](../../backend/src/main/java/com/fixhere/tickets/MaintenanceService.java) 的结果提交绑定与事务回滚、读取权限复用；[TicketAttachments](../../backend/src/main/java/com/fixhere/tickets/TicketAttachments.java) 的结果归属绑定、按结果归属与工单归属判断；[MaintenanceDtos](../../backend/src/main/java/com/fixhere/tickets/MaintenanceDtos.java) 去除维修结果附件的禁用限制。
- 前端：[WorkflowActions](../../frontend/src/features/maintenance/WorkflowActions.tsx) 的图片选择、预检、上传、清除与失败保留；[maintenance/api.ts](../../frontend/src/features/maintenance/api.ts) 的上传请求；[WorkflowActions.test.tsx](../../frontend/src/features/maintenance/WorkflowActions.test.tsx) 覆盖上传成功绑定、上传失败保留文字并可清除为纯文字、冲突后复用上传文件及原有权限/状态行为。
- 后端测试：[MaintenanceIT](../../backend/src/test/java/com/fixhere/tickets/MaintenanceIT.java) 新增并覆盖结果图片独立绑定、只读权限复用、非法归属拒绝、绑定失败回滚结果与事件、下载失败不落库；本轮目标测试 31 项通过。
- 实际执行：`backend/./mvnw -B -ntp verify` 通过，78 项单元/MVC 检查、97 项隔离 PostgreSQL 集成检查（含 `MaintenanceIT` 31 项）全部无失败、无跳过；`frontend/npm test` 35 项通过，`npm run typecheck` 通过；生产构建输出到仓库外临时目录通过（工作区原有无权限清理的 root 所有 `frontend/dist` 仍存在，未修改）。前端构建仍有原有大 chunk 提示，本轮未做无关分包调整。
- 真实 Compose 浏览器检查：隔离项目 `fixhere-c-attachments`，独立端口与临时凭据文件放在仓库外。`npm run test:e2e` 5 项全部通过；`maintenance.spec.ts` 新增真实图片上传、报修人下载校验（状态 200、`image/png`、字节一致）、退回后历史附件保留、第二轮独立图片 URL 与最终两条结果各自可下载。生成 [桌面截图](evidence/c-repair-attachments-desktop.png) 与 [手机截图](evidence/c-repair-attachments-mobile.png)，390px 下无横向溢出；测试结束已停止隔离 Compose 容器并保留数据卷。
- 文档：README、API 和 SRS 同步结果图片、下载权限及超时未实现边界；SRS §10 补齐历史阶段真实提交引用；[C-DEL-001](C-DEL-001-delivery.md) 整理交付记录及提交追溯。当前变更尚未提交，真实提交引用留待获授权后补充。

## 边界

本轮完成的是 Issue #10 中 C 负责的维修结果图片绑定与下载及交付记录整理；自动测试通过不等于人工验收。超时提醒/自动关闭、人工验收、当前 PR #12 的评审合并仍待完成；报修、评论附件绑定由各自契约与模块负责，不在本轮范围。未使用真实校园账号、业务数据或 AI 服务。
