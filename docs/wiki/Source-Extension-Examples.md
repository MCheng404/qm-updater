# 扩展示例库

这里给出多个可以直接改 `id`、`name`、URL 后使用的完整清单示例。字段和运行规则详见 [扩展源编写指南](Source-Extensions)，排错见 [排错与 FAQ](Source-Extensions-Troubleshooting)。

> 提示：在「设置 → 扩展设置 → 手写 JSON」中粘贴后点击「校验并保存」即可检查清单语法与必填项；接口返回是否匹配需要启用后通过搜索/更新验证。

## 1. 静态目录 + 可选 lookup（推荐起点）

适合用 GitHub Pages、对象存储或任何静态服务器托管 `apps.json`。

**清单 `manifest.json`：**

```json
{
  "schema": 1,
  "id": "static-demo",
  "name": "Static Demo",
  "description": "Static catalog hosted as JSON",
  "version": "1.0.0",
  "author": "Demo",
  "homepage": "https://example.com",
  "referer": "https://example.com/",
  "catalog": {
    "url": "https://example.com/static-demo/apps.json",
    "items": "apps"
  },
  "lookup": {
    "url": "https://example.com/static-demo/app/{packageName}.json"
  },
  "fields": {
    "name": "name",
    "packageName": "packageName",
    "version": "version",
    "versionCode": "versionCode",
    "downloadUrl": "downloadUrl",
    "sha256": "sha256",
    "size": "size",
    "whatsNew": "whatsNew",
    "icon": "icon",
    "referer": "referer"
  }
}
```

**`apps.json`：**

```json
{
  "apps": [
    {
      "name": "Demo App",
      "packageName": "com.example.demo",
      "version": "2.3.1",
      "versionCode": 231,
      "downloadUrl": "https://cdn.example.com/demo-2.3.1.apk",
      "sha256": "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
      "size": 18345678,
      "whatsNew": "Bug fixes and improvements",
      "icon": "https://example.com/static-demo/icons/demo.png"
    }
  ]
}
```

**`app/com.example.demo.json`（lookup 返回单对象；字段路径不变）：**

```json
{
  "name": "Demo App",
  "packageName": "com.example.demo",
  "version": "2.3.1",
  "versionCode": 231,
  "downloadUrl": "https://cdn.example.com/demo-2.3.1.apk",
  "sha256": "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
  "size": 18345678,
  "whatsNew": "Bug fixes and improvements"
}
```

## 2. 嵌套字段与数组路径

适合后端返回包装结构，或类似 GitHub Releases 的嵌套资源数组。假设接口返回：

```json
{
  "data": {
    "app": {
      "name": "Nested App",
      "packageName": "com.example.nested",
      "version": "1.8.0",
      "versionCode": 180
    },
    "assets": [
      {
        "browser_download_url": "https://cdn.example.com/nested-1.8.0.apk",
        "size": 9876543,
        "browser_sha256": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
      }
    ],
    "release-notes": "Performance and stability improvements",
    "name-with-dash": "Nested App"
  }
}
```

对应清单：

```json
{
  "schema": 1,
  "id": "nested-demo",
  "name": "Nested Demo",
  "search": {
    "url": "https://example.com/api/search?q={query}"
  },
  "fields": {
    "name": "data.app.name",
    "packageName": "data.app.packageName",
    "version": "data.app.version",
    "versionCode": "data.app.versionCode",
    "downloadUrl": "data.assets[0].browser_download_url",
    "sha256": "data.assets[0].browser_sha256",
    "size": "data.assets[0].size",
    "whatsNew": "data[\"release-notes\"]"
  }
}
```

说明：

- 该响应根是单个对象，所以 `search.items` 留空，根对象作为唯一条目，字段从根路径开始写（`data.app.name`）。
- `fields.whatsNew` 展示了带引号的对象键写法。
- 如果接口返回的是**对象数组**（例如 `[{"data": {...}}]`），`items` 同样留空即可，每个数组元素会作为条目，字段仍相对于每个元素写。
- 如果接口返回的是包装对象里的**数组**（例如 `{"data": [{"app": ...}, ...]}`），配置 `"items": "data"`，并把字段改成相对元素的路径（如 `app.name`、`assets[0].browser_download_url`）。`items` 取的节点本身会成为单条目的根，因此字段路径不要再重复写 `items` 路径的前缀。

## 3. POST 搜索端点

适合用请求体传关键词的 API。

**清单：**

```json
{
  "schema": 1,
  "id": "post-search-demo",
  "name": "POST Search Demo",
  "description": "POST JSON search API demo",
  "search": {
    "url": "https://api.example.com/v1/search",
    "method": "POST",
    "headers": {
      "Authorization": "Bearer replace-with-your-token",
      "X-Client": "qm-updater"
    },
    "body": "{\"keyword\": \"{query}\", \"limit\": 20}",
    "items": "data.items"
  },
  "fields": {
    "name": "title",
    "packageName": "pkg",
    "version": "versionName",
    "versionCode": "versionCode",
    "downloadUrl": "apk.url",
    "size": "apk.size",
    "sha256": "apk.sha256"
  }
}
```

**接口返回：**

```json
{
  "code": 0,
  "data": {
    "items": [
      {
        "title": "POST App",
        "pkg": "com.example.postapp",
        "versionName": "3.0.0",
        "versionCode": 300,
        "apk": {
          "url": "https://cdn.example.com/postapp-3.0.0.apk",
          "size": "12582912",
          "sha256": "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
        }
      }
    ]
  }
}
```

要点：

- `method` 为 `POST` 时，请求体按 `application/json; charset=utf-8` 发送。
- body 里的 `{query}` 会做 JSON 字符串转义。
- `size` 支持数字字符串（如 `"12582912"`）。
- 不要把真实长期 Token 提交到公开仓库；此清单只作为结构示例。

## 4. 仅 lookup 源（按包名逐应用查询）

适合每个应用一个独立 JSON 文件或按包名查询的接口（没有统一目录）。

**清单：**

```json
{
  "schema": 1,
  "id": "lookup-only-demo",
  "name": "Lookup Only Demo",
  "lookup": {
    "url": "https://example.com/api/app/{packageName}?version={version}&versionCode={versionCode}",
    "headers": {
      "Accept": "application/json"
    }
  },
  "fields": {
    "name": "name",
    "packageName": "packageName",
    "version": "version",
    "versionCode": "versionCode",
    "downloadUrl": "downloadUrl",
    "whatsNew": "whatsNew"
  }
}
```

**查询 `com.example.demo` 时请求：**

```text
https://example.com/api/app/com.example.demo?version=2.3.0&versionCode=230
```

返回可以是单个对象，也可以是根数组：

```json
{
  "name": "Demo App",
  "packageName": "com.example.demo",
  "version": "2.3.1",
  "versionCode": 231,
  "downloadUrl": "https://cdn.example.com/demo-2.3.1.apk",
  "whatsNew": "Fixes"
}
```

注意：

- 更新检查会为**每个已安装应用**发一次请求（最多 6 并发，单次 12 秒），应用很多时可能较慢；能提供 `catalog` 时优先用目录。
- 如果接口对没有收录的包返回 `404`，该应用会被跳过（日志记录失败），不会中断整个扩展。
- 搜索时如果只配置了 `lookup`，App 会把搜索词填入 `{query}`、`{packageName}`、`{package}` 发起一次请求。

## 5. 仅搜索源（不参与更新）

```json
{
  "schema": 1,
  "id": "search-only-demo",
  "name": "Search Only Demo",
  "search": {
    "url": "https://example.com/search?q={query}",
    "items": "apps"
  },
  "fields": {
    "name": "name",
    "packageName": "packageName",
    "version": "version",
    "downloadUrl": "url"
  }
}
```

只有 `search` 的扩展也会出现在「应用」页的在线搜索结果中，但不会出现在「更新」页扫描结果里。如果希望它参与更新检查，请额外配置 `catalog` 或 `lookup`。

## 6. 相对下载地址、图标与 Referer

`downloadUrl`、`icon`、`referer` 支持相对当前请求 URL 的路径。假设 `search` 请求地址是 `https://example.com/api/search?q=demo`，接口返回：

```json
{
  "apps": [
    {
      "name": "Relative URL App",
      "packageName": "com.example.relative",
      "version": "1.2.0",
      "versionCode": 120,
      "downloadUrl": "/files/relative-1.2.0.apk",
      "icon": "icons/relative.png",
      "size": 4096000,
      "whatsNew": "Relative URLs demo"
    }
  ]
}
```

清单：

```json
{
  "schema": 1,
  "id": "relative-demo",
  "name": "Relative Demo",
  "homepage": "https://cdn.example.com",
  "referer": "https://example.com/downloads/",
  "search": {
    "url": "https://example.com/api/search?q={query}",
    "items": "apps"
  },
  "fields": {
    "name": "name",
    "packageName": "packageName",
    "version": "version",
    "versionCode": "versionCode",
    "downloadUrl": "downloadUrl",
    "icon": "icon",
    "size": "size",
    "whatsNew": "whatsNew"
  }
}
```

解析结果：

- `/files/relative-1.2.0.apk` → `https://example.com/files/relative-1.2.0.apk`（相对当前请求 URL）
- `icons/relative.png` → `https://example.com/api/icons/relative.png`（相对当前请求 URL 目录）
- 下载时会带上清单顶层的 `Referer: https://example.com/downloads/`（条目里的 `fields.referer` 可以覆盖）

## 7. 仅搜索源使用 `catalog` 做本地过滤

没有 `search` 接口时，只配置 `catalog` 也能搜索：App 会拉取目录并按应用名/包名相关度排序，最多返回 120 条结果。

```json
{
  "schema": 1,
  "id": "catalog-search-demo",
  "name": "Catalog Search Demo",
  "catalog": {
    "url": "https://example.com/apps.json",
    "items": "apps"
  },
  "fields": {
    "name": "name",
    "packageName": "packageName",
    "version": "version",
    "downloadUrl": "downloadUrl"
  }
}
```

## 8. 在 GitHub 上托管（最快路径）

1. 新建一个公开仓库（或使用现有仓库的目录），放入 `manifest.json` 和 `apps.json`。
2. 打开 `manifest.json` 的 GitHub 页面，复制地址栏中的 `blob` 链接，例如：
   `https://github.com/<owner>/<repo>/blob/main/ext/manifest.json`
3. 在 App 的「扩展设置 → 从 URL 拉取」粘贴该链接并安装。App 会自动转成对应的 `raw.githubusercontent.com` 地址。
4. 清单里的端点 URL 使用绝对地址（如 `https://raw.githubusercontent.com/<owner>/<repo>/main/ext/apps.json` 或 GitHub Pages/CDN 地址）。

仓库内附带的完整模板：根目录 `docs/Source-Extensions.example.json`（与「手写 JSON → 填入示例」内容接近，可直接改成自己的地址）。

## 9. 发布前检查清单

- [ ] `id` 唯一；发布后不随意更改
- [ ] `schema` 为 `1`，`name`/`fields` 必填项齐全
- [ ] `fields` 的三个必填映射（`packageName`、`version`、`downloadUrl`）能从每条返回数据中取到非空值
- [ ] `items` 路径与接口返回结构匹配（根数组可留空）
- [ ] 下载地址为可直接访问的 APK（不是 HTML 详情页），必要时配置 `referer`
- [ ] 如果提供 `sha256`，确认是 APK 文件的真实 SHA-256（64 位十六进制）
- [ ] 目录条目数 ≤ 1000、响应体 ≤ 5 MB
- [ ] 不要将私密 Token 写进公开分发的清单
- [ ] 修改清单后递增 `version` 并在 App 内点「刷新」