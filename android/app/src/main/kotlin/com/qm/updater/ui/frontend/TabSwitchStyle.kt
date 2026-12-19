package com.qm.updater.ui.frontend

/**
 * 主界面（应用 / 更新 / 设置）切换动画风格。
 *
 * 支持通过底栏点击、左右滑动切换界面手势两种入口触发，按方向播放对应转场。
 */
enum class TabSwitchStyle(val id: Int) {
	/** 跟随当前界面风格：Miuix 使用淡入缩放，Liquid Glass 使用横向滑动。 */
	FOLLOW_STYLE(0),

	/** 横向滑动平移：新旧页面整页随手指方向平移，带 iOS 风格弹簧。 */
	SLIDE(1),

	/** 淡入缩放：轻量淡入 + 轻微放大/缩小，无横向位移。 */
	FADE_SCALE(2),

	/** 层叠视差：新页面从侧边滑入并轻微放大，旧页面小幅退让并淡出。 */
	STACK(3);

	companion object {
		fun fromId(id: Int): TabSwitchStyle = entries.firstOrNull { it.id == id } ?: FOLLOW_STYLE
	}
}

object TabSwitchPolicy {
	/** 把 FOLLOW_STYLE 展开为具体风格。 */
	fun resolve(styleId: Int, frontendId: Int): TabSwitchStyle {
		val style = TabSwitchStyle.fromId(styleId)
		if (style != TabSwitchStyle.FOLLOW_STYLE) return style
		return if (UiFrontend.fromId(frontendId).effective() == UiFrontend.LIQUID_GLASS) {
			TabSwitchStyle.SLIDE
		} else {
			TabSwitchStyle.FADE_SCALE
		}
	}
}