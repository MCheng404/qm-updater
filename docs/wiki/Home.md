# QM Updater Wiki

欢迎来到 **QM Updater** 的 Wiki。这里存放面向用户与扩展开发者的使用指南。

## 扩展源（Source Extensions）

QM Updater 的 Android 端支持通过「**设置 → 扩展设置**」添加自定义更新/搜索来源。扩展是一份纯声明式 JSON 清单，**不执行代码**；App 根据清单请求 HTTP(S) 接口，并把返回 JSON 字段映射成应用信息，然后与内置来源一起参与搜索、更新检查与下载。

| 页面 | 内容 |
| --- | --- |
| [扩展源编写指南](Source-Extensions) | 清单 schema 1 完整字段说明、端点配置、占位符、JSON 字段路径、运行行为、安全限制与托管方式 |
| [扩展示例库](Source-Extension-Examples) | 可直接套用的完整清单：静态目录、嵌套字段、POST 搜索、仅 lookup、仅搜索、相对地址等 |
| [扩展源排错与 FAQ](Source-Extensions-Troubleshooting) | 校验错误信息对照表、搜索/更新无结果排查、下载失败原因、常见问题 |

### 最小示例

清单 `my-catalog.json`：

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

`apps.json`：

```json
[
  {
    "packageName": "com.example.demo",
    "version": "2.3.1",
    "downloadUrl": "https://cdn.example.com/demo-2.3.1.apk"
  }
]
```

在 App 中打开「设置 → 扩展设置」，粘贴清单 URL 或直接粘贴 JSON 保存即可。更多字段与示例见上方指南。

## 项目链接

- [GitHub 仓库](https://github.com/MCheng404/qm-updater)
- [Codeberg 仓库](https://codeberg.org/MCheng404/qm-updater)
- [Releases](https://github.com/MCheng404/qm-updater/releases)
- [Issues](https://github.com/MCheng404/qm-updater/issues)