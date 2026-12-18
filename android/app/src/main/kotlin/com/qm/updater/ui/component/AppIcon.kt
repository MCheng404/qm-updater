package com.qm.updater.ui.component

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Process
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
import com.qm.updater.BuildConfig
import com.qm.updater.R
import com.qm.updater.data.official.isSyntheticOfficialPackage
import com.qm.updater.data.ui.AppInstalled
import com.qm.updater.data.ui.AppUpdate
import com.qm.updater.data.ui.Source
import com.qm.updater.domain.AppIdentity
import com.qm.updater.ui.frontend.LocalAppearanceConfig
import com.qm.updater.ui.frontend.UiPill
import com.qm.updater.ui.frontend.frontendColors
import com.qm.updater.ui.frontend.squircleShape
import com.qm.updater.util.cachedAppLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * 应用图标仓库：内存 + 磁盘两级缓存。
 *
 * 之前只有内存缓存，且带 `iconUri` 的条目（包括已安装应用生成的
 * `android.resource://pkg/id`）全部绕开本地缓存走 Coil 重新加载：
 *  - 每张卡片滚动进出、每次切换页面都要重新向系统 / 网络取图；
 *  - 卸载 / 重启后内存缓存清空，又要逐张重新解码（MIUI 自适应图标 405×405 解码很重）。
 *
 * 现在：
 *  1. 已安装应用的图标永远优先走 PackageManager（按包名缓存），不再被 `iconUri` 带偏；
 *  2. 本地图标按「包名 + 目标尺寸」落盘成 PNG（filesDir/icon-cache/local），跨进程复用；
 *  3. 远程图标（在线搜索里尚未安装的应用）走 OkHttp 拉取一次，解码缩放到 224px 落盘
 *     （filesDir/icon-cache/remote），之后直接从磁盘 / 内存读取，不再重复请求网络；
 *  4. 应用安装 / 更新 / 卸载时由 [evictInstalledIconCache] 精确清掉对应包名的本地图标，
 *     避免图标换了还显示旧图。
 *
 * 内存部分按字节限流（20MB），主线程只查内存缓存，未命中一律丢到 IO 线程。
 */
private object IconCache : LruCache<String, ImageBitmap>(20 * 1024 * 1024) {

	override fun sizeOf(key: String, value: ImageBitmap): Int = value.width * value.height * 4

	fun localKey(packageName: String, sizePx: Int) = "local:$packageName@$sizePx"
	fun remoteKey(url: String, sizePx: Int) = "remote:$url@$sizePx"

	/** 已确认没有本地安装图标的包名（在线搜索结果），避免每次重新组合都做一次失败的 IPC。 */
	private val missingLocal = ConcurrentHashMap.newKeySet<String>()

	fun isKnownMissingLocal(packageName: String): Boolean = missingLocal.contains(packageName)

	fun peekLocal(packageName: String, sizePx: Int): ImageBitmap? = get(localKey(packageName, sizePx))

	fun peekRemote(url: String, sizePx: Int): ImageBitmap? = get(remoteKey(url, sizePx))

	/** 加载已安装应用图标：内存 -> 磁盘 -> PackageManager（解码后回写磁盘）。 */
	fun load(context: Context, packageName: String, sizePx: Int): ImageBitmap? {
		val cacheKey = localKey(packageName, sizePx)
		get(cacheKey)?.let { return it }
		if (missingLocal.contains(packageName)) return null
		val appContext = context.applicationContext
		val dir = localDir(appContext)
		val file = File(dir, "${sha1(packageName)}-$sizePx.png")
		var bitmap: Bitmap? = if (file.isFile) decodeScaled(file, sizePx) else null
		if (bitmap == null) {
			val drawable = runCatching { appContext.packageManager.getApplicationIcon(packageName) }.getOrNull()
			if (drawable == null) {
				missingLocal.add(packageName)
				return null
			}
			val decoded = runCatching { drawable.toBitmap(width = sizePx, height = sizePx) }.getOrNull()
			if (decoded == null) {
				missingLocal.add(packageName)
				return null
			}
			bitmap = decoded
			writePng(file, decoded)
		}
		val image = bitmap.asImageBitmap()
		put(cacheKey, image)
		return image
	}

	/** 加载远程图标：内存 -> 磁盘 -> OkHttp 下载一次并落盘。 */
	fun loadRemote(context: Context, url: String, sizePx: Int): ImageBitmap? {
		if (url.isBlank()) return null
		val cacheKey = remoteKey(url, sizePx)
		get(cacheKey)?.let { return it }
		val appContext = context.applicationContext
		val dir = remoteDir(appContext)
		val file = File(dir, "${sha1(url)}.png")
		var bitmap: Bitmap? = if (file.isFile) decodeScaled(file, sizePx) else null
		if (bitmap == null) {
			val bytes = fetchRemoteBytes(url) ?: return null
			val decoded = decodeScaled(bytes, REMOTE_ICON_PX) ?: return null
			writePng(file, decoded)
			trimRemoteDir(dir)
			bitmap = if (decoded.width == sizePx && decoded.height == sizePx) {
				decoded
			} else {
				scaleMaxSide(decoded, sizePx) ?: decoded
			}
		}
		val image = bitmap.asImageBitmap()
		put(cacheKey, image)
		return image
	}

	fun evictPackage(context: Context, packageName: String) {
		missingLocal.remove(packageName)
		val keys = snapshot().keys.filter { it.startsWith("local:$packageName@") }
		keys.forEach { remove(it) }
		runCatching {
			val prefix = sha1(packageName) + "-"
			localDir(context.applicationContext).listFiles()
				?.filter { it.name.startsWith(prefix) }
				?.forEach { it.delete() }
		}
	}

	private fun localDir(context: Context): File =
		File(context.filesDir, "$DISK_DIR/local").apply { mkdirs() }

	private fun remoteDir(context: Context): File =
		File(context.filesDir, "$DISK_DIR/remote").apply { mkdirs() }

	private fun writePng(file: File, bitmap: Bitmap) {
		runCatching {
			file.parentFile?.mkdirs()
			val temp = File(file.parentFile, file.name + ".tmp")
			temp.outputStream().buffered().use { out ->
				bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
			}
			if (file.exists()) file.delete()
			if (!temp.renameTo(file)) {
				temp.copyTo(file, overwrite = true)
				temp.delete()
			}
		}
	}

	private fun decodeScaled(file: File, targetPx: Int): Bitmap? {
		val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
		BitmapFactory.decodeFile(file.path, bounds)
		if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
		val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
		var sample = 1
		while (maxSide / (sample * 2) >= targetPx) sample *= 2
		val decoded = BitmapFactory.decodeFile(
			file.path,
			BitmapFactory.Options().apply { inSampleSize = sample }
		) ?: return null
		val decodedMax = maxOf(decoded.width, decoded.height)
		return if (decodedMax <= targetPx) decoded else scaleMaxSide(decoded, targetPx)
	}

	private fun decodeScaled(bytes: ByteArray, targetPx: Int): Bitmap? {
		val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
		BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
		if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
		val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
		var sample = 1
		while (maxSide / (sample * 2) >= targetPx) sample *= 2
		val decoded = BitmapFactory.decodeByteArray(
			bytes, 0, bytes.size,
			BitmapFactory.Options().apply { inSampleSize = sample }
		) ?: return null
		return scaleMaxSide(decoded, targetPx) ?: decoded
	}

	private fun scaleMaxSide(source: Bitmap, targetPx: Int): Bitmap? {
		val maxSide = maxOf(source.width, source.height)
		if (maxSide <= 0) return null
		val scale = targetPx.toFloat() / maxSide
		val width = (source.width * scale).toInt().coerceAtLeast(1)
		val height = (source.height * scale).toInt().coerceAtLeast(1)
		return runCatching { Bitmap.createScaledBitmap(source, width, height, true) }.getOrNull()
	}

	private fun fetchRemoteBytes(url: String): ByteArray? {
		val client = runCatching {
			org.koin.java.KoinJavaComponent.get<OkHttpClient>(OkHttpClient::class.java)
		}.getOrNull() ?: return null
		val request = Request.Builder()
			.url(url)
			.header("User-Agent", AppIdentity.userAgent(BuildConfig.VERSION_NAME))
			.header("Accept", "image/*,*/*;q=0.8")
			.build()
		return runCatching {
			client.newCall(request).execute().use { response ->
				if (!response.isSuccessful) return@use null
				val body = response.body
				if (body.contentLength() > MAX_REMOTE_ICON_BYTES) return@use null
				body.bytes()
			}
		}.getOrNull()?.takeIf { it.isNotEmpty() && it.size <= MAX_REMOTE_ICON_BYTES }
	}

	/** 远程图标目录最多保留 [MAX_REMOTE_FILES] 个文件，超出按最后修改时间淘汰最旧的。 */
	private fun trimRemoteDir(dir: File) {
		val files = dir.listFiles()?.filter { it.name.endsWith(".png") } ?: return
		if (files.size <= MAX_REMOTE_FILES) return
		files.sortedBy { it.lastModified() }
			.take(files.size - MAX_REMOTE_FILES)
			.forEach { runCatching { it.delete() } }
	}

	private fun sha1(input: String): String =
		MessageDigest.getInstance("SHA-1")
			.digest(input.toByteArray())
			.joinToString("") { "%02x".format(it) }

	private const val DISK_DIR = "icon-cache"
	private const val REMOTE_ICON_PX = 224
	private const val MAX_REMOTE_ICON_BYTES = 4L * 1024 * 1024
	private const val MAX_REMOTE_FILES = 300

	/** 清除某个应用的本地图标缓存（安装 / 更新 / 卸载后调用）。 */
	fun evictInstalled(context: Context, packageName: String) = evictPackage(context, packageName)
}

/** 供 Application 的包变化广播调用：应用图标变了，清掉对应本地缓存。 */
fun evictInstalledIconCache(context: Context, packageName: String) {
	if (packageName.isNotBlank()) IconCache.evictPackage(context, packageName)
}

/**
 * 后台预取应用图标（顺序解码，降低滚动时首次加载的解码/GC 尖峰）。
 * 应在 IO 线程调用；已在缓存中的图标会直接跳过。
 */
fun prefetchAppIcons(context: Context, packageNames: List<String>, sizePx: Int) {
	val appContext = context.applicationContext
	val tid = Process.myTid()
	val previousPriority = Process.getThreadPriority(tid)
	// 预取属于后台工作：降低线程优先级，避免与列表滚动争抢 CPU 造成首屏滑动掉帧
	Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
	try {
		packageNames.forEach { packageName ->
			if (isSyntheticOfficialPackage(packageName)) return@forEach
			runCatching { IconCache.load(appContext, packageName, sizePx) }
		}
	} finally {
		Process.setThreadPriority(previousPriority)
	}
}

/**
 * 应用图标。
 * 已安装应用读本地 Drawable（内存 + 磁盘缓存）；未安装的在线条目使用远程 iconUri 时
 * 只下载一次并落盘缓存。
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
	val url = iconUri.toString()
	val hasRemoteIcon = url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)
	// 官网占位包名（official.<host>）不是真实安装包，跳过 PackageManager 查询直接用来源兜底图标
	val synthetic = isSyntheticOfficialPackage(packageName)
	val localCandidate = !synthetic && !IconCache.isKnownMissingLocal(packageName)

	val bitmap by produceState<ImageBitmap?>(
		initialValue = when {
			localCandidate -> IconCache.peekLocal(packageName, sizePx)
			hasRemoteIcon -> IconCache.peekRemote(url, sizePx)
			else -> null
		},
		key1 = packageName,
		key2 = sizePx,
		key3 = url
	) {
		if (value == null) {
			value = withContext(Dispatchers.IO) {
				var loaded: ImageBitmap? = null
				if (localCandidate) loaded = IconCache.load(context, packageName, sizePx)
				if (loaded == null && hasRemoteIcon) loaded = IconCache.loadRemote(context, url, sizePx)
				loaded
			}
		}
	}

	Box(
		modifier
			.size(size)
			.clip(shape)
			.background(frontendColors().cardContainer)
	) {
		val image = bitmap
		if (image != null) {
			Image(
				bitmap = image,
				contentDescription = null,
				contentScale = ContentScale.Fit,
				modifier = Modifier.size(size)
			)
		} else {
			Image(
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

/** 供列表项展示兜底名称；优先读内存缓存，避免在组合阶段触发 PackageManager IPC。 */
fun appLabel(context: Context, packageName: String, fallback: String): String =
	fallback.ifEmpty { cachedAppLabel(packageName) ?: packageName }