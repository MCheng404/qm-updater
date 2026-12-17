# 扩展源排错与 FAQ

本文整理扩展源在**保存/拉取清单**、**搜索**、**更新检查**和**下载安装**各阶段常见的问题。字段含义与规则见 [扩展源编写指南](Source-Extensions)，可复制示例见 [扩展示例库](Source-Extension-Examples)。

## 1. 校验错误信息对照表（保存 / 拉取清单）

保存手写 JSON 或拉取远程清单时，界面会显示 `Invalid manifest: <原因>` 或 `Could not pull manifest: <原因>`。下面是常见原始错误信息：

| 错误信息（英文原文） | 原因 | 修复方法 |
| --- | --- | --- |
| `Manifest is empty` | 清单内容为空 | 粘贴完整 JSON 或检查 URL 是否返回空响应 |
| `Manifest is too large` | 超过 256 KB | 精简清单；大数据放在端点响应里（端点响应上限 5 MB） |
| `Manifest is not valid JSON` | JSON 语法错误 | 检查引号、逗号、注释（JSON 不支持注释）；用编辑器的 JSON 校验 |
| `Manifest must be a JSON object` | 顶层是数组或标量 | 顶层必须是 `{ ... }`，不能直接以 `[` 开头 |
| `Missing or invalid schema` | 缺少 `schema` 或不是数字 | 加上 `"schema": 1` |
| `Unsupported schema: X (expected 1)` | schema 版本不支持 | 改成 `1` |
| `id must match ^[a-z0-9][a-z0-9._-]{1,31}$` | id 格式/长度错误 | 2–32 位，只用小写字母、数字、`.`、`_`、`-`，首字符为小写字母或数字 |
| `name is required` | 缺少名称或只有空白 | 填写 1–48 字符的 `name` |
| `name is too long` | 名称超过 48 字符 | 缩短 `name` |
| `description is too long` | 说明超过 240 字符 | 缩短 `description` |
| `version is too long` | 清单版本超过 32 字符 | 使用短版本号，如 `1.0.0` |
| `homepage is not a valid URL` / `homepage must be an absolute HTTP(S) URL` | homepage 不是合法 `http(s)` URL | 填写完整地址，如 `https://example.com` |
| `referer is not a valid URL` / `referer must be an absolute HTTP(S) URL` | referer 不是合法 `http(s)` URL | 填写完整地址或删除该字段 |
| `headers must be an object of name/value strings` | headers 不是对象或值不是字符串 | 写成 `{"X-Key": "value"}` |
| `headers has too many headers` | 超过 32 个请求头 | 减少请求头数量 |
| `Invalid header name in headers: X` | 请求头名称非法 | 名称只用字母、数字、`-` |
| `Invalid value for header X in headers` | 值含换行或超过 2048 字符 | 删除换行并缩短值 |
| `At least one of catalog, search or lookup is required` | 三个端点都没配 | 至少填写 `catalog`、`search`、`lookup` 之一 |
| `<endpoint> must be a URL string or object` | 端点类型错误 | 写成 URL 字符串或 `{"url": "..."}` 对象 |
| `<endpoint>.url is required` | 端点对象缺少 `url` | 补上 `url` |
| `<endpoint> is required` | 端点字符串为空 | 填写有效 URL |
| `<endpoint> is not a valid URL` | URL 无法解析（如含空格/非法字符）；`<endpoint>` 可能显示为 `catalog`、`catalog.url` 等 | 对查询参数做 URL 编码；修正 URL |
| `<endpoint> must not contain whitespace` | URL 含空格/换行 | 去掉空白或编码为 `%20` |
| `<endpoint> contains an unknown placeholder` | URL 有未知占位符 | 只能使用 `{query}`、`{packageName}`、`{package}`、`{version}`、`{versionCode}`，区分大小写 |
| `<endpoint> must be an absolute HTTP(S) URL` | 不是 `http://`/`https://` 绝对地址 | 补全协议和域名；不支持相对 URL 作为端点 |
| `<endpoint> is too long` | URL 超过 2048 字符 | 缩短 URL，或改用 POST body 传参 |
| `<endpoint>.method must be GET or POST` | 方法非法 | 只支持 `GET` 或 `POST` |
| `<endpoint>.body is too long` | body 超过 65536 字符 | 精简 body |
| `<endpoint>.items path is too long` | items 路径超过 200 字符 | 使用更短的包装路径或简化响应结构 |
| `fields object is required` | 缺少 `fields` 或不是对象 | 添加 `fields` 对象 |
| `fields.packageName is required` | 未配置包名字段路径 | 添加 `"packageName": "pkg"` 等映射 |
| `fields.version is required` | 未配置版本字段路径 | 添加 `"version": "ver"` 等映射 |
| `fields.downloadUrl is required` | 未配置下载地址字段路径 | 添加 `"downloadUrl": "url"` 等映射 |
| `fields.<name> is too long` | 某个字段路径超过 200 字符 | 缩短路径 |

拉取远程清单与刷新相关的错误：

| 错误信息 | 原因 | 修复方法 |
| --- | --- | --- |
| `Invalid HTTP(S) URL` | URL 格式错误或协议不是 `http(s)` | 使用完整 `https://...` 地址 |
| `HTTP 404` / `HTTP 403` 等 | 远程地址不可访问、权限不足或仓库/分支不存在 | 在浏览器/curl 中确认 raw 地址可公开访问；私有仓库接口需在端点 `headers` 配置认证（清单拉取本身不带认证头） |
| `Manifest is not valid JSON` | 拉取到的清单不是 JSON（如返回 HTML 登录页/404 页） | 检查 raw 链接是否指向文件本身；确认返回内容就是清单 JSON |
| `Response is not valid JSON` | 搜索/更新时端点返回的不是 JSON（记录在日志中） | 检查端点 URL、`headers` 与查询参数是否正确；用 curl 确认响应体 |
| `Response too large` | 响应超过 5 MB | 拆分或精简响应；清单应小于 256 KB |
| `Extension id changed: <newId>` | 刷新时远程清单 `id` 与本地记录不同 | 恢复原 id，或删除旧扩展后重新拉取作为新扩展 |
| `Extension has no remote URL` | 纯手写扩展点了刷新（正常情况下不显示刷新按钮） | 重新通过 URL 安装，或直接编辑 JSON 保存 |

## 2. 保存成功但搜索没有结果

按顺序检查：

1. **扩展开关是否开启**：「设置 → 扩展设置 → 已安装扩展」里查看对应开关。
2. **搜索方式是否正确**：
   - 有 `search`：确认 `search.url`、`method`、`body`、`headers` 都能被接口接受。
   - 没有 `search`、有 `catalog`：搜索会用应用名/包名做相关度过滤，输入的关键词必须能匹配 `name` 或 `packageName`（支持前缀、包含、多词等；单字符词元会被忽略）。
   - 只有 `lookup`：会用关键词调用一次 lookup，确认该接口支持按名称搜索，而不是只接受精确包名。
3. **响应结构是否和 `items` 匹配**：
   - 返回 `{"apps": [...]}` 时 `items` 应为 `"apps"` 或 `""` 配合正确字段路径；
   - 返回 `{"data":{"items":[...]}}` 时 `items` 应为 `"data.items"`；
   - `items` 路径取出的节点会被当成条目本身，字段路径**不要再重复 `items` 前缀**（例如 `items: "data"` 后字段写 `name` 而不是 `data.name`）。
4. **必填字段是否真的非空**：每条数据必须能取到非空的 `packageName`、`version`、`downloadUrl`；空字符串条目会被静默跳过。
5. **包名/字段路径拼写**：`fields` 映射的是单条 JSON 内的路径；嵌套对象用点号，数组用 `[0]`，含连字符的键用 `["key-name"]`。
6. **列表返回是不是对象数组**：数组中的非对象元素会被忽略；如果接口把值包了一层（`{"items":[{"app":{...}}]}`），字段写 `app.packageName`。
7. **接口是否报错但被忽略**：查看应用日志（设置中复制日志，或使用 MCP 的 recentLogs）中是否有 `HTTP <code>`、`Response is not valid JSON`、`Response too large`、超时等记录。单个扩展失败不会阻断其它来源，所以界面不一定弹窗报错。
8. **缓存/刷新**：目录缓存 10 分钟；修改远程清单后可在扩展页点「刷新」，或等待 TTL 到期。修改的是端点数据（如 `apps.json`）时，缓存到期前可能仍显示旧目录。

## 3. 更新页没有扩展提供的更新

1. **只有 `search` 的扩展不参与更新**：添加 `catalog` 或 `lookup`。
2. **本机没有安装对应包名**：更新检查只返回已安装且未忽略的应用；包名必须与 `fields.packageName` 完全一致（大小写敏感）。
3. **版本没有更高**：最终结果会经过版本护栏：
   - 版本名能被比较且更低/相同 → 不展示；
   - 版本名相同或无法比较时看 `versionCode`，本机 > 0 且返回的 ≤ 本机 → 不展示；
   - `version` 为空的条目在更新阶段会被直接跳过。
4. **版本号没填**：`versionCode` 缺失会当作 `0`；如果版本名相同/不可比较，`versionCode` 为 0 可能被护栏拦下。请让接口返回真实版本名和 versionCode。
5. **`catalog` 返回空但配置了 `lookup`**：目前只有 `catalog` 请求**抛错**（HTTP 错误、JSON 解析失败等）才会自动回退到 `lookup`；`catalog` 成功返回空列表不会自动回退。可以检查 `items` 路径是否正确，或只配置 `lookup`。
6. **`lookup` 太慢/超时**：
   - 每个已安装应用都会请求一次；并发 6，单次超时 12 秒；扩展来源整体 60 秒硬超时。
   - 应用多时请优先提供 `catalog`。
   - 无收录的包如果返回 404 会记录失败并跳过，属于正常现象；不要让其阻塞其它请求（例如确保接口快速返回）。
7. **来源被停用或清单 id 重复**：两个扩展使用相同 `id` 时后保存的会覆盖前者；检查扩展列表的 id。
8. **本机忽略规则**：应用若已在 App 中被忽略，不会参与更新检查。
9. **日志排查**：更新页扫描日志会显示每个来源的返回条数和版本护栏拦下的数量；结合应用日志查看 `扩展源 <id>` 相关记录。

## 4. 下载或安装失败

| 现象 | 可能原因 | 处理 |
| --- | --- | --- |
| 下载返回网页/解析失败 | `downloadUrl` 指向详情页而非 APK 直链；CDN 防盗链 | 换成 APK 直链；在清单顶层或 `fields.referer` 配置正确 `Referer` |
| 下载提示摘要不一致 | `sha256` 不是 APK 的真实摘要，或 APK 被替换 | 用 `sha256sum app.apk` 重新计算；无法保证摘要时移除 `sha256` 映射 |
| 下载失败/403 | 需要登录态或请求头 | 接口所需 Header 可配在端点 `headers`；但下载请求使用 `downloadUrl` + `referer`，不继承端点 `headers`，复杂下载鉴权需要可公开访问的直链或自建代理 |
| 图标不显示 | `icon` 路径错误/相对解析错误/网络不可达 | 优先用绝对 `https://` 图标地址；检查相对路径是否相对于请求 URL 的目录解析 |
| 安装失败 | 包名/签名与已安装版本冲突等 | 扩展只负责提供 APK，签名与系统安装规则仍由 Android 决定；确保 `packageName` 与 APK 实际包名一致 |
| 下载很慢 | 直链 CDN 慢，未启用多线程下载 | 在 App 设置中检查多线程下载/代理设置；扩展下载沿用全局配置 |

补充：

- 相对 `downloadUrl` 先相对**当前请求 URL**解析（例如 search 请求的完整 URL，包括查询参数中的占位符展开结果），失败再尝试 `homepage`；如果相对路径结果不对，直接写成绝对 URL 最稳妥。
- `size` 仅作为预期大小/进度参考；大小不符不一定单独拦截，但可能影响进度显示；`sha256` 合法时会真实校验。
- 扩展不能配置下载请求的自定义 Header；只能通过 `referer` 字段提供 `Referer`。

## 5. 性能与数据量建议

| 症状 | 建议 |
| --- | --- |
| 更新扫描很慢 | 提供 `catalog`，避免逐应用 `lookup`；`lookup` 每应用一次请求，应用多时容易接近 60 秒来源超时 |
| 搜索很慢 | 提供 `search` 接口，避免每次拉大目录；`search` 只发一次请求 |
| 目录一直有旧数据 | 目录内存缓存 10 分钟；修改清单后在扩展页点「刷新」；数据频繁变化时缩短清单版本/刷新 |
| 响应被截断/报 `Response too large` | 单次响应上限 5 MB；目录最多取前 1000 条，搜索结果最多前 120 条；分页或改用 search/lookup |
| 搜索返回太多结果 | 扩展侧限制搜索接口返回数量；App 侧最多保留 120 条 |
| 小内存设备卡顿 | 避免超大 JSON 目录（接近 1000 条且字段很大时），接口优先返回必要字段 |

## 6. 本地调试方法

### 6.1 用 curl 检查接口

```bash
# 检查清单能被拉取且是 JSON
curl -fsS https://example.com/ext/manifest.json | jq .

# 检查 catalog 返回结构
curl -fsS https://example.com/ext/apps.json | jq '.[0] // .apps[0]'

# 检查 lookup
curl -fsS 'https://example.com/ext/app/com.example.demo.json' | jq .

# 检查 search 的占位符替换结果（示例：keyword=qq）
curl -fsS 'https://example.com/search?q=qq' | jq .
```

Windows PowerShell 可用 `Invoke-WebRequest` 或 `curl.exe`。

### 6.2 验证映射是否完整

对准备映射的字段路径，逐条确认：

- `packageName` 非空且与 Android 真实包名一致；
- `version` 非空，并能被版本比较逻辑识别（如 `2.3.1`、`1.0.0-beta`）；
- `downloadUrl` 是可直接下载 APK 的 `http(s)` 地址；
- 如提供 `sha256`，必须是 64 位十六进制且对应真实 APK；
- 用 `items` 提取后的条目对象作为根，手算字段路径是否命中。

### 6.3 查看日志

- 在 App 设置中复制应用日志（如有）或使用内嵌 MCP 的 `recentLogs` 工具；
- 关注标签 `SourceExtensionRepository`、`SearchRepository`、`UpdatesRepository` 的日志；
- 单个扩展失败会被记录并跳过，不会影响内置来源和其它扩展。

## 7. FAQ

**Q：扩展能执行 JavaScript / 脚本吗？**
不能。扩展只是声明式 JSON，只支持 HTTP(S) 请求和 JSON 字段映射，不执行代码。

**Q：端点和清单可以用 `http://` 吗？**
校验允许 `http://` 和 `https://` 绝对地址，但 Android 系统/网络环境可能限制明文 HTTP（例如部分系统默认禁止 cleartext），且明文接口容易被篡改；请优先使用 HTTPS。

**Q：`headers` 里的 Token 安全吗？**
`headers` 会以明文保存在本地偏好中，并且会随清单内容由远程决定；不要把长期私密 Token 写进公开清单。远程拉取/刷新清单本身不会带上清单里的 `headers`，因此清单 URL 需要公开可访问（或另用不受支持的外部方式分发 JSON）。需要认证的端点可放短期、最小权限令牌，并自行承担清单来源可信风险。

**Q：扩展和「官网自定义站点」有什么区别？**
「官网自定义站点」是内置的官网页面/APK 直链解析器，偏向从软件官网抓取 APK 并在必要时下载后识别元数据；「扩展设置」是通用声明式 JSON 源，需要接口直接给出包名、版本和下载地址，适合结构化目录/API，并同时支持搜索和更新。

**Q：为什么同一条扩展更新在更新页可能有多个来源候选？**
更新页按包名分组展示候选来源；如果同一应用同时被 GitHub、扩展源等命中，会显示多个来源供选择。搜索页则会跨来源按包名去重（优先高 versionCode → 合法 SHA-256 → 来源优先级，内置来源优先，扩展源优先级最低）。

**Q：怎么临时禁用而不删除？**
在扩展设置里关闭对应开关即可；启用/停用即时生效，保留清单和远程地址。删除会同时清除该扩展的本地记录和目录内存缓存。

**Q：清单里的 `id` 可以改吗？**
发布后不建议修改。`id` 是本地存储和刷新校验的主键；修改 `id` 会变成另一个扩展，远程刷新时还会被拒绝覆盖。

**Q：为什么更新页/搜索页看不到具体的扩展报错？**
搜索/更新采用多来源并行聚合，单个扩展失败会被隔离，避免影响其它来源；具体错误会写入日志并在扩展源对应的来源任务中标记失败。可在日志中查看 `扩展源 <id>` 相关记录。

**Q：扩展能覆盖/替换内置来源吗？**
不能直接覆盖内置来源的实现；扩展与内置来源并行运行并按上述规则聚合结果。如需调整可用来源，可以在「设置 → 更新来源」里关闭不需要的内置来源，只保留扩展源。

**Q：最多能装多少个扩展？**
没有专门的数量上限，但每个启用的扩展都会作为一个来源参与搜索/更新，会增加请求数与耗时；建议只启用实际需要的扩展，并及时删除不再使用的扩展。

---

如果遇到文档未覆盖的问题，请到 [GitHub Issues](https://github.com/MCheng404/qm-updater/issues) 反馈，并附上清单中与问题相关的结构（可隐去私密 Token）、实际返回 JSON 片段与错误日志。