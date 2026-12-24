package com.qm.updater

import android.net.Uri
import org.mockito.Mockito

/**
 * 纯 JVM 单测里的 android.net.Uri 桩是 null（Uri.EMPTY 静态字段未初始化），
 * 用 Mockito 提供一个非空 Uri 实例，仅供构造 AppUpdate 等数据类使用，不调用其方法。
 */
internal val testUri: Uri = Mockito.mock(Uri::class.java)