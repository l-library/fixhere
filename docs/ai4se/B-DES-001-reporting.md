# B-DES-001 图片绑定和公开摘要的设计

[Issue #9](https://github.com/l-library/fixhere/issues/9) 要求同时支持原图和公开进度。AI 建议按查看权限区分完整详情与公开摘要，避免让前端负责删敏感字段。以下记录 [PR #14](https://github.com/l-library/fixhere/pull/14) 当时的实现。后续公开字段以 [FR-07](../SRS.md#fr-07-重复提示与关注) 和 [B-TST-013](B-TST-013-reporting.md) 为准。

1. [报修服务](../../backend/src/main/java/com/fixhere/tickets/ReportService.java)检查登录身份、业务权限和引用后，调用[共享附件服务](../../backend/src/main/java/com/fixhere/tickets/TicketAttachments.java)的 `bind`。它在同一事务内调用 A 的 `bindFiles` 并写入 V5 关联表。绑定对象由后端决定。失败回滚业务记录和绑定，独立上传的文件保持未绑定。评论分页在一次查询中按评论读取图片，避免逐条访问数据库。
2. [下载入口](../../backend/src/main/java/com/fixhere/tickets/MaintenanceController.java)先复用完整工单可读判断，再验证文件属于该工单。无权查看或路径不匹配均返回 404。旧的裸文件接口不扩权。联调时曾单独验证下载。C 的 [#12](https://github.com/l-library/fixhere/pull/12) 合并后删除临时路由，所有预览与下载复用主分支实现。
3. [旧版安全摘要](https://github.com/l-library/fixhere/blob/f5f9bc7747c9fc7098ec3e80c7be38deb39f19cb/backend/src/main/java/com/fixhere/tickets/SafeTicketSummary.java)只从正式描述识别预设短语，列表、单项和查重共用。无法识别或遇到部分否定表达就留空。规则可能漏掉同义说法，不能当作故障诊断。模型查重返回候选下标和有限原因码，服务端重查未关闭状态并转换为固定提示。
4. [图片选择器](../../frontend/src/features/reporting/ReportPhotos.tsx)先预览，提交时上传。失败可重试或移除，再次提交时复用已上传的 ID。用户离开表单后，即使上传完成也不继续创建工单。查看已提交图片时按需加载，避免自动下载大图。跨标签页登录切换仅广播会话变化，旧页面重新加载账号和业务数据。

历史依据为 [B-IMP-002](B-IMP-002-shared-tickets.md)、`cd0f4b5` 的绑定契约以及 `e03d69e` 的文件接口。验证见 [B-TST-001](B-TST-001-reporting.md)。
