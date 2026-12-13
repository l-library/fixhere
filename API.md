# API 约定

## 实际入口

| 入口 | 当前行为 |
| --- | --- |
| `GET /api/v1/system/status` | 无需登录，返回骨架标识，不查询业务数据 |
| `GET /api/v1/openapi` | Springdoc 生成的 OpenAPI JSON |
| `GET /api/docs` | 重定向至 `/api/swagger-ui/index.html` |
| `GET /actuator/health/readiness` | 内部健康检查，包含 PostgreSQL 连通性；Nginx 不对外代理 |

其他路径默认拒绝。登录、工单、上传、地图和 AI API **尚未实现**，不要把拟议用例当成现有接口。生成的 OpenAPI 是实际接口结构的依据，不在这里手工维护另一套规格。

状态响应示例：

```json
{"name":"FixHere","apiVersion":"v1","stage":"SKELETON"}
```

## 后续接口统一遵循

- 路径前缀 `/api/v1`，JSON 字段 `camelCase`，枚举值使用稳定英文标识。
- 资源标识 UUID；时间使用 ISO 8601（推荐 `Z`），持久化使用 PostgreSQL `timestamptz`，按 UTC 处理。
- 成功直接返回资源或分页对象，不使用通用 `{code,message,data}` 包装。
- 列表约定 `page` 从 0 开始，`size` 默认 20、最大 100；后续实现必须验证范围。分页响应使用明确 DTO：`items/page/size/totalElements/totalPages`，不直接暴露 JPA Page 或 Entity。
- 创建通常返回 201；无响应体的成功操作返回 204。错误使用真实 HTTP 状态，禁止统一返回 200。
- 不接收前端指定的操作者身份或可信权限；身份来自服务端 Session，业务范围由后端检查。
- Session Cookie 为 HttpOnly、SameSite=Lax，HTTPS 部署必须开启 Secure；有状态写操作必须验证 CSRF。不能用关闭 CSRF 或放开跨域来解决接入问题。

## 错误

使用 `application/problem+json`（Problem Details），包含 `type/title/status`，按需包含 `detail/instance`，增加稳定的 `code`。后续表单校验增加 `errors` 数组，每项含 `field/code/message`；不回传密码、原始异常或敏感 rejectedValue。

当前未登录访问受限路径：

```json
{
  "type": "about:blank",
  "title": "Unauthorized",
  "status": 401,
  "detail": "The request is not permitted.",
  "instance": "/api/v1/tickets",
  "code": "AUTHENTICATION_REQUIRED"
}
```

当前还实现 `ACCESS_DENIED`、框架 HTTP 错误的 `HTTP_<status>`、兜底 `INTERNAL_ERROR`。以下是**后续业务接口设计要求，不是已存在的错误实现**：

| 状态 | 场景 | 拟议业务码 |
| --- | --- | --- |
| 400 | 字段格式或引用无效 | `VALIDATION_FAILED` |
| 401 | 未登录或会话失效 | `AUTHENTICATION_REQUIRED` |
| 403 | 职责或区域/类别范围不符 | `ACCESS_DENIED` |
| 404 | 资源不存在；必要时隐藏无权得知的资源 | `RESOURCE_NOT_FOUND` |
| 409 | 已被领取 | `TICKET_ALREADY_CLAIMED` |
| 409 | 工单状态不允许当前操作 | `INVALID_TICKET_STATE` |
| 409 | 在办数量达到限制 | `ACTIVE_TICKET_LIMIT_REACHED` |
| 413/415 | 文件大小/格式不符 | `UPLOAD_TOO_LARGE` / `UNSUPPORTED_FILE_TYPE` |

业务权限、状态、AI 和上传规则统一见 [SRS](docs/SRS.md)，不在此重复。
