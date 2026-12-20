# pages Specification

## Purpose

定义知识空间内页面的无限层级树组织、富文本内容的净化与双列存储、并发保存控制，以及受可见性约束的关键词搜索行为。

## Requirements

### Requirement: 页面创建
系统 SHALL 支持在空间内创建页面，MUST 包含标题（1-200 字符），父页面为可选项（为空即根级页面）。创建成功 MUST 返回页面标识。创建需 `wiki:page:add` 权限且操作者 MUST 为空间 ADMIN 或 MEMBER。

#### Scenario: 创建根页面
- **WHEN** 空间 MEMBER 在空间 DEV 下创建标题为"项目概述"的页面且不指定父页面
- **THEN** 页面出现在空间页面树的根级

#### Scenario: 创建子页面
- **WHEN** MEMBER 在"项目概述"下创建子页面"背景"
- **THEN** "背景"出现在"项目概述"的子节点中，面包屑显示 `DEV / 项目概述 / 背景`

#### Scenario: 访客创建页面被拒绝
- **WHEN** GUEST 角色用户尝试创建页面
- **THEN** 系统返回无权操作的业务错误

### Requirement: 无限层级页面树
页面 SHALL 以父页面引用构成树，层级深度 MUST NOT 设硬性上限；同级页面 SHALL 可按排序号调整顺序。系统 MUST 防止将页面移动到自身或其子孙节点之下形成环。

#### Scenario: 多层嵌套
- **WHEN** 用户依次在页面 A 下建 B、B 下建 C、C 下建 D
- **THEN** 页面树正确展示四层，面包屑为 `A / B / C / D`

#### Scenario: 移动到自身子孙下被拒绝
- **WHEN** 用户尝试把页面 A 的父页面设为其子页面 B
- **THEN** 系统返回"不能移动到自身或子页面下"的业务错误，树结构不变

#### Scenario: 拖拽排序
- **WHEN** 用户将同级页面"背景"拖到"目标"之前
- **THEN** 刷新后页面树中"背景"排在"目标"之前

### Requirement: 富文本内容净化
页面内容 SHALL 以 HTML 格式提交；服务端 MUST 在落库前按白名单净化，移除脚本、事件属性、内联框架等可执行内容，仅保留安全的结构化标签与属性。净化后的 HTML 才是对外返回的内容。

#### Scenario: 脚本被移除
- **WHEN** 用户提交包含 `<script>alert(1)</script>` 的内容
- **THEN** 保存成功，再次读取时内容中不存在 script 标签，页面渲染不弹出对话框

#### Scenario: 事件属性被移除
- **WHEN** 用户提交 `<img src="/x.png" onerror="alert(1)">`
- **THEN** 保存后 img 标签保留、src 保留，onerror 属性不存在

#### Scenario: 安全标签被保留
- **WHEN** 用户提交包含表格、代码块、加粗、无序列表的内容
- **THEN** 保存后这些结构与对应属性完整保留，渲染效果与编辑时一致

### Requirement: 双列存储
系统 SHALL 为每个页面同时保存净化后的 HTML 内容与对应的纯文本内容；纯文本 MUST 由服务端从净化后的 HTML 派生，不信任客户端提交的纯文本。

#### Scenario: 纯文本由服务端生成
- **WHEN** 客户端提交 HTML `<p>你好 <strong>世界</strong></p>` 并附带伪造的纯文本"无关内容"
- **THEN** 页面纯文本列为"你好 世界"，不含任何标签，也不是客户端提交的伪造值

### Requirement: 页面编辑与版本号
编辑页面 SHALL 更新标题、内容、父页面与排序号；保存时版本号 MUST 递增。编辑需 `wiki:page:edit` 权限且操作者 MUST 为空间 ADMIN 或 MEMBER。

#### Scenario: 编辑递增版本
- **WHEN** MEMBER 修改页面内容并保存
- **THEN** 页面版本号从 1 变为 2，更新人与更新时间被记录

#### Scenario: 仅改标题也递增版本
- **WHEN** MEMBER 仅修改页面标题
- **THEN** 版本号递增并生成新的版本快照

### Requirement: 并发保存控制
当多个用户同时编辑同一页面时，系统 MUST 检测版本冲突：提交的版本号与当前版本号不一致 MUST 被拒绝，并提示用户刷新后合并。

#### Scenario: 版本冲突被拒绝
- **WHEN** 用户 A 与 B 同时打开版本 3 的页面，A 先保存（版本变为 4），B 随后以版本 3 提交
- **THEN** B 收到"页面已被他人修改，请刷新后重试"的业务错误，A 的修改不被覆盖

### Requirement: 页面删除
删除页面 SHALL 为逻辑删除并级联逻辑删除其全部子孙页面与对应版本记录；删除需 `wiki:page:remove` 权限且操作者 MUST 为空间 ADMIN 或 MEMBER。

#### Scenario: 级联删除子树
- **WHEN** MEMBER 删除含 2 个子页面、每个子页面又含 1 个子页面的页面
- **THEN** 共 7 个页面全部不再出现在页面树与搜索中

### Requirement: 页面搜索
系统 SHALL 提供按关键词搜索页面，匹配范围 MUST 为标题与纯文本内容，不得（MUST NOT）匹配 HTML 标签名或属性；结果 MUST 按空间可见性过滤，并支持限定在单个空间内搜索。

#### Scenario: 搜索命中纯文本
- **WHEN** 用户在空间 DEV 内搜索"部署流程"
- **THEN** 结果包含标题或正文含"部署流程"的页面，每条结果显示标题、面包屑与更新时间

#### Scenario: 标签名不被匹配
- **WHEN** 某页面正文含表格但不含文字"table"，用户搜索"table"
- **THEN** 该页面不出现在结果中

#### Scenario: 搜索结果受可见性过滤
- **WHEN** 非成员用户全局搜索，命中 PRIVATE 空间 X 的页面
- **THEN** 结果中不包含空间 X 的任何页面

### Requirement: 页面阅读
阅读页面 SHALL 返回标题、净化后的 HTML 内容、面包屑路径、版本号、作者与更新信息；页面内引用的内嵌图片 MUST 能通过登录态接口加载。

#### Scenario: 打开页面
- **WHEN** 有读权限的用户打开页面
- **THEN** 看到标题、渲染后的正文、面包屑与"最后编辑于 … 由 …"信息

#### Scenario: 面包屑可导航
- **WHEN** 用户点击面包屑中的某个祖先页面
- **THEN** 跳转到该祖先页面
