<div align="center">

<img src="docs/assets/logo.png" width="112" alt="QM Updater ロゴ" />

# QM Updater

**Windows と Android のための、軽量でモダンな統合アップデートセンター。**
1 つのリポジトリ · 1 つのバージョン · 2 つのプラットフォーム。

[![Release](https://img.shields.io/github/v/release/MCheng404/qm-updater?style=flat-square)](https://github.com/MCheng404/qm-updater/releases)
[![License](https://img.shields.io/badge/License-GPL--3.0-blue?style=flat-square)](LICENSE)
[![Platforms](https://img.shields.io/badge/Platform-Windows%20%7C%20Android-0ea5e9?style=flat-square)](#インストール)
[![Downloads](https://img.shields.io/github/downloads/MCheng404/qm-updater/total?style=flat-square)](https://github.com/MCheng404/qm-updater/releases)
[![Stars](https://img.shields.io/github/stars/MCheng404/qm-updater?style=flat-square)](https://github.com/MCheng404/qm-updater/stargazers)
[![Codeberg](https://img.shields.io/badge/Codeberg-MCheng404%2Fqm--updater-2185D0?style=flat-square&logo=codeberg&logoColor=white)](https://codeberg.org/MCheng404/qm-updater)
[![Coolapk](https://img.shields.io/badge/Coolapk-MCheng404-ff7a00?style=flat-square)](https://www.coolapk.com/u/22414815)

[English](README.md) · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · **日本語**

</div>

QM Updater はソフトウェアの更新を 1 か所にまとめます。**Windows** では Agent プラットフォーム、npm、winget、pip の更新確認を統合し、**Android** ではアプリストア、公式サイト、拡張可能なソースを集約して、モダンな検索、マルチスレッドダウンロード、サイレントインストールを提供します。両プラットフォームは同じバージョン番号を共有し、1 つの GitHub Release で同時に配信されます。

## スクリーンショット

### Windows デスクトップ

| アップデートセンター | 情報とアップデート確認 |
| :---: | :---: |
| <img src="docs/assets/screenshots/desktop-updates.jpg" width="480" alt="デスクトップの更新一覧" /> | <img src="docs/assets/screenshots/desktop-about.jpg" width="480" alt="デスクトップの情報画面" /> |
| 4 ソース統合の更新一覧とリアルタイムログ | 情報、リンク、内蔵アップデート確認 |

### Android

| Miuix · アプリ | Miuix · 情報 | Liquid Glass · アプリ |
| :---: | :---: | :---: |
| <img src="docs/assets/screenshots/android-miui-apps.jpg" width="220" alt="Miuix アプリ一覧" /> | <img src="docs/assets/screenshots/android-miui-about.jpg" width="220" alt="Miuix 情報画面" /> | <img src="docs/assets/screenshots/android-liquid-apps.jpg" width="220" alt="Liquid Glass アプリ一覧" /> |
| インストール済みアプリ、パッケージ名、署名 | バージョン情報、リンク、セルフアップデート | フローティング操作とガラス調 UI |

| Liquid Glass · 更新 | Liquid Glass · 情報 | ApkMirror · 更新 |
| :---: | :---: | :---: |
| <img src="docs/assets/screenshots/android-liquid-updates.jpg" width="220" alt="Liquid Glass 更新一覧" /> | <img src="docs/assets/screenshots/android-liquid-about.jpg" width="220" alt="Liquid Glass 情報画面" /> | <img src="docs/assets/screenshots/android-apkmirror-updates.jpg" width="220" alt="ApkMirror 更新一覧" /> |
| 複数ソースの更新とアプリごとのダウンロード | Liquid Glass テーマと動的壁紙 | ダークテーマの ApkMirror 候補 |

## ハイライト

| | |
| --- | --- |
| 🪟 **2 プラットフォームを 1 リリースで** | Windows デスクトップ（Tauri 2 + Rust + Vue 3）と Android（Kotlin + Jetpack Compose）が同じバージョンとリリースページを共有します。 |
| 🔄 **豊富な更新ソース** | デスクトップは Agent プラットフォーム + npm / winget / pip、Android は 16 の内蔵更新ソースと宣言型 JSON 拡張ソースに対応。 |
| 🎨 **Android の 2 つの UI フロントエンド** | **Miuix**（HyperOS スタイル）と **Liquid Glass**（Glasmio + backdrop）を実行時に切り替え可能。 |
| 🔐 **多彩なインストール方式** | システムインストーラー、Root、Shizuku、独自 ADB / ワイヤレスデバッグペアリングに対応。 |
| ⚡ **高速でネイティブな操作感** | GPU ブラー、予測型戻る、iOS 風スクロール、マルチスレッド分割ダウンロード、CPU コア割り当て。 |
| 🌍 **多言語ドキュメント** | アプリ内は簡体字中国語 / 繁体字中国語 / 英語。ドキュメントは英語・中国語・日本語。 |

## Windows デスクトップ

- **Agent プラットフォームと統合アップデート確認** — Agent プラットフォーム（OpenClaw、T3 Code、WorkBuddy、Claude、Antigravity、さらに Claude Code、Codex CLI、Gemini CLI、OpenCode、Qwen Code、GitHub Copilot CLI など）、npm グローバルパッケージ、winget、pip を 1 つの一覧で確認。デスクトップ版 Agent は winget 経由で更新し、独立した CLI は各公式の更新方法を使ったうえでバージョンを検証します。
- **2 種類の通知** — アプリ内アクリル通知と Windows システム通知。位置と表示時間を設定可能。
- **テーマ** — ライト / ダーク / システム追従、6 種のカラープリセット、アクセントカラー・文字色・背景の不透明度・角丸をカスタマイズ可能。
- **多言語** — 簡体字中国語と英語を設定画面で切り替え。
- **無視リスト** — このバージョンを無視（新しいバージョンで自動復帰）または永久に無視（ブラックリストから削除可能）。
- **起動時の動作** — ログイン時の自動起動と起動時の自動確認に対応。認証が必要なネットワーク向けに遅延時間を設定可能。
- **フォントのカスタマイズ** — LXGW Neo XiHei Plus、Inter、JetBrains Mono を内蔵。システムフォント、フォルダー、フォントファイルから選択可能。
- **日次ログと情報ウィンドウ** — ログを日ごとに保存し、ワンクリックで開けます。GitHub、Coolapk、Codeberg へのリンクも掲載。
- **ネイティブビルド** — x64 と ARM64 を個別にビルド。

## Android アプリ

### 更新ソース

- **16 の内蔵ソース**
  - 中国国内：公式サイト、Tencent MyApp（応用宝）、vivo アプリストア、Xiaomi ストア、Coolapk、Appchina、7723 Game。
  - 海外：LSPosed Module Repo、GitHub、F-Droid、IzzyOnDroid、GitLab、Aptoide、APKPure、APKMirror、Google Play。
- **公式サイトソース（既定で有効）** — 24 の人気アプリ向けに調整済み（WeChat、Bilibili、QQ、QQ Music、NetEase Cloud Music、Tencent Video、iQIYI、Baidu Maps、Alipay、Douyu、WPS Office、Xunlei、Douyin、Meituan、Amap、UC Browser、Quark、NetEase Mail Master、TIM、Coolapk、Tongyi、Tencent Yuanbao、DeepSeek、Taobao）。汎用ページ/スクリプト解析、カスタムサイト追加、ABI に応じたパッケージ選択、ダウンロード後の APK メタデータ検査とパッケージ名検証に対応。
- **GitHub ソース** — Releases と Actions ワークフロー成果物のチャネルを個別に選択可能。匿名 API の制限時は Actions 成果物を nightly.link の suite URL にフォールバック。任意の Personal Access Token に対応し、空欄なら従来どおり匿名アクセス。トークンは `api.github.com` にのみ送信され、ミラー URL では自動的に削除されます。
- **APKMirror ソース** — まず直接ダウンロードリンクを解決。Cloudflare Turnstile が表示された場合はアプリ内 WebView で認証し、取得した `cf_clearance` を再利用できます。外部ブラウザへのフォールバックも可能で、既定モードとカスタムモードを設定できます。
- **Play ソース** — 地域選択、安全性チェック、メタデータ取得に対応。
- **検証** — SHA-256 とファイルサイズの検証、署名比較、Tencent MyApp の署名/配信停止チェック、F-Droid の厳密な署名照合、Xiaomi 候補の重複除去。
- **無視リスト** — 無視したアプリを管理する専用画面からいつでも復元できます。

### 検索

- **モダンなマルチソース検索** — ソースごとに独立したコルーチンとタイムアウトで並列検索し、届いた順に表示。クエリ正規化（NFKC、トークン分割、パッケージ名）、関連度順、LRU キャッシュに対応。
- **中国語に強いマッチング** — pinyin4j によるピンイン全文・頭文字検索（多音字を含む）と、Jaro-Winkler による入力ミス許容。
- **AppMarket 準拠の検索ソース** — Coolapk、Appchina、7723 Game、LSPosed Module Repo の検索・更新確認を追加し、各ソースに公式公開アイコンを適用。Tencent MyApp、vivo アプリストア、Xiaomi ストア、APKMirror、F-Droid、IzzyOnDroid、GitHub、GitLab、APKPure、Aptoide、Google Play、公式サイト検索も利用可能。
- **検索ソース設定** — 専用ページでオンライン検索のマスタースイッチ、更新ソースとは独立したソース別スイッチ、広告結果・軽量/クラウドゲーム・事前登録アプリのフィルターを設定できます。
- **インストール済みバージョン連携** — オンライン結果をパッケージ名で端末内のアプリと照合し、可能な限り実際のローカルバージョンを表示します。

### ダウンロードとインストール

- **モダンなダウンロードエンジン** — OkHttp + コルーチン + HTTP Range による並列分割ダウンロード（2〜8 接続、既定 4）。一時停止 / 再開 / キャンセル、指数バックオフ再試行、空き容量チェック、レジューム、サイズ / SHA-256 検証に対応。
- **APK キャッシュ** — 完了したパッケージは `filesDir/apk-cache` に保存され、アプリを閉じた場合やシステムインストーラーの確認待ちでも再ダウンロード不要。256 MB〜4 GB（既定 1 GB）で調整可能、LRU で削除、ワンタップでクリア。
- **サイレントインストール** — Root、Shizuku、独自 ADB クライアントに対応。ワイヤレスデバッグのペアリングコード入力フローを案内し、Shizuku が利用可能な場合は ADB 設定を開発者向けオプション内へ移動します。
- **分割パッケージとシステムインストーラーの修正** — xapk/apks に対応し、base.apk を優先、アプリラベルを設定し、エントリに `.apk` 拡張子を付けて N/A 表示を修正。
- **インストール元の制御** — サイレントインストール時に Google Play インストール元（`com.android.vending`）を偽装可能（Play Integrity は回避しません）。
- **即時フィードバックと事前チェック** — ダウンロードをタップするとカードと全体の進捗が即座に更新。再タップは実行中として拒否。リンク欠落、サイレントチャネル未接続、権限不足はダウンロード前に報告されます。
- **ダウンロードカード表示** — ダウンロード中はアプリ名、進捗バー、状態、対象バージョン、操作ボタンに絞ったレイアウトへ切り替わります。
- **進捗通知** — 通知シェードにダウンロード/インストールの進捗と失敗理由を表示。フローティングバーの位置は上部/下部から選択可能。

### UI と使い勝手

- **2 つの UI フロントエンド** — Miuix と Liquid Glass を即時に切り替え。Liquid Glass は Android 12 以上が必要で、それ未満では自動的に Miuix へフォールバック。
- **テーマとアクセントカラー** — ライト / ダーク / システム追従。アクセントカラーは現在のアプリ背景（既定）、システム壁紙（Material You、Android 12 以上）、カスタムカラーから選択可能。
- **動的壁紙** — コードで描画する 5 種類の動的壁紙を既定で有効化。単色やカスタム画像、不透明度調整にも対応。
- **GPU エフェクトとアニメーション** — Haze 2.3.0 による上下バーの GPU ブラー、独自 GPU 壁紙ブラー、GPU アクセラレーションの切り替え、2 スタイルのプルリフレッシュ、Miuix のフローティングカプセルトップバー、滑らかな画面遷移。
- **操作性の調整** — スタイル別の予測型戻るプリセットと終了方向設定、iOS 風スクロール（既定）とクラシック/カスタムモード、高リフレッシュレート最適化、フォントスケール時のタッチ不具合修正、JNI による big/medium/little コア割り当て。
- **アプリ情報** — アプリアイコン、パッケージ名、インストール済みバージョン、署名 SHA-256 / SHA-1、候補ソース/バージョン、パッケージ SHA-256 を表示し、タップでコピー可能。アイコンのキャッシュで再読み込みの引っかかりを軽減。
- **初回セットアップ** — 必要な権限ステップ（通知、不明なアプリのインストール、バッテリー最適化、ワイヤレスデバッグ ADB）、画面遷移アニメーション、1 列レイアウト。
- **アプリ内アップデート** — 情報画面からバージョン確認と更新が可能。フローティング更新ダイアログに更新履歴を表示し、両フロントエンドに対応。
- **開発者モード** — 情報画面のスイッチで開発者設定を解除でき、カスタムソースの端末情報リクエストやデバッグ項目を設定可能。
- **拡張とクラウドドライブ** — コード実行を伴わない宣言型 JSON 拡張ソース、内蔵の gndown / osssr サンプル（既定で無効、削除・復元可能）、Lanzou・Quark・123pan・CTFile・Baidu Netdisk の直接リンク解析を内蔵。
- **MCP サービス** — 内蔵 MCP サーバーページでエンドポイント/トークン、LAN バッジ、コピー可能な ADB ポート転送コマンド、ツール一覧を表示し、両フロントエンドに対応。

## インストール

最新版は [Releases](https://github.com/MCheng404/qm-updater/releases) からダウンロードしてください。各リリースには同じバージョンの両プラットフォーム用ファイルが含まれます。

| プラットフォーム | ファイル |
| --- | --- |
| Windows x64 | `qm-updater-<version>-x64-setup.exe`（インストーラー）/ `qm-updater-x64.exe`（ポータブル） |
| Windows ARM64 | `qm-updater-<version>-arm64-setup.exe`（インストーラー）/ `qm-updater-arm64.exe`（ポータブル） |
| Android | `qm-updater-<version>-universal.apk` と、`-arm64-v8a.apk`、`-armeabi-v7a.apk`、`-x86_64.apk`、`-x86.apk` の ABI 別 APK（minSdk 26、セルフアップデートで ABI を自動選択） |

- リリースノートには **デバイス別インストールガイド** の表が付属し、対応ファイルを直接ダウンロードできます。
- `SHA256SUMS.txt` が全リリース成果物を網羅します。ソースコードは [Codeberg](https://codeberg.org/MCheng404/qm-updater) にもミラーされています。

## ソースからビルド

### 必要条件

| 対象 | 必要条件 |
| --- | --- |
| デスクトップ | Node.js、npm、安定版 Rust ツールチェーン、Windows では VS Build Tools（WebView2） |
| Android | JDK 17、Android SDK Platform 37.2、NDK 27.2.12479018、CMake 3.22.1（Gradle Wrapper 同梱） |

```bash
# ---- Windows デスクトップ ----
npm install
npm run tauri:dev          # 開発モード
npm run tauri:build        # x64 リリース
npm run tauri:build -- --target aarch64-pc-windows-msvc   # ARM64 リリース

# ---- Android ----
cd android
./gradlew :app:testDebugUnitTest :app:assembleDebug     # 単体テスト + デバッグ APK
./gradlew :app:assembleRelease                          # リリース APK（ABI 別）
```

- Android の `versionName` / `versionCode` はリポジトリルートの `package.json` とコミット数から自動算出されます。CI では `BUILD_VERSION` / `BUILD_NUMBER` で上書き可能。
- Android は Glasmio と AndroidX Compose の AAR メタデータ要件により `compileSdk = 37.2` が必要です。`targetSdk` は 37、`minSdk` は 26 のままです。

## プロジェクト構成

```text
.
├── docs/
│   ├── assets/                  # ロゴと README 用スクリーンショット
│   ├── releases/                # 手動管理のリリースノート（vX.Y.Z.md）
│   ├── wiki/                    # Wiki ソース：拡張ガイド、サンプル、FAQ
│   └── Source-Extensions.md
├── src/                         # デスクトップフロントエンド（Vue 3 + TypeScript）
│   ├── views/                   # MainView / SettingsView / AboutView / NotifyView
│   ├── components/              # TitleBar / UpdateItem / ToastCard
│   └── app/                     # i18n / テーマ / フォント / 設定 / ストア / アイコン
├── src-tauri/                   # デスクトップバックエンド（Rust + Tauri 2）
│   └── src/sources/             # agent（Agent プラットフォーム）/ npm / winget / pip
├── android/                     # Android アプリ（Kotlin + Jetpack Compose）
│   └── app/src/main/kotlin/com/qm/updater/
│       ├── repository/          # 更新 / 検索 / 各ソース実装
│       ├── download/            # APKMirror 解決と Cloudflare 認証調整
│       ├── service/             # Retrofit サービスと GitHub 認証インターセプター
│       ├── viewmodel/           # 検索、設定、インストールフロー
│       ├── util/                # Downloader、インストーラー、Xiaomi 署名、ミラー
│       └── ui/                  # Compose 画面、2 フロントエンド、コンポーネント
├── scripts/                     # バージョン同期、リリースノート、チェック、CI 補助
└── .github/workflows/           # auto-tag.yml、release.yml、test-build.yml
```

## CI とリリース

- **単一のバージョンソース**：リポジトリルートの `package.json` の `version`。
- **プッシュでリリース**：バージョンを上げて `refactor/vue-frontend` にプッシュすると、[`auto-tag.yml`](.github/workflows/auto-tag.yml) が `vX.Y.Z` タグを作成し、[`release.yml`](.github/workflows/release.yml) を起動します。
- **1 リリースで両プラットフォーム**：`release.yml` が Windows x64/ARM64 のインストーラーとポータブル版、Android の ABI 別 release APK を並列ビルドし、1 つの GitHub Release で公開します。
- **リリースノート**：`docs/releases/vX.Y.Z.md` があれば優先使用し、自動生成のデバイス別インストールガイド表を追加します。
- **手動ビルド**：`release.yml` と `test-build.yml` は `workflow_dispatch` に対応（正式タグが存在する場合、テストビルドは `vX.Y.Z-build.<run>` タグでプレリリースを公開）。

## ドキュメントとコミュニティ

- **Wiki ソース**：[ホーム](docs/wiki/Home.md) · [拡張ソースガイド](docs/wiki/Source-Extensions.md) · [サンプル集](docs/wiki/Source-Extension-Examples.md) · [トラブルシューティング](docs/wiki/Source-Extensions-Troubleshooting.md)
- **拡張マニフェスト例**：[`docs/Source-Extensions.example.json`](docs/Source-Extensions.example.json)
- **リリースノート一覧**：[`docs/releases/`](docs/releases)
- **フィードバック**：[GitHub Issues](https://github.com/MCheng404/qm-updater/issues)
- **ミラー**：[Codeberg](https://codeberg.org/MCheng404/qm-updater)
- **作者**：[GitHub @MCheng404](https://github.com/MCheng404) · [Coolapk](https://www.coolapk.com/u/22414815) · [Codeberg](https://codeberg.org/MCheng404)

## クレジット

QM Updater は数多くのオープンソースプロジェクトに支えられています。アプリ内の **情報 → オープンソース参照** ページに完全な一覧と元リポジトリの説明を掲載しています。主な参照元は次のとおりです。

- **AppMarket** — Coolapk、Appchina、7723 Game、LSPosed Module Repo、Tencent MyApp、vivo、Xiaomi ストア検索の実装と解析ルール
- **Miuix**、**Glasmio**、**Haze**、**AndroidLiquidGlass / backdrop**、**androidx graphics-shapes**、**HyperNotification** — Android UI、GPU エフェクト、フォーカス通知のサポート
- **Mihon**、**web-to-app** — アプリ内 Cloudflare 認証と Cookie 再利用の参考実装
- **ApkUpdater** などの上流プロジェクト — 着想と初期アーキテクチャ

各商標およびアプリ名はそれぞれの所有者に帰属します。

## ライセンス

QM Updater は **GNU General Public License v3.0** で公開されています。詳細は [LICENSE](LICENSE) を参照してください。