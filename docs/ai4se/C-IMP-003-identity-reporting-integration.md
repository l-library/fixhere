# C-IMP-003 身份基础修复与真实报修联调

**问题与 AI 建议：** [PR #5](https://github.com/l-library/fixhere/pull/5) 的本地回归暴露了 CSRF 编码不匹配、Session 未轮换、空职责集合异常、停用后旧 Session 仍可访问、锁后授权读取缓存、锁方法自行开启事务、地图保存及标记持久化问题。V4 外键还使原 B/C 的孤立 UUID 测试数据失效，真实报修则缺少 A 目录适配器。AI 建议修复共同身份边界和事务协议，补齐真实适配器与合法测试数据，不移除外键或添加生产身份替身。

**实现判断：人工评审通过。** 用户同意在 A 的当前分支直接修复并补齐联调；用户随后同意新增服务端 WebP 解码库；评审前未提交或推送，不改变 SRS 0.3 的规则。

- [安全配置](../../backend/src/main/java/com/fixhere/config/SecurityConfig.java) 统一检查账号仍有效，拒绝非 `AccountPrincipal` 的会话。登录采用框架 Session 策略轮换 ID 和 CSRF；[CSRF 接口](../../backend/src/main/java/com/fixhere/identity/AuthController.java) 返回框架提供的兼容令牌，不让客户端自行处理 XOR；退出使 Session 失效。上传在账号锁内重查操作者。
- [身份服务](../../backend/src/main/java/com/fixhere/identity/IdentityService.java) 使用标量查询读取当前启用状态、职责和配置值，避免第一次查询留下的 JPA 实体或职责集合影响锁后校验。三类锁要求已有写事务，持有至外层提交，不自行创建事务；账号排序和引用加锁顺序沿用已确认契约。
- [真实目录适配器](../../backend/src/main/java/com/fixhere/identity/IdentityReportDirectory.java) 复用 A 的身份和锁，按当前启用目录过滤有效维修配对与管理区域；缺少对应职责时，残留范围不生效，系统管理职责不扩大工单权限。[独立演示](../../backend/src/test/java/com/fixhere/demo/LocalDemo.java) 改为在隔离库装载真实 A 行并复用生产适配器，删除另一套内存身份/目录及空锁。
- 地图主键改用包装类型，显式保存新标记；代理请求上限调为 110 MiB，为应用的 100 MiB 批次上限留出 multipart 开销，不放宽单图、批次、数量或像素校验。旧持久化和报修测试补齐真实引用，迁移和外键保持不变。
- 经用户批准，在 [Maven 配置](../../backend/pom.xml) 固定引入 `com.twelvemonkeys.imageio:imageio-webp:3.15.3` 运行时插件，复用 ImageIO SPI，不引入本机库或手写 WebP 解析器。新增回归发现只检查宽高会放过截断的有损像素流，因此在 4000 万像素边界检查后解码首帧，损坏内容在落盘和保存元数据前拒绝。

**实际验证：**

- `backend/` 下 `./mvnw -B -ntp clean verify`：73 项单元/MVC/配置测试、60 项隔离 PostgreSQL 集成测试通过，无失败、错误或跳过。新增 [身份并发测试](../../backend/src/test/java/com/fixhere/identity/IdentityConcurrencyIT.java) 验证缓存失效、锁持有范围及配置共享锁；[真实身份与报修测试](../../backend/src/test/java/com/fixhere/tickets/IdentityReportingIT.java) 不使用身份、目录或业务服务替身，也不套测试外层事务。
- Node 24 构建镜像内前端测试 26 项通过，类型检查及生产构建通过。隔离 Compose 下 Playwright 4 项通过，其中新增 [真实身份/报修浏览器测试](../../frontend/e2e/identity-reporting.spec.ts) 不拦截业务接口，覆盖普通账号登录、报修、评论、关注、系统管理员无全局工单权限及停用后的旧 Session 拒绝。CI 为此生成独立凭据，未配置凭据的本地运行会明确跳过该项。
- [文件单元测试](../../backend/src/test/java/com/fixhere/files/FileStorageServiceTest.java) 覆盖截断头、截断有损/无损像素、伪扩展名、超像素边界及 JPEG/PNG 回归；真实身份集成测试新增有损/无损 WebP 上传、原样下载与解码，故意传入错误扩展名和 MIME 验证不信任客户端类型。
- 经真实 HTTP/Nginx 验证 Session ID 轮换、退出后拒绝及合法 11 MiB PNG 上传返回 201。独立演示在新隔离数据库验证了表单登录、真实目录和报修持久化。没有使用生产库、删除数据卷或调用真实 AI。
- 增加依赖后的 Docker 冷构建在下载 Maven 依赖时超过 240 秒，未声称该次镜像构建通过。改用 Maven 已打包 JAR 只读挂载到同一隔离 Compose 的 Java 21 运行容器，确认插件已打包且运行时自动加载；真实参考 WebP 和有损/无损夹具均上传、下载成功，截断像素返回 400，11 MiB PNG 回归及 4 项浏览器测试再次通过。

**剩余边界：** 工单附件绑定、C 的公开领取/指派/转派/维修结果/验收等入口及其完整竞争协议不在本次修复中；已有自动检查不等于人工验收。V4 不能自动修复旧实验库的孤立引用，不得为此清库、移除外键或重写迁移。

> 工具：Pi / GPT-6.1 Sol
