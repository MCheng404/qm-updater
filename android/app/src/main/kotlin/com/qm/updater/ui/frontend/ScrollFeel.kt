package com.qm.updater.ui.frontend

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.OverscrollFactory
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sqrt

/**
 * 全局滚动风格：
 *  - [CLASSIC]：使用系统平台回弹效果（Android 12+ 拉伸，旧版本微光）；
 *  - [IOS]：默认。边缘橡皮筋阻尼 + 弹簧回弹，接近 iOS UIScrollView 的手感；
 *  - [CUSTOM]：在 iOS 物理模型上开放阻尼、最大回弹幅度、回弹速度与惯性回弹力度。
 */
enum class ScrollStyle(val id: Int) {
	CLASSIC(0),
	IOS(1),
	CUSTOM(2);

	companion object {
		fun fromId(id: Int): ScrollStyle = entries.firstOrNull { it.id == id } ?: IOS
	}
}

/** 自定义弹性滚动的物理参数。 */
@Immutable
data class BounceOverscrollConfig(
	/** 手指拖动 1px 时边缘内容移动的比例（0.2..0.9），越大越“跟手”。 */
	val resistance: Float = 0.56f,
	/** 最多可拉出视口尺寸的比例（0.08..0.40）。 */
	val maxOverscrollFraction: Float = 0.22f,
	/** 回弹弹簧刚度（180..900），越大回弹越快。 */
	val springStiffness: Float = 420f,
	/** 回弹弹簧阻尼比，0.9 带一点自然的轻微过冲。 */
	val springDampingRatio: Float = 0.90f,
	/** 惯性甩到边缘后，把剩余速度转成回弹冲量的比例。 */
	val flingBounceFactor: Float = 0.06f,
	/** 惯性回弹初始速度上限（px/s），避免超快滑动时看起来“弹飞”。 */
	val flingBounceMaxVelocity: Float = 2400f
) {
	companion object {
		/** iOS 预设：与设置里的自定义默认值一致。 */
		val IosPreset = BounceOverscrollConfig()
	}
}

object ScrollFeel {
	fun configFor(
		style: ScrollStyle,
		resistancePercent: Int,
		maxFractionPercent: Int,
		stiffness: Int,
		flingBouncePercent: Int
	): BounceOverscrollConfig {
		if (style == ScrollStyle.IOS) return BounceOverscrollConfig.IosPreset
		return BounceOverscrollConfig(
			resistance = resistancePercent.coerceIn(
				AppearanceLimits.SCROLL_RESISTANCE_MIN,
				AppearanceLimits.SCROLL_RESISTANCE_MAX
			) / 100f,
			maxOverscrollFraction = maxFractionPercent.coerceIn(
				AppearanceLimits.SCROLL_MAX_FRACTION_MIN,
				AppearanceLimits.SCROLL_MAX_FRACTION_MAX
			) / 100f,
			springStiffness = stiffness.coerceIn(
				AppearanceLimits.SCROLL_STIFFNESS_MIN,
				AppearanceLimits.SCROLL_STIFFNESS_MAX
			).toFloat(),
			flingBounceFactor = flingBouncePercent.coerceIn(
				AppearanceLimits.SCROLL_FLING_BOUNCE_MIN,
				AppearanceLimits.SCROLL_FLING_BOUNCE_MAX
			) / 100f
		)
	}
}

/** 纯数学部分独立出来，便于单元测试与高刷新率下的子步积分。 */
object BounceMath {
	/**
	 * 把越界拖动增量应用到当前回弹偏移量。
	 *
	 * 只在同一方向继续拉动；越接近最大回弹幅度，阻尼越强（压力平方衰减），
	 * 形成 iOS 那种“越拉越难拉、但永远不会卡死”的橡皮筋手感。
	 */
	fun applyBounceDelta(
		current: Float,
		delta: Float,
		viewport: Float,
		resistance: Float,
		maxFraction: Float
	): Float {
		if (viewport <= 0f || delta == 0f) return current
		val max = viewport * maxFraction.coerceAtLeast(0f)
		if (max <= 0f) return 0f
		val pressure = (1f - (abs(current) / max).coerceIn(0f, 0.985f))
		val eased = pressure * pressure
		val next = current + delta * resistance.coerceIn(0.02f, 1f) * eased
		return next.coerceIn(-max, max)
	}

	/** 一帧弹簧回弹积分（半隐式欧拉），返回新的 (位置, 速度)。 */
	fun springStep(
		position: Offset,
		velocity: Offset,
		stiffness: Float,
		dampingRatio: Float,
		dt: Float
	): Pair<Offset, Offset> {
		val k = stiffness.coerceAtLeast(1f)
		val c = 2f * dampingRatio.coerceAtLeast(0f) * sqrt(k)
		val step = dt.coerceIn(0f, 0.05f)
		val newVelocity = Offset(
			velocity.x + (-k * position.x - c * velocity.x) * step,
			velocity.y + (-k * position.y - c * velocity.y) * step
		)
		val newPosition = Offset(
			position.x + newVelocity.x * step,
			position.y + newVelocity.y * step
		)
		return newPosition to newVelocity
	}
}

/** 可复用的自定义 OverscrollFactory：以配置作为相等性，配置不变时不会重建列表的滚动效果。 */
@OptIn(ExperimentalFoundationApi::class)
class IosBounceOverscrollFactory(
	private val config: BounceOverscrollConfig,
	private val scope: CoroutineScope
) : OverscrollFactory {
	override fun createOverscrollEffect(): OverscrollEffect = IosBounceOverscrollEffect(config, scope)

	override fun equals(other: Any?): Boolean =
		other is IosBounceOverscrollFactory && other.config == config

	override fun hashCode(): Int = config.hashCode()
}

/**
 * 基于视口平移的自定义弹性回弹。
 *
 * 实现 [OverscrollEffect] 的装饰器契约：
 *  - [applyToScroll] 必须且只调用一次 [performScroll]；
 *  - 用户手势产生的越界增量由本效果消费并转换成边缘位移；
 *  - [applyToFling] 把甩动剩余速度转换成回弹冲量，并在手势结束后用弹簧把内容拉回；
 *  - [node] 以 `Modifier.overscroll` 的方式绘制在列表内容外层，只做平移 + 裁剪。
 */
@OptIn(ExperimentalFoundationApi::class)
@Stable
class IosBounceOverscrollEffect(
	private val config: BounceOverscrollConfig,
	private val scope: CoroutineScope
) : OverscrollEffect {

	private var containerSize = Size.Zero
	private var offsetState = mutableStateOf(Offset.Zero, neverEqualPolicy())
	private var releaseJob: Job? = null

	val currentOffset: Offset
		get() = offsetState.value

	override val isInProgress: Boolean
		get() = offsetState.value != Offset.Zero

	override val node: DelegatableNode = BounceOverscrollNode(this)

	override fun applyToScroll(
		delta: Offset,
		source: NestedScrollSource,
		performScroll: (Offset) -> Offset
	): Offset {
		if (containerSize.isEmpty()) return performScroll(delta)
		// 用户再次按下拖动时，抓住正在回弹中的内容，而不是让回弹继续跑。
		releaseJob?.cancel()

		var current = offsetState.value
		var remaining = delta
		var consumedBefore = Offset.Zero

		// 反向拖动时先 1:1 把拉出的边缘“放回去”，再把剩余增量交还给列表滚动。
		if (current.x != 0f && remaining.x != 0f && sign(remaining.x) != sign(current.x)) {
			val applied = if (current.x > 0f) {
				remaining.x.coerceAtLeast(-current.x)
			} else {
				remaining.x.coerceAtMost(-current.x)
			}
			current = current.copy(x = current.x + applied)
			remaining = remaining.copy(x = remaining.x - applied)
			consumedBefore = consumedBefore.copy(x = applied)
		}
		if (current.y != 0f && remaining.y != 0f && sign(remaining.y) != sign(current.y)) {
			val applied = if (current.y > 0f) {
				remaining.y.coerceAtLeast(-current.y)
			} else {
				remaining.y.coerceAtMost(-current.y)
			}
			current = current.copy(y = current.y + applied)
			remaining = remaining.copy(y = remaining.y - applied)
			consumedBefore = consumedBefore.copy(y = applied)
		}
		if (consumedBefore != Offset.Zero) offsetState.value = current

		val consumedByScroll = performScroll(remaining)
		val left = remaining - consumedByScroll
		var consumedByBounce = Offset.Zero

		if (source == NestedScrollSource.UserInput && (abs(left.x) > 0.5f || abs(left.y) > 0.5f)) {
			val maxX = containerSize.width * config.maxOverscrollFraction
			val maxY = containerSize.height * config.maxOverscrollFraction
			val next = Offset(
				if (abs(left.x) > 0.5f && maxX > 0f) {
					BounceMath.applyBounceDelta(
						current.x, left.x, containerSize.width,
						config.resistance, config.maxOverscrollFraction
					)
				} else {
					current.x
				},
				if (abs(left.y) > 0.5f && maxY > 0f) {
					BounceMath.applyBounceDelta(
						current.y, left.y, containerSize.height,
						config.resistance, config.maxOverscrollFraction
					)
				} else {
					current.y
				}
			)
			if (next != current) {
				offsetState.value = next
				consumedByBounce = left
			}
		}
		return consumedBefore + consumedByScroll + consumedByBounce
	}

	override suspend fun applyToFling(
		velocity: Velocity,
		performFling: suspend (Velocity) -> Velocity
	) {
		if (containerSize.isEmpty()) {
			performFling(velocity)
			return
		}
		releaseJob?.cancel()

		val beforeFling = offsetState.value
		// 手指朝内容方向甩动时，先把边缘弹回，让滚动尽早接管，避免内容“悬在半空”滑走。
		val movingBack =
			(beforeFling.x > 0.5f && velocity.x < 0f) || (beforeFling.x < -0.5f && velocity.x > 0f) ||
				(beforeFling.y > 0.5f && velocity.y < 0f) || (beforeFling.y < -0.5f && velocity.y > 0f)
		if (movingBack) launchRelease(Offset.Zero)

		val consumed = performFling(velocity)
		val leftover = velocity - consumed
		val kick = Offset(
			(leftover.x * config.flingBounceFactor).coerceIn(
				-config.flingBounceMaxVelocity,
				config.flingBounceMaxVelocity
			),
			(leftover.y * config.flingBounceFactor).coerceIn(
				-config.flingBounceMaxVelocity,
				config.flingBounceMaxVelocity
			)
		)
		if (kick != Offset.Zero || offsetState.value != Offset.Zero) {
			launchRelease(kick)
		}
	}

	internal fun updateContainerSize(size: Size) {
		if (size == containerSize) return
		val hadOffset = offsetState.value != Offset.Zero
		containerSize = size
		if (hadOffset && !size.isEmpty()) {
			val maxX = size.width * config.maxOverscrollFraction
			val maxY = size.height * config.maxOverscrollFraction
			val current = offsetState.value
			offsetState.value = Offset(
				current.x.coerceIn(-maxX, maxX),
				current.y.coerceIn(-maxY, maxY)
			)
			if (offsetState.value != Offset.Zero) launchRelease(Offset.Zero)
		}
	}

	/** 用弹簧把内容拉回 0；[initialVelocity] 是惯性甩到边缘后附加的回弹冲量（px/s）。 */
	private fun launchRelease(initialVelocity: Offset) {
		releaseJob?.cancel()
		if (offsetState.value == Offset.Zero && initialVelocity == Offset.Zero) return
		releaseJob = scope.launch {
			var position = offsetState.value
			var velocity = initialVelocity
			var lastFrame = withFrameNanos { it }
			while (isActive) {
				val now = withFrameNanos { it }
				var remaining = ((now - lastFrame) / 1_000_000_000f).coerceIn(0.0005f, 0.033f)
				lastFrame = now
				// 120/144Hz 下 dt 很小；掉帧时拆成 <= 1/240s 的子步，保证半隐式积分稳定。
				while (remaining > 0f) {
					val step = min(remaining, 1f / 240f)
					val next = BounceMath.springStep(
						position, velocity,
						config.springStiffness, config.springDampingRatio, step
					)
					position = next.first
					velocity = next.second
					remaining -= step
				}
				val maxX = containerSize.width * config.maxOverscrollFraction
				val maxY = containerSize.height * config.maxOverscrollFraction
				if (maxX > 0f || maxY > 0f) {
					position = Offset(
						if (maxX > 0f) position.x.coerceIn(-maxX, maxX) else 0f,
						if (maxY > 0f) position.y.coerceIn(-maxY, maxY) else 0f
					)
				}
				val settled = abs(position.x) < 0.25f && abs(position.y) < 0.25f &&
					abs(velocity.x) < 4f && abs(velocity.y) < 4f
				if (settled) {
					offsetState.value = Offset.Zero
					break
				}
				offsetState.value = position
			}
		}
	}

	/**
	 * 将内容按回弹偏移量平移并裁剪在视口内：向下拉时顶部露出背景，向上推时底部露出背景。
	 * 只在真正发生回弹时读取 offsetState，静止状态下不引入额外重绘。
	 */
	private class BounceOverscrollNode(
		private val effect: IosBounceOverscrollEffect
	) : Modifier.Node(), DrawModifierNode {
		override fun ContentDrawScope.draw() {
			effect.updateContainerSize(size)
			val offset = effect.currentOffset
			if (offset == Offset.Zero) {
				drawContent()
			} else {
				clipRect(0f, 0f, size.width, size.height) {
					translate(left = offset.x, top = offset.y) {
						this@draw.drawContent()
					}
				}
			}
		}
	}
}