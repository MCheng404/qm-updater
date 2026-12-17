# 扩展源编写指南（Source Extensions）

QM Updater 的 **设置 → 扩展设置** 允许用户和开发者通过一份**纯声明式 JSON 清单**添加自定义来源。扩展不包含也不执行任何代码：App 只会根据清单请求 HTTP(S) 接口，并把返回 JSON 中指定路径的字段映射成应用信息，然后像内置来源一样参与**应用搜索**、**更新检查**和**下载安装**。

> 相关页面：[扩展示例库](Source-Extension-Examples) · [排错与 FAQ](Source-Extensions-Troubleshooting)

## 目录

- [1. 工作方式](#1-工作方式)
- [2. 五分钟上手](#2-五分钟上手)
- [3. 清单结构（schema 1）](#3-清单结构schema-1)
- [4. 接口端点 endpoint](#4-接口端点-endpoint)
- [5. 占位符](#5-占位符)
- [6. 字段映射 fields](#6-字段映射-fields)
- [7. 结果解析规则](#7-结果解析规则)
- [8. 搜索、更新与下载行为](#8-搜索更新与下载行为)
- [9. 存储、刷新与缓存](#9-存储刷新与缓存)
- [10. 限制与安全](#10-限制与安全)
- [11. 托管与分发](#11-托管与分发)

## 1. 工作方式

扩展源由三部分组成：

| 概念 | 说明 |
| --- | --- |
| 清单（Manifest） | 一份 JSON 配置，声明名称、端点、占位符用法和字段映射 |
| 端点（Endpoint） | 需要请求的 HTTP(S) 地址，可选 `catalog` / `search` / `lookup` 三个 |
| 字段映射（Fields） | 从端点返回的 JSON 条目中提取包名、版本、下载直链等字段 |

App 的处理链路：

```text
安装/拉取清单 → 解析并校验 schema → 启用扩展
                                ├─ 搜索：请求 search / catalog / lookup → 映射为结果 → 与内置源合并去重
                                ├─ 更新：请求 catalog 或逐应用 lookup → 匹配本机包名 → 版本护栏 → 展示
                                └─ 下载：downloadUrl + size + referer → 下载/校验 sha256 → 安装
```

三个端点分工：

| 端点 | 主要用途 | 请求方式 |
| --- | --- | --- |
| `catalog` | 一次返回全部应用目录，供更新匹配与本地搜索过滤 | 一次 GET/POST |
| `search` | 按关键词返回搜索结果 | 一次请求，使用 `{query}` |
| `lookup` | 按包名返回单个/多个应用信息 | 更新时每个已安装应用请求一次；搜索时用关键词请求一次 |

至少要配置 `catalog`、`search`、`lookup` 三者之一：

- **更新检查**需要 `catalog` 或 `lookup`；只有 `search` 的扩展只参与搜索。
- **搜索**优先使用 `search`，没有 `search` 时使用 `catalog`，最后退回 `lookup`。
- 同时配置多个端点时，可以针对不同场景使用不同接口（例如搜索用远端搜索 API、更新用静态目录）。

## 2. 五分钟上手

### 2.1 最小可用清单

只提供 `catalog` 一个静态 JSON 文件即可同时支持更新和搜索：

```json
{
  "schema": 1,
  "id": "my-catalog",
  "name": "My Catalog",
  "catalog": "https://example.com/apps.json",
  "fields": {
    "packageName": "packageName",
    "version": "version",
    "downloadUrl": "downloadUrl"
  }
}
```

`https://example.com/apps.json` 返回：

```json
[
  {
    "packageName": "com.example.demo",
    "version": "2.3.1",
    "downloadUrl": "https://cdn.example.com/demo-2.3.1.apk"
  }
]
```

### 2.2 安装步骤

1. 打开 QM Updater 的 **设置 → 扩展设置**。
2. 选择一种方式：
   - **从 URL 拉取**：粘贴清单 JSON 的 `http(s)` 地址，点击「拉取并安装」。
     - GitHub `blob` / `raw` 页面链接会自动转换为 `raw.githubusercontent.com` 地址。
     - 远程安装的扩展可在列表中点击「刷新」重新拉取。
   - **手写 JSON**：粘贴清单文本后点击「校验并保存」；也可以点击「填入示例」加载模板。
3. 安装后在「已安装扩展」中确认开关已开启。
4. 回到「应用」页搜索，或到「更新」页扫描更新。启用/关闭、刷新、删除均即时生效，无需重启 App。

### 2.3 本地自检

保存或拉取时 App 会立即校验清单结构；端点是否可访问、返回 JSON 是否能映射出条目，则在第一次搜索/更新时验证。建议先用 `curl` 确认接口返回结构：

```bash
curl -sS https://example.com/apps.json | head
```

更完整的可直接使用的示例见 [扩展示例库](Source-Extension-Examples)。

## 3. 清单结构（schema 1）

顶层必须是 JSON 对象：

| 字段 | 类型 | 必填 | 说明 / 限制 |
| --- | --- | --- | --- |
| `schema` | number | 是 | 固定为 `1`，其他值会被拒绝 |
| `id` | string | 是 | 唯一标识，2–32 位，匹配 `^[a-z0-9][a-z0-9._-]{1,31}$` |
| `name` | string | 是 | 显示名称，1–48 字符；作为结果卡片的来源名称 |
| `description` | string | 否 | 说明，最多 240 字符 |
| `version` | string | 否 | 清单版本，默认 `1.0.0`，最多 32 字符；更新时建议递增 |
| `author` | string | 否 | 作者；超过 64 字符会被截断 |
| `homepage` | string | 否 | 绝对 `http(s)` 地址；也用于相对链接解析的兜底 |
| `referer` | string | 否 | 下载默认 `Referer`，绝对 `http(s)` 地址 |
| `headers` | object | 否 | 公共请求头（只用于端点请求，不用于拉取清单本身） |
| `catalog` | string \| object | 条件 | 目录端点 |
| `search` | string \| object | 条件 | 搜索端点 |
| `lookup` | string \| object | 条件 | 按包名查询端点 |
| `fields` | object | 是 | 字段路径映射，必须包含 `packageName` / `version` / `downloadUrl` 的路径 |

补充说明：

- 顶层未知字段会被忽略（便于将来扩展）。
- `schema`、`name`、`id` 不能为空；字符串首尾空白会被去除。
- `catalog` / `search` / `lookup` 可以写成 URL 字符串，等价于 `{"url": "..."}`。

## 4. 接口端点（endpoint）

### 4.1 字符串写法

```json
{
  "catalog": "https://example.com/apps.json"
}
```

### 4.2 对象写法

```json
{
  "search": {
    "url": "https://example.com/api/search?q={query}&limit=20",
    "method": "GET",
    "headers": {
      "X-Api-Key": "public-demo-key"
    },
    "body": "",
    "items": "data.apps"
  }
}
```

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `url` | string | 是 | 绝对 `http(s)` 地址，最长 2048 字符，不能含空白；可含占位符 |
| `method` | string | 否 | `GET`（默认）或 `POST` |
| `headers` | object | 否 | 端点专属请求头，覆盖公共 `headers` 中的同名项 |
| `body` | string | 否 | 仅 `POST` 使用，最长 65536 字符；可含占位符，替换值会做 JSON 字符串转义 |
| `items` | string | 否 | 返回 JSON 中条目列表的路径；留空时按根数组/根对象解析 |

### 4.3 请求头规则

- 请求头名称只能包含字母、数字、连字符 `-`，长度 ≤ 128。
- 请求头值最长 2048 字符，不能包含换行符（CR/LF）。
- `headers` 最多 32 项。
- 如果公共 `headers` 和端点 `headers` 都没有 `Accept`，App 会默认添加 `Accept: application/json`。
- `POST` 请求体固定以 `Content-Type: application/json; charset=utf-8` 发送。
- 清单自身拉取/刷新时使用空请求头和 `GET`，因此不要把认证信息放在需要登录才能获取的清单地址里；需要认证的接口放在 `headers` 中（注意：清单中的 Headers 会以明文保存在本地偏好中）。

### 4.4 `items` 路径规则

`items` 使用与字段映射相同的 [JSON 路径语法](#6-字段映射-fields)。常见配置：

| 返回 JSON 形态 | `items` 配置 | 结果 |
| --- | --- | --- |
| 根就是数组 `[{...}, {...}]` | 留空 | 每个元素作为条目 |
| 根是单个对象 `{"packageName": ...}` | 留空 | 根对象作为唯一条目 |
| 包装对象 `{"apps": [{...}]}` | `"apps"` | 取 `apps` 数组 |
| 深层包装 `{"data": {"list": [{...}]}}` | `"data.list"` | 取 `data.list` 数组 |
| 包装对象 `{"data": {"packageName": ...}}` | 留空，字段路径写成 `data.xxx` | 根对象作为唯一条目 |

如果 `items` 指定的路径不存在或不是数组/对象，该端点视为返回空列表。

### 4.5 POST 请求示例

```json
{
  "schema": 1,
  "id": "post-search-demo",
  "name": "POST Search Demo",
  "search": {
    "url": "https://example.com/api/search",
    "method": "POST",
    "headers": {
      "Authorization": "Bearer demo-token"
    },
    "body": "{\"keyword\": \"{query}\", \"pageSize\": 20}",
    "items": "data.items"
  },
  "fields": {
    "name": "name",
    "packageName": "packageName",
    "version": "version",
    "versionCode": "versionCode",
    "downloadUrl": "downloadUrl"
  }
}
```

当用户搜索 `foo bar` 时，body 中的 `{query}` 会被 JSON 转义为 `foo bar`，最终发送：

```json
{"keyword": "foo bar", "pageSize": 20}
```

## 5. 占位符

URL 和 `POST` body 中支持以下占位符（大小写敏感，花括号不能省略）：

| 占位符 | 说明 | `search` 时的值 | `lookup` 时的值 | `catalog` 时的值 |
| --- | --- | --- | --- | --- |
| `{query}` | 搜索关键词 | 用户原始输入（trim 后） | 当前应用包名 | 无（保持原样） |
| `{packageName}` | Android 包名 | 用户原始输入 | 当前应用包名 | 无 |
| `{package}` | `{packageName}` 的别名 | 用户原始输入 | 当前应用包名 | 无 |
| `{version}` | 已安装版本名 | 空字符串 | 当前应用版本名 | 无 |
| `{versionCode}` | 已安装版本号 | 空字符串 | 当前应用 versionCode 的十进制字符串 | 无 |

规则：

- URL 中的替换值会做 URL 编码（空格为 `%20`，中文按 UTF-8 编码）。
- body 中的替换值会做 JSON 字符串转义（`"`、`\`、换行等）。
- **URL** 中出现未知占位符会在保存/拉取清单时直接校验失败；body 中未知占位符保持原样。
- 占位符只替换一层，不会递归展开替换结果。
- `catalog` 请求不会替换占位符，因此不要给 `catalog` 的 URL 放 `{query}` 之类的占位符。

## 6. 字段映射（fields）

`fields` 的每个值是**单条目 JSON 内**的路径，空串表示不读取该字段。

### 6.1 路径语法

| 写法 | 示例 | 说明 |
| --- | --- | --- |
| 点号 | `name`、`data.packageName` | 逐层读取对象字段 |
| 数组下标 | `assets[0].browser_download_url`、`list[2].version` | 下标从 0 开始；越界视为缺失 |
| 纯下标分段 | `[0].name` | 根为数组时读取第 0 项 |
| 带引号的对象键 | `data["download-url"]` | 键中有连字符、点号等特殊字符时使用 |
| 前缀 `$` / `.` | `$.data.name`、`.data.name` | 会被忽略，与 `data.name` 等价 |

### 6.2 字段表

| 字段 | 必填 | 说明 |
| --- | --- | --- |
| `packageName` | 是 | Android 包名；缺失或为空的条目会被跳过 |
| `version` | 是 | 版本名；缺失或为空的条目会被跳过 |
| `downloadUrl` | 是 | APK 下载地址；可以是绝对 URL，也可以相对当前请求 URL/homepage 的路径 |
| `name` | 否 | 应用名称；缺失时回退为 `packageName`；最长保留 120 字符 |
| `versionCode` | 否 | 版本号整数；支持 JSON 数字或数字字符串；缺失/非法/≤0 时为 `0` |
| `sha256` | 否 | 只接受 64 位十六进制字符串（不区分大小写）；不合法会被忽略 |
| `size` | 否 | APK 字节大小；整数或数字字符串；缺失/≤0 时为 `0` |
| `whatsNew` | 否 | 更新说明；最长保留 4000 字符 |
| `icon` | 否 | 应用图标 URL；支持绝对/相对路径；解析失败时用来源默认图标 |
| `referer` | 否 | 单条目下载 `Referer`；未配置时回退到清单顶层 `referer` |

### 6.3 映射处理规则

1. 条目中 `packageName`、`version`、`downloadUrl` 任一为空 → 丢弃该条目。
2. `downloadUrl` 不是有效 `http(s)` 地址且无法解析为相对地址 → 丢弃该条目。
3. 相对地址解析顺序：先相对**当前请求的完整 URL**（包含已展开的占位符）解析，失败再尝试清单 `homepage`。
4. `sha256` 格式合法时统一转为小写；不合法视为未提供。
5. `icon` 会转成 `Uri` 交给结果卡片；没有或无法解析时显示扩展源图标。
6. `downloadUrl`、`size`、`referer` 会组成直链下载信息；`sha256` 会参与下载完成后的文件校验。
7. 同一次端点响应内，按 `packageName|version|versionCode|downloadUrl` 去重。

## 7. 结果解析规则

### 7.1 响应格式要求

- 所有端点响应必须能被 JSON 解析；HTTP 状态码非 2xx 会视为失败（错误信息 `HTTP <code>`）。
- 单次响应体最大 5 MB（超过会报 `Response too large`）。
- 响应 JSON 的根可以是对象或数组，具体取条目方式见 [`items` 路径规则](#44-items-路径规则)。
- 条目必须是 JSON 对象；数组中的非对象元素会被忽略。

### 7.2 `catalog` 结果

- 最多保留前 **1000** 条（按去重后的顺序截取）。
- 目录结果会在内存中缓存 **10 分钟**；期限内的更新检查与基于目录的搜索共用缓存。
- 缓存键包含扩展 `id`、`updatedAt` 和清单 `version`，刷新/重新保存扩展后自动换用新缓存。

### 7.3 `search` 结果

- 最多返回前 **120** 条。
- 按端点返回顺序保留（跨来源聚合时会再按相关度/版本排序）。
- 搜索端点存在时优先使用 `search`；即使配置了 `catalog` 也不会再额外请求目录。

### 7.4 `lookup` 结果

- 更新检查时对每个已安装应用发起一次请求（已忽略应用不参与）。
- 并发上限 **6**，单次请求超时 **12 秒**；单个请求失败或超时只跳过该应用。
- 返回条目会按包名过滤，只保留当前已安装应用的包名。
- 搜索时如果只有 `lookup` 端点，则只发一次请求，把用户关键词同时填入 `{query}`、`{packageName}`、`{package}`。

## 8. 搜索、更新与下载行为

### 8.1 更新检查

1. 启用的扩展各自作为一个独立来源参与并发扫描，并在日志中占独立槽位。
2. 有 `catalog` 端点时：请求一次目录 → 过滤出已安装包名 → 每个包名保留 `versionCode` 最大的一条（相同则取 `version` 字符串较大者）。若 `catalog` 请求抛错且同时配置了 `lookup`，自动回退到 `lookup`；如果 `catalog` 成功返回但为空，不会回退。
3. 没有 `catalog` 时：若配置了 `lookup`，逐个已安装应用查询；都没有则不产生更新。
4. 每个扩展来源整体受 App 的 **60 秒**来源硬超时限制；单个来源超时或失败不影响其它来源。
5. 映射后的更新会进入 App 的版本护栏（比较版本名，平局用 versionCode）：不高于本机版本的条目不会展示；被忽略应用/版本会按 App 现有规则过滤。
6. 同一包名如果同时有内置来源和多个扩展来源命中，更新页会按应用分组展示候选来源；搜索页则跨来源按包名去重（优先更高 versionCode → 是否带合法 SHA-256 → 来源优先级，内置来源优先于扩展源）。

### 8.2 应用搜索

- 所有启用的扩展与内置来源并行执行；某个扩展失败或超时只丢失该来源结果。
- 只有 `search` 时直接使用关键词接口；没有 `search` 但有 `catalog` 时，对目录条目使用与内置搜索相同的相关度算法（应用名/包名）过滤并排序；只有 `lookup` 时按关键词查一次。
- 每个扩展来源在搜索仓库中有 **25 秒**硬超时。
- 搜索页有短期 LRU 缓存（最多 16 组查询+来源组合）；扩展刷新后，来源任务标识包含 `updatedAt`，旧缓存自动不再命中。
- 扩展结果卡片来源名称显示清单 `name`，角标统一使用扩展源图标。

### 8.3 下载与安装

- 条目下载使用 `downloadUrl` 直链；`size` 作为预期大小（未知为 0）；`referer` 作为 `Referer` 请求头。
- 合法的 `sha256` 会传给下载器校验，摘要不一致或文件损坏会判定下载失败。
- 下载流程沿用 App 的现有设置：多线程下载加速、镜像/代理、Root/Shizuku/会话安装等。
- 扩展源的条目始终要求已提供真实 `packageName` 和 `version`，不会走官网源的“下载后识别元数据”流程。

## 9. 存储、刷新与缓存

### 9.1 本地存储

- 已安装扩展保存在应用偏好中，每条记录包含：清单 JSON、启用状态、远程来源地址（如有）、安装时间、最近更新时间。
- 每次启动读取时都会重新用 schema 1 解析器校验；损坏的记录会被忽略，不会导致 App 崩溃。
- 相同 `id` 再次保存/拉取会更新已有记录：
  - 保留原有启用状态；
  - 保留原安装时间，更新 `updatedAt`；
  - 手动保存 JSON 时如果没有提供远程地址，则保留原来的远程地址（方便继续「刷新」远程扩展）。

### 9.2 从 URL 拉取与刷新

- 拉取地址必须是 `http(s)` 绝对地址，长度 ≤ 2048。
- GitHub 链接自动规范化：
  - `https://github.com/<owner>/<repo>/blob/<path>` → `https://raw.githubusercontent.com/<owner>/<repo>/<path>`
  - `https://github.com/<owner>/<repo>/raw/<path>` → `https://raw.githubusercontent.com/<owner>/<repo>/<path>`
  - 查询参数会被去掉（如 `?plain=1`）。
- 清单大小上限 256 KB（UTF-8 字节数）；解析校验失败时不会修改已有扩展。
- 刷新时如果远程清单的 `id` 与当前扩展不同，会拒绝覆盖（错误提示包含 `Extension id changed`），防止远端文件改动覆盖错误对象。
- 没有远程地址的扩展（纯手写保存）不会显示刷新按钮。

### 9.3 删除

- 删除会移除本地记录并清理该扩展的内存目录缓存；正在进行的界面操作会在当前请求结束后失效。

## 10. 限制与安全

| 项目 | 限制 |
| --- | --- |
| 清单 JSON | ≤ 256 KB（UTF-8） |
| 清单/端点 URL | ≤ 2048 字符；必须为绝对 `http(s)`；禁止空白 |
| 请求头 | ≤ 32 个；名称仅字母/数字/`-` 且 ≤ 128 字符；值 ≤ 2048 字符且不能含 CR/LF |
| POST body | ≤ 65536 字符 |
| 字段路径 | ≤ 200 字符 |
| 单次响应体 | ≤ 5 MB |
| 目录条目 | 最多截取 1000 条 |
| 搜索结果 | 最多 120 条 |
| lookup 并发/超时 | 最多 6 并发；单次 12 秒 |
| 搜索来源超时 | 25 秒/来源 |
| 更新来源超时 | 60 秒/来源 |
| 网络超时 | 使用 App 主 HTTP 客户端（当前连接 20 秒、读取 60 秒，并接入镜像/代理设置） |

安全边界：

- 扩展是纯声明式配置，**不能执行脚本或代码**，不能访问本地文件系统。
- 只会向清单中声明的 `http(s)` 端点发起请求；不支持 `file://`、`content://` 等协议。
- `headers` 以明文保存在应用偏好中，且远程清单可以包含任意请求头配置；**不要把长期有效的私密 Token 写进公开分发的清单**。如确实需要认证，建议使用权限最小、可随时撤销的短期令牌，并自行评估清单来源可信度。
- 扩展共用 App 的镜像拦截器与代理配置；不会继承内置来源专用的签名/登录逻辑。
- 请只安装或拉取你信任的清单与接口。扩展能够读取的只是自己请求端点返回的数据，不会获得其它来源的接口数据。

## 11. 托管与分发

### 11.1 静态 JSON（最简单）

把清单和数组 JSON 放在任意支持 HTTPS 的静态托管上：

- GitHub 仓库（使用 `raw.githubusercontent.com` 或 GitHub Pages 域名）
- GitHub Gist Raw 链接
- 对象存储 / CDN（返回 `Content-Type: application/json` 即可；实际上 App 只要响应体是合法 JSON）
- 自己的反向代理或 API 网关

目录结构示例：

```text
my-extension/
├── manifest.json        # 扩展清单
├── apps.json            # catalog 返回的目录数组
└── app/
    ├── com.example.demo.json      # lookup 返回的单应用对象
    └── com.example.other.json
```

清单中引用静态文件：

```json
{
  "schema": 1,
  "id": "my-extension",
  "name": "My Extension",
  "version": "1.0.0",
  "homepage": "https://example.com",
  "catalog": {
    "url": "https://example.com/my-extension/apps.json",
    "items": ""
  },
  "lookup": "https://example.com/my-extension/app/{packageName}.json",
  "fields": {
    "name": "name",
    "packageName": "packageName",
    "version": "version",
    "versionCode": "versionCode",
    "downloadUrl": "downloadUrl",
    "sha256": "sha256",
    "size": "size",
    "whatsNew": "whatsNew",
    "icon": "icon"
  }
}
```

发布到 GitHub 后可以直接在扩展设置里粘贴清单的 `blob` 页面链接；App 会自动转 raw 地址。注意 `raw.githubusercontent.com` 在部分网络环境可能访问缓慢，必要时改用自建 CDN 或镜像地址。

### 11.2 动态接口（API / 反向代理）

如果已有后端，可以让接口直接返回需要的 JSON 结构，减少字段映射复杂度：

- `GET /catalog` → `{"apps": [...]}`
- `GET /search?q=...` → `{"items": [...]}`
- `GET /lookup/{packageName}` → 单个应用对象
- `POST /search` → body 传入关键词，返回包装结果

服务端应当：

- 保证 `packageName`、`version`、`downloadUrl` 稳定存在；
- 对空结果返回 `200` 和空数组/空列表路径（避免让 App 记录一堆 HTTP 错误）；
- 给下载直链正确设置 `Referer` 防盗链白名单，或在清单中配置 `referer`；
- 为 APK 提供准确 `sha256` 与 `size`（可选但强烈推荐）；
- 控制目录响应在 5 MB / 1000 条以内，超出时拆分为搜索/lookup 接口。

### 11.3 版本管理与刷新建议

- 清单字段变化时递增 `version`，并更新扩展页面的「刷新」；`updatedAt` 会随刷新变化并自动换掉旧搜索/目录缓存。
- 清单 `id` 发布后不要修改；修改 `id` 会被当成另一个扩展，刷新时也会因 id 不一致被拒绝。
- 如果只是修正端点数据而不改清单，可直接更新远端接口内容；`catalog` 内存缓存最多 10 分钟，也可以在扩展设置里点「刷新」立即刷新清单（同时更新 `updatedAt`）。

更多示例、常见错误与排错步骤：

- [扩展示例库](Source-Extension-Examples)
- [扩展源排错与 FAQ](Source-Extensions-Troubleshooting)