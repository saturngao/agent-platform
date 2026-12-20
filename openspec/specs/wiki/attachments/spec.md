# attachments Specification

## Purpose

定义知识空间页面的附件与内嵌图片的上传、存储、访问控制、删除与大小限制等行为与安全约束。

## Requirements

### Requirement: 附件上传
页面 SHALL 支持附件与内嵌图片上传：单文件不超过 60MB、单次请求合计不超过 120MB（与平台全局限制一致）；数据库仅保存元数据（原始文件名、存储路径、大小、类型、上传人、上传时间、所属页面、用途），文件本体落盘到服务端目录。上传需 `wiki:attach:edit` 权限且操作者 MUST 为空间 ADMIN 或 MEMBER。

#### Scenario: 上传页面附件
- **WHEN** MEMBER 为页面"部署手册"上传 `checklist.pdf`
- **THEN** 附件列表出现该文件，显示文件名、大小、上传人与上传时间

#### Scenario: 超过单文件限制
- **WHEN** 用户上传 70MB 的文件
- **THEN** 系统返回上传失败并说明大小限制

#### Scenario: 访客上传被拒绝
- **WHEN** GUEST 角色用户尝试上传附件
- **THEN** 系统返回无权操作的业务错误

### Requirement: 内嵌图片
编辑器内插入的图片 SHALL 作为内嵌图片上传并记录用途为内嵌；图片访问地址 MUST 通过登录态接口加载，且仅对该页面有读权限的用户可访问。

#### Scenario: 插入图片后可正常显示
- **WHEN** MEMBER 在正文中插入截图并保存
- **THEN** 有读权限的用户打开页面时图片正常显示

#### Scenario: 无读权限不能读取图片
- **WHEN** 非成员用户直接请求 PRIVATE 空间某页面的内嵌图片地址
- **THEN** 系统拒绝返回图片内容

### Requirement: 附件下载
页面附件 SHALL 可下载，下载 MUST 走登录态、按附件标识查库定位文件，并保留原始文件名；仅对该页面有读权限的用户可下载。

#### Scenario: 下载附件保留原名
- **WHEN** 有读权限的用户下载 `checklist.pdf`
- **THEN** 浏览器保存的文件名为 `checklist.pdf`

#### Scenario: 伪造路径不可下载
- **WHEN** 恶意请求在参数中携带 `../../etc/passwd`
- **THEN** 系统按附件标识查库处理，不按用户输入的路径读取文件

### Requirement: 附件删除
附件删除 SHALL 为逻辑删除，并需 `wiki:attach:remove` 权限且操作者为空间 ADMIN 或 MEMBER；删除内嵌图片后，正文中对应引用 MUST 不再渲染出图片。

#### Scenario: 删除附件
- **WHEN** MEMBER 删除页面附件 `checklist.pdf`
- **THEN** 附件列表中不再出现该文件，再请求下载返回不存在

### Requirement: 存储安全
附件存储名 MUST 由服务端生成（随机标识加白名单扩展名），用户提交的文件名仅作元数据保留；目录结构按空间与页面划分，所有路径解析 MUST 限制在 Wiki 存储子树内。

#### Scenario: 目录穿越被防御
- **WHEN** 恶意请求携带文件名 `../../etc/passwd`
- **THEN** 系统不落盘该路径，按服务端生成的安全存储名处理
