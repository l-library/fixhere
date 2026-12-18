# A-DES-001 身份、范围与受控文件的设计取舍

**状态：AI 实现判断，待人工评审。** A 的登录、账号配置、区域/类别、地图和文件能力本轮已落到代码，但用户尚未逐项确认本记录的取舍；不把自动检查写成人工验收。

## 问题与 AI 建议

1. 用户要求完成 A 部分（登录/Session、账号与职责授权、服务范围、区域/类别、地图与标记、受控文件存储），依据 SRS 0.3 和 A/C 协作契约。
2. AI 建议：
   - 初始管理员由部署者通过 `FIXHERE_BOOTSTRAP_ADMIN_USERNAME/PASSWORD` 显式配置，应用启动时幂等创建；未配置则不创建任何账号，避免首位访客自动成为管理员。
   - 职责不做继承：`TECHNICIAN / AREA_ADMIN / SYSTEM_ADMIN` 独立叠加；维修资格必须是 `(areaId, categoryId)` 精确配对。
   - 账号停用优先于历史查看权；A 只提供身份/投影/锁，不引用 Ticket 实体，也不执行工单流转。
   - 区域/类别停用不改工单状态；A 只负责引用有效性与共享/排他锁，流程冻结由 B/C 在锁后重验。
   - 上传文件以“内容魔数 + 图像尺寸”校验，存储于非公开目录；下载权限默认限上传者、系统管理员和当前底图，工单附件绑定由 B/C 复用统一判断。

## 团队决定

**待评审。** 用户已提供项目方案并确认 A/C 契约，但本轮实现的具体取舍（初始管理员环境变量、40 MP 像素上限、默认下载权限）尚未逐项确认，保留为待评审判断。

## 产出与实际验证

- 迁移与实体：[V4__identity_locations_files.sql](../../backend/src/main/resources/db/migration/V4__identity_locations_files.sql)、`identity/`、`locations/`、`files/` 包。A 最初占用 V3，与 B 的 `V3__ticket_comments_and_follows.sql` 编号冲突，合并时改为 V4（在其他模块已使用 V3 后协调编号）。
- 接口与锁：[AuthController](../../backend/src/main/java/com/fixhere/identity/AuthController.java)、[IdentityService](../../backend/src/main/java/com/fixhere/identity/IdentityService.java)、[FileStorageService](../../backend/src/main/java/com/fixhere/files/FileStorageService.java)。
- 实际执行：身份/位置部分 `./mvnw test` 曾通过 45 项；合并 B 后为 66 项；截至附件实现本轮全部单元/MVC 测试 78 项无失败（含文件绑定新增用例）。前端 `npm run build`、`npm test` 通过（随 B/C 合并增长）。
- 集成验证：本机无 Docker，IT 由 CI 验证；GitHub Actions 上 `./mvnw verify` 含 Testcontainers 真实 PostgreSQL 全绿，Backend / Frontend / Compose browser smoke 三项检查均 `success`。V4 迁移与 JPA `validate` 已在 CI 真实库通过；隔离升级路径与人工业务验收的状态见 [A-DEL-001](A-DEL-001-identity-delivery.md) 与 README。
- 附件绑定与内部读取的实现取舍见 [A-IMP-001](A-IMP-001-attachment-binding.md)，并发缺陷根因与回归测试见 [A-TST-001](A-TST-001-attachment-verification.md)，交付范围与验收状态见 [A-DEL-001](A-DEL-001-identity-delivery.md)；账号改密与文件生命周期的定值依据见 [A-REQ-001](A-REQ-001-password-and-file-lifecycle-proposal.md)，已写入 SRS 1.0，不变动本记录结论。
