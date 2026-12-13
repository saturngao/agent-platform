---
name: context:all-auth
description: "登录、JWT 鉴权、按钮权限与前端令牌处理 — the auth group entrypoint/router"
keywords: auth, 鉴权, authentication, authorization, JWT, Spring Security, RBAC, 权限, token, login
related: []
date: 09-12-26
---

# Auth Context

本文件是 agent-platform 的鉴权上下文入口。当任务涉及登录、JWT、Security 过滤器链、权限校验、角色数据范围入口或前端令牌处理时，请在 `process/context/all-context.md` 之后读取本文件。

---

## Scope

本组覆盖：

- 后端 Spring Security 与 JWT 无状态鉴权：`@EnableWebSecurity`、`@EnableMethodSecurity`、关闭 CSRF、`SessionCreationPolicy.STATELESS`、BCrypt、`DaoAuthenticationProvider`、放行路径、401/403 的 `R.fail` JSON 返回。
- `JwtTokenProvider` 的 jjwt 0.12.6 HMAC 令牌签发与解析，`claims` 中的 `userId`、`deptId`、`nickname`、`super`、`roles`、`perms`，以及 `subject` 为用户名；过期或非法令牌返回 `null`。
- `LoginUser` 主体、`UserDetailsServiceImpl` 用户状态校验、`SysUserServiceImpl.buildLoginUser()` 角色权限组装、超管判定、`PermissionChecker` 与 `@PreAuthorize` 按钮权限调用链。
- 前端令牌持久化与路由守卫：`Admin-Token`、Cookie/localStorage、`Authorization: Bearer`、401/403 处理、动态路由加载、Pinia 用户状态与登出清理。
- 已知边界：登出不吊销令牌、历史短口令明文兼容、多数 GET 仅要求登录、`agent_definition` / `kb_base` / `skill` 带 `dept_id` 但无行级过滤、`/api/health` 与 `/api/ping` 放行但无处理器、`/api/auth/captcha` 空实现、模型 apiKey 明文存储。

本组不覆盖：

- 数据库表、SQL、数据范围过滤实现：属于 database 组。
- UI 组件、布局、前端组件体系：属于 uxui 组。
- feature 专属权限计划：属于 `process/features/`。

## Read When

在以下任务中读取本入口：

- 修改登录、注册、验证码、令牌签发/校验/刷新或登出行为。
- 调整 `SecurityConfig` 放行路径、过滤器顺序、异常处理、方法级权限或 `@PreAuthorize` 表达式。
- 修改 `LoginUser`、`UserDetailsServiceImpl` 或 `SysUserServiceImpl.buildLoginUser()` 的角色权限组装逻辑。
- 排查前端 401/403、Token 丢失、动态路由未加载、Pinia 用户状态残留。
- 评估越权风险、令牌吊销需求、明文密码兼容逻辑或部门级数据隔离缺失。

## Quick Routing

本组暂无更深文档，入口即全部内容；需要细节时直接读下列源码路径：

- 后端配置链：`server/src/main/java/com/aip/platform/config/SecurityConfig.java`、`server/src/main/resources/application.yml:85-101`。
- 令牌与过滤器：`server/src/main/java/com/aip/platform/security/JwtTokenProvider.java`、`server/src/main/java/com/aip/platform/security/JwtAuthenticationFilter.java:35-47`、`server/src/main/java/com/aip/platform/security/LoginUser.java`。
- 用户加载与权限校验：`server/src/main/java/com/aip/platform/security/UserDetailsServiceImpl.java:27-40`、`server/src/main/java/com/aip/platform/system/service/impl/SysUserServiceImpl.java:100-120`、`server/src/main/java/com/aip/platform/system/controller/PermissionChecker.java`、`server/src/main/java/com/aip/platform/common/SecurityUtils.java:96-100`。
- 角色数据范围入口：`server/src/main/java/com/aip/platform/system/controller/SysRoleController.java:83-85`（具体 SQL 见 database 组）。
- 前端：`web/src/utils/auth.js`、`web/src/utils/request.js:46-100`、`web/src/permission.js`、`web/src/router/index.js`、`web/src/stores/modules/user.js`。

## Source Paths

- `server/src/main/java/com/aip/platform/config/SecurityConfig.java`：`@EnableWebSecurity`、`@EnableMethodSecurity`、CSRF 关闭、STATELESS、BCrypt、`DaoAuthenticationProvider`、`PERMIT_URLS`、`JwtAuthenticationFilter` 插在 `UsernamePasswordAuthenticationFilter` 之前；401/403 通过 `R.fail` 返回 JSON。
- `server/src/main/resources/application.yml:85-101`：`platform.jwt.secret` 为硬编码默认值，注释要求生产前更换；`expire-minutes: 1440`；`permit-paths` 含 `/api/auth/register`，但该接口未实现且 `SecurityConfig` 未读取该列表。
- `server/src/main/java/com/aip/platform/security/JwtTokenProvider.java`：jjwt 0.12.6 HMAC，claims 含 `userId`、`deptId`、`nickname`、`super`、`roles`、`perms`，`subject` 为用户名；过期或非法返回 `null`；`buildLoginUser()` 从 claims 还原主体，不回库重验，因此角色/权限变更需等令牌过期才生效。
- `server/src/main/java/com/aip/platform/security/JwtAuthenticationFilter.java:35-47`：读取 `Authorization: Bearer ...` 并写入 `SecurityContextHolder`。
- `server/src/main/java/com/aip/platform/security/LoginUser.java`：实现 `UserDetails`，携带 `roleKeys`、`permissions`、`superAdmin`。
- `server/src/main/java/com/aip/platform/security/UserDetailsServiceImpl.java:27-40`：校验 `delFlag` 与 `status`。
- `server/src/main/java/com/aip/platform/system/service/impl/SysUserServiceImpl.java:100-120`：`buildLoginUser()` 从数据库组装角色与权限；超管判定为用户名 `admin` 或角色包含 `admin`。
- `server/src/main/java/com/aip/platform/system/controller/PermissionChecker.java`：`@Component("permissionChecker")`，供 `@PreAuthorize("@permissionChecker.has('system:user:add')")` 调用，底层是 `common/SecurityUtils.java` 的 `hasPermission` / `isSuperAdmin`。
- `server/src/main/java/com/aip/platform/common/SecurityUtils.java:96-100`：`encodedPassword.length() < 20` 时对历史口令直接明文比对。
- `server/src/main/java/com/aip/platform/system/controller/SysRoleController.java:83-85`：`PUT /dataScope` 角色授权入口；数据范围 SQL 实现见 database 组。
- `server/src/main/java/com/aip/platform/security/AuthController.java:162-166`：`logout` 仅执行 `SecurityContextHolder.clearContext()`，没有令牌吊销，退出后原 token 仍被接受。
- `server/src/main/java/com/aip/platform/config/SecurityConfig.java:41-48` 与 `server/src/main/java/com/aip/platform/security/AuthController.java`：`/api/health`、`/api/ping` 放行但无处理器，`/api/auth/captcha` 为空实现；多数 GET 仅要求已登录，`agent_definition`、`kb_base`、`skill` 带 `dept_id` 但不做行级过滤。
- `web/src/utils/auth.js`：`Admin-Token` 同时写入 Cookie（7 天）与 localStorage，另有 `Admin-Remember`、`Admin-User`。
- `web/src/utils/request.js:46-100`：请求注入 `Bearer`，401 删除 token 并弹出重新登录确认框，403 给出权限提示。
- `web/src/permission.js`：白名单 `/login`、`/404`；有 token 时调用 `getInfo()` + `getRouters()` 动态注入路由并追加 404；`dynamicLoaded` 保证只加载一次。
- `web/src/router/index.js`：`constantRoutes`、隐藏路由与 `notFoundRoute`。
- `web/src/stores/modules/user.js`：Pinia 中的 `token`、`roles`、`permissions` 与登出清理。
- `README.md:148` 与 database 组记录的模型配置：`llm` apiKey 仍以明文存储，属于 auth 与 database 共同的已知边界。

## Update Triggers

在以下变化发生时更新本组：

- `SecurityConfig`、`JwtTokenProvider`、过滤器顺序、令牌 claims、过期策略或异常处理变化。
- 登录用户组装、角色权限缓存策略、超管判定、`@PreAuthorize` 表达式或 `PermissionChecker` 实现变化。
- 前端 Token 存储位置、请求头注入、401/403 行为、动态路由守卫或 Pinia 用户状态变化。
- 令牌吊销、口令兼容、部门行级过滤、占位端点或密钥明文等已知边界被修复或扩大。
- `permit-paths` 与 `PERMIT_URLS` 不一致、新接口放行需求或登录相关接口增删。
- 本组内容增长到需要拆分为更深文档时。
