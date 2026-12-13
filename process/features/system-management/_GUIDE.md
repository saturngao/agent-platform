# system-management

<!-- Part of agent-platform -->

## Scope

面向企业后台的账号与权限中枢，覆盖用户、角色、菜单、部门、岗位、字典与系统参数的一体化 RBAC，支撑登录认证、JWT 签发、动态菜单路由与按钮级权限校验。角色支持五种数据范围，是所有业务模块共享的访问入口与权限边界。

## Key Source Files

- `server/src/main/java/com/aip/platform/system/controller/`：`SysUserController`、`SysRoleController`、`SysMenuController`、`SysDeptController`、`SysPostController`、`SysDictTypeController`、`SysDictDataController`、`SysConfigController`、`PermissionChecker.java`。
- `server/src/main/java/com/aip/platform/system/service/`、`server/src/main/java/com/aip/platform/system/service/impl/`。
- `server/src/main/java/com/aip/platform/system/entity/`、`server/src/main/java/com/aip/platform/system/mapper/`、`server/src/main/java/com/aip/platform/system/vo/`。
- `server/src/main/java/com/aip/platform/security/`：`AuthController`、`JwtAuthenticationFilter`、`JwtTokenProvider`、`UserDetailsServiceImpl`。
- `server/src/main/java/com/aip/platform/config/SecurityConfig.java`。
- `web/src/api/system.js`、`web/src/api/auth.js`。
- `web/src/views/system/user/index.vue`、`web/src/views/system/role/index.vue`、`web/src/views/system/menu/index.vue`、`web/src/views/system/dept/index.vue`、`web/src/views/system/dict/index.vue`、`web/src/views/system/post/index.vue`、`web/src/views/system/config/index.vue`、`web/src/views/login.vue`。

## Related Context

- `process/context/auth/all-auth.md`：认证、JWT 与权限约定。
- `process/context/tests/all-tests.md`：覆盖测试待补。

## Current Status

Status: stable

理由：RBAC 五件套完整，`sys_*` 共 12 张表，`openspec/specs/identity-access-control/spec.md` 已固化基线；历史短密文明文比对与退出不吊销令牌属于显式兼容决策。

## Folder Contents

```
process/features/system-management/
  active/       -- 进行中的计划（每个任务放在 `{slug}_{date}/` 任务目录中）
  completed/    -- 已归档的计划
  backlog/      -- 延后或待启动的计划
```

计划、规格、报告与参考材料统一放在每个 `{slug}_{date}/` 任务目录内；不要创建同级的 `reports/` 或 `references/` 目录。
