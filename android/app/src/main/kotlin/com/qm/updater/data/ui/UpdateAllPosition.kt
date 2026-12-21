package com.qm.updater.data.ui

/** 更新页「一键更新全部应用」按钮的显示位置。 */
object UpdateAllButtonPosition {
	/** 更新列表顶部（默认）：整行醒目卡片，随列表滚动。 */
	const val LIST_TOP = 0
	/** 右下角悬浮胶囊按钮，始终停留在内容之上。 */
	const val FLOATING = 1
	/** 顶栏右侧动作按钮（原位置，带可更新数量角标）。 */
	const val TOP_BAR = 2

	const val DEFAULT = LIST_TOP
	const val MIN = LIST_TOP
	const val MAX = TOP_BAR
}