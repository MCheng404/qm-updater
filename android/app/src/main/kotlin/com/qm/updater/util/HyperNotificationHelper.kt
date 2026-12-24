package com.qm.updater.util

import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import androidx.core.app.NotificationCompat
import com.qm.updater.R
import com.xzakota.hyper.notification.focus.FocusNotification

/**
 * HyperNotification（com.xzakota.hyper.notification:focus-api）集成。
 *
 * HyperOS 2（协议 2）挂载焦点通知 V2 载荷；HyperOS 3 且支持超级岛（协议 3 + island 特性）挂载 V3 载荷。
 * 普通 Android / 协议不支持 / 载荷构建异常时一律返回 null，由调用方继续使用标准通知，保证不回归。
 *
 * 注：HyperOS 对第三方应用的焦点通知/超级岛有白名单限制，未放行时系统会忽略扩展载荷并降级为普通通知。
 */
object HyperNotificationHelper {

    private const val FOCUS_PROTOCOL_KEY = "notification_focus_protocol"
    private const val ISLAND_FEATURE_KEY = "persist.sys.feature.island"
    private const val PROBE_TTL_MS = 60_000L

    private enum class Mode { OS2, OS3 }

    @Volatile
    private var cachedMode: Mode? = null
    @Volatile
    private var cachedAt: Long = 0L

    /** 是否当前系统可挂载焦点通知/超级岛载荷。 */
    fun isSupported(context: Context): Boolean = resolveMode(context) != null

    /**
     * 下载/安装进度通知载荷。percent 为 null 表示总量未知（不展示进度环）。
     */
    fun progressExtras(
        context: Context,
        title: String,
        content: String,
        appName: String,
        percent: Int?,
    ): Bundle? {
        val mode = resolveMode(context) ?: return null
        return runCatching { build(context, mode, title, content, appName, percent) }
            .onFailure { cachedMode = null; cachedAt = 0L }
            .getOrNull()
    }

    /** 若系统支持则把焦点通知/超级岛载荷附加到通知构建器上；任何异常都静默回退普通通知。 */
    fun attachProgress(
        context: Context,
        builder: NotificationCompat.Builder,
        title: String,
        content: String,
        appName: String,
        percent: Int?,
    ) {
        val extras = progressExtras(context, title, content, appName, percent) ?: return
        runCatching { builder.addExtras(extras) }
    }

    private fun resolveMode(context: Context): Mode? {
        val now = SystemClock.elapsedRealtime()
        val cached = cachedMode
        if (cached != null && now - cachedAt < PROBE_TTL_MS) return cached
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1) {
            // focus-api 要求 API 27；低版本即使厂商键存在也不进入库代码。
            cachedMode = null
            cachedAt = now
            return null
        }
        if (Build.MANUFACTURER.lowercase() !in setOf("xiaomi", "redmi", "poco")) {
            // 非小米设备直接判不支持，避免读取厂商私有 Settings 键。
            cachedMode = null
            cachedAt = now
            return null
        }
        val protocol = runCatching {
            Settings.System.getInt(context.contentResolver, FOCUS_PROTOCOL_KEY, 0)
        }.getOrDefault(0)
        val mode = when {
            protocol >= 3 && supportsIsland() -> Mode.OS3
            protocol == 2 -> Mode.OS2
            else -> null
        }
        cachedMode = mode
        cachedAt = now
        return mode
    }

    private fun supportsIsland(): Boolean = runCatching {
        val clazz = Class.forName("android.os.SystemProperties")
        val method = clazz.getDeclaredMethod(
            "getBoolean",
            String::class.java,
            Boolean::class.javaPrimitiveType,
        )
        method.invoke(null, ISLAND_FEATURE_KEY, false) as? Boolean ?: false
    }.getOrDefault(false)

    private fun build(
        context: Context,
        mode: Mode,
        title: String,
        content: String,
        appName: String,
        percent: Int?,
    ): Bundle {
        val icon = Icon.createWithResource(context, R.mipmap.ic_launcher)
        return when (mode) {
            Mode.OS3 -> FocusNotification.buildV3 {
                val logo = createPicture("key_logo", icon)
                islandFirstFloat = false
                enableFloat = false
                updatable = true
                ticker = title
                tickerPic = logo

                island {
                    islandProperty = 1
                    bigIslandArea {
                        imageTextInfoLeft {
                            type = 5
                            picInfo {
                                type = 4
                                pic = logo
                            }
                            textInfo {
                                this.title = appName.ifBlank { content }.ifBlank { title }
                            }
                        }
                        if (percent != null) {
                            progressTextInfo {
                                textInfo {
                                    this.title = percent.coerceIn(0, 100).toString()
                                    this.content = "%"
                                }
                                progressInfo {
                                    isCCW = false
                                    progress = percent.coerceIn(0, 100)
                                }
                            }
                        } else {
                            imageTextInfoRight {
                                type = 2
                                textInfo {
                                    this.title = content.ifBlank { title }
                                }
                            }
                        }
                    }
                    smallIslandArea {
                        picInfo {
                            type = 1
                            pic = logo
                        }
                    }
                }

                chatInfo {
                    this.title = title
                    this.content = content.ifEmpty { " " }
                    picProfile = logo
                    picProfileDark = logo
                }
                if (percent != null) {
                    multiProgressInfo {
                        progress = percent.coerceIn(0, 100)
                    }
                }
            }

            Mode.OS2 -> FocusNotification.buildV2 {
                val logo = createPicture("key_logo", icon)
                enableFloat = false
                updatable = true
                ticker = title
                tickerPic = logo

                chatInfo {
                    this.title = title
                    this.content = content.ifEmpty { " " }
                    picProfile = logo
                    picProfileDark = logo
                }
                if (percent != null) {
                    progressInfo {
                        progress = percent.coerceIn(0, 100)
                    }
                }
                picInfo {
                    type = 1
                    pic = logo
                    picDark = logo
                }
            }
        }
    }
}