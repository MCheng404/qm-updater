package com.qm.updater.util

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.util.LruCache

/**
 * 应用信息的轻量缓存。
 *
 * 更新列表要按「系统应用 / 用户应用」分段，而 [com.qm.updater.data.ui.AppUpdate] 里没有这个标志
 * （它由各来源的转换函数构造，逐个补字段要改 8 个来源，容易漏）。
 * 因此这里按包名向 PackageManager 查询，并做缓存 ——
 * 否则列表滚动时每一行都会触发一次跨进程调用，直接掉帧。
 *
 * 除系统标记外，这里也缓存应用显示名（应用清单/更新卡片标题会反复查询），
 * 并在 [com.qm.updater.repository.AppsRepository] 拉取完整包清单时一次性预热，
 * 这样 Compose 组合阶段只读内存缓存，不再触发跨进程 IPC。
 */
private object SystemAppCache : LruCache<String, Boolean>(512)

private object AppLabelCache : LruCache<String, String>(512)

private fun Context.computeSystemFlag(packageName: String): Boolean = runCatching {
    val flags = packageManager.getApplicationInfo(packageName, 0).flags
    val systemMask = ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP
    (flags and systemMask) != 0
}.getOrDefault(false)

/**
 * 是否为系统应用。
 *
 * 「系统应用」包含两类：
 *  · FLAG_SYSTEM：随系统镜像预装；
 *  · FLAG_UPDATED_SYSTEM_APP：预装后被更新过（例如 Chrome、WebView）。
 * 两者在用户眼里都属于「手机自带的」，因此归为同一段。
 *
 * 注意：缓存未命中时会同步查询 PackageManager，只应在 IO 线程调用。
 */
fun Context.isSystemApp(packageName: String): Boolean {
    SystemAppCache.get(packageName)?.let { return it }
    val result = computeSystemFlag(packageName)
    SystemAppCache.put(packageName, result)
    return result
}

/** 只读内存中的系统应用标记；未预热时返回 null，绝不触发 IPC。供 Compose 组合阶段使用。 */
fun Context.cachedSystemApp(packageName: String): Boolean? = SystemAppCache.get(packageName)

/** 内存中的应用显示名；未预热时返回 null，绝不触发 IPC。 */
fun cachedAppLabel(packageName: String): String? = AppLabelCache.get(packageName)

/** 查询并缓存应用显示名；缓存未命中会触发 IPC，只应在 IO 线程调用。 */
fun Context.appLabelCached(packageName: String): String? {
    AppLabelCache.get(packageName)?.let { return it }
    val label = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageName, 0)).toString()
    }.getOrNull()
    if (!label.isNullOrBlank()) AppLabelCache.put(packageName, label)
    return label
}

/** 在 IO 线程预热整份包清单的系统标记与显示名；单个包失败不影响其余包。 */
fun preloadAppInfoCache(context: Context, packages: List<PackageInfo>) {
    val pm = context.packageManager
    val mask = ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP
    for (pi in packages) {
        val pkg = pi.packageName
        if (pkg.isBlank()) continue
        val info = pi.applicationInfo ?: continue
        SystemAppCache.put(pkg, (info.flags and mask) != 0)
        val label = runCatching { info.loadLabel(pm).toString() }.getOrNull()
        if (!label.isNullOrBlank()) AppLabelCache.put(pkg, label)
    }
}

/** 单个应用变化（安装/更新/卸载）时精确失效。 */
fun evictAppInfoCache(packageName: String) {
    SystemAppCache.remove(packageName)
    AppLabelCache.remove(packageName)
}

/** 清理全部缓存（应用清单刷新后调用，避免卸载/重装后判断过期）。 */
fun clearSystemAppCache() {
    SystemAppCache.evictAll()
    AppLabelCache.evictAll()
}

/** 兼容旧调用名。 */
fun clearAppInfoCache() = clearSystemAppCache()