package com.qm.updater.ui.component

import android.content.Context
import android.net.Uri
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import coil3.compose.AsyncImage
import com.qm.updater.R
import com.qm.updater.data.official.isSyntheticOfficialPackage
import com.qm.updater.data.ui.AppInstalled
import com.qm.updater.data.ui.AppUpdate
import com.qm.updater.data.ui.Source
import com.qm.updater.ui.frontend.UiPill
import com.qm.updater.ui.frontend.LocalAppearanceConfig
import com.qm.updater.ui.frontend.frontendColors
import com.qm.updater.ui.frontend.squircleShape
import com.qm.updater.util.getAppIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 已安装应用图标的内存缓存。
 *
 * === 这是「界面卡顿」的主因修复 ===
 * 上一版在组合期直接调用 `context.getAppIcon(pkg).toBitmap(w, h)`：
 *  1. `getApplicationIcon` 是向 system_server 的 **IPC**，109 个应用就是 109 次同步 IPC；
 *  2. `toBitmap` 会真正解码一张位图（MIUI 自适应图标原始尺寸 405×405，可在 logcat 中看到
 *     `ImageDecoder_nDecodeBitmap: width = 405, height = 405` 反复出现）；
 *  3. 两者都发生在**主线程的组合阶段**，于是滚动时每一帧都在解码，直接掉帧。
 *
 * 现在改为：主线程只查缓存，未命中则丢到 IO 线程解码，完成后回填缓存并触发局部重组。
 */
private object IconCache : LruCache<String, ImageBitmap>(
	/*
	 * 按**字节**限流，而不是按条数。
	 *
	 * 原来写的是 `LruCache(400)` —— 400 条，而单张 195×195 的 ARGB_8888 位图约 152KB，
	 * 也就是缓存最多可占 **约 61MB**。滚动时这些位图长期驻留、又不断有新图进来，
	 * 会持续触发 GC，表现就是掉帧。改为按字节上限（约 20MB ≈ 130 张）后内存可控。
	 */
	20 * 1024 * 1024
) {

	override fun sizeOf(key: String, value: ImageBitmap): Int =
		value.width * value.height * 4

	fun key(packageName: String, sizePx: Int) = "$packageName@$sizePx"

	fun load(context: Context, packageName: String, sizePx: Int): ImageBitmap? {
		val cacheKey = key(packageName, sizePx)
		get(cacheKey)?.let { return it }
		val decoded = runCatching {
			context.getAppIcon(packageName)
				?.toBitmap(width = sizePx, height = sizePx)
				?.asImageBitmap()
		}.getOrNull() ?: return null
		put(cacheKey, decoded)
		return decoded
	}
}

/**
 * 后台预取应用图标（顺序解码，降低滚动时首次加载的解码/GC 尖峰）。
 * 应在 IO 线程调用；已在缓存中的图标会直接跳过。
 */
fun prefetchAppIcons(context: Context, packageNames: List<String>, sizePx: Int) {
	val appContext = context.applicationContext
	val tid = android.os.Process.myTid()
	val previousPriority = android.os.Process.getThreadPriority(tid)
	// 预取属于后台工作：降低线程优先级，避免与列表滚动争抢 CPU 造成首屏滑动掉帧
	android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
	try {
		packageNames.forEach { packageName ->
			if (isSyntheticOfficialPackage(packageName)) return@forEach
			runCatching { IconCache.load(appContext, packageName, sizePx) }
		}
	} finally {
		android.os.Process.setThreadPriority(previousPriority)
	}
}

/**
 * 应用图标。
 * 已安装应用读本地 Drawable（后台解码 + 缓存）；搜索结果只有远程 iconUri 时才走 Coil。
 *
 * 裁切形状使用 androidx graphics-shapes 的连续曲率圆角（[squircleShape]），
 * 与 Miuix 0.9.5 的平滑圆角方向一致，比普通 RoundedCornerShape 的「圆弧拐角」更接近系统图标观感。
 */
@Composable
fun AppIcon(
	packageName: String,
	iconUri: Uri = Uri.EMPTY,
	size: Dp = 52.dp,
	modifier: Modifier = Modifier,
	fallbackIconRes: Int = R.drawable.ic_empty
) {
	val shape = squircleShape(radiusFraction = LocalAppearanceConfig.current.appIconCorner)
	val context = LocalContext.current
	val sizePx = with(LocalDensity.current) { size.roundToPx() }
	val hasRemoteIcon = iconUri.toString().isNotEmpty()
	// 官网占位包名（official.<host>）不是真实安装包，跳过 PackageManager 查询直接用来源兜底图标
	val synthetic = isSyntheticOfficialPackage(packageName)

	val bitmap by produceState<ImageBitmap?>(
		initialValue = if (hasRemoteIcon || synthetic) null else IconCache.get(IconCache.key(packageName, sizePx)),
		key1 = packageName,
		key2 = sizePx,
		key3 = hasRemoteIcon
	) {
		if (!hasRemoteIcon && !synthetic && value == null) {
			value = withContext(Dispatchers.IO) { IconCache.load(context, packageName, sizePx) }
		}
	}

	Box(
		modifier
			.size(size)
			.clip(shape)
			.background(frontendColors().cardContainer)
	) {
		when {
			bitmap != null -> Image(
				bitmap = bitmap!!,
				contentDescription = null,
				contentScale = ContentScale.Fit,
				modifier = Modifier.size(size)
			)

			hasRemoteIcon -> AsyncImage(
				model = iconUri,
				contentDescription = null,
				contentScale = ContentScale.Fit,
				modifier = Modifier.size(size)
			)

			else -> Image(
				painter = painterResource(fallbackIconRes),
				contentDescription = null,
				contentScale = ContentScale.Fit,
				modifier = Modifier.size(size)
			)
		}
	}
}

@Composable
fun UpdateIcon(update: AppUpdate, size: Dp = 52.dp, modifier: Modifier = Modifier) =
	AppIcon(
		packageName = update.packageName,
		iconUri = update.iconUri,
		size = size,
		modifier = modifier,
		fallbackIconRes = if (update.source.resourceId != 0) update.source.resourceId else R.drawable.ic_empty
	)

@Composable
fun InstalledIcon(app: AppInstalled, size: Dp = 52.dp, modifier: Modifier = Modifier) =
	AppIcon(app.packageName, app.iconUri, size, modifier)

/** 来源角标，例如 GitHub / F-Droid。 */
@Composable
fun SourceBadge(source: Source, modifier: Modifier = Modifier, size: Dp = 16.dp) = Box(
	modifier
		.size(size)
		.clip(RoundedCornerShape(size / 4))
) {
	Image(
		painter = painterResource(source.resourceId),
		contentDescription = source.name,
		contentScale = ContentScale.Fit,
		modifier = Modifier.size(size).align(Alignment.Center)
	)
}

/**
 * 版本号小标签。
 *
 * 必须强制单行 + 省略：部分应用（实测 Google Play 服务 = `26.33.32 (260400-974685114)`）
 * 的版本号极长，若允许换行或自然撑宽，会把它后面的箭头与「新版本」标签整体挤出卡片，
 * 整张卡片的布局随之错乱。调用方配合 `Modifier.weight` 让它按比例分配行宽。
 */
@Composable
fun VersionChip(text: String, modifier: Modifier = Modifier) = UiPill(text = text, modifier = modifier)

/** 供列表项展示兜底名称。 */
fun appLabel(context: Context, packageName: String, fallback: String): String =
	fallback.ifEmpty {
		runCatching {
			context.packageManager
				.getApplicationLabel(context.packageManager.getApplicationInfo(packageName, 0))
				.toString()
		}.getOrDefault(packageName)
	}