package com.qm.updater.util.display

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RefreshRateControllerTest {

	private fun mode(id: Int, w: Int, h: Int, hz: Float) =
		RefreshRateController.DisplayMode(id = id, width = w, height = h, refreshRate = hz)

	@Test
	fun emptyModesReturnNull() {
		assertNull(RefreshRateController.pickBestMode(emptyList()))
	}

	@Test
	fun picksHighestRefreshRateAtSameResolution() {
		val modes = listOf(
			mode(1, 1440, 3200, 60f),
			mode(2, 1440, 3200, 120f),
			mode(3, 1080, 2400, 60f)
		)
		val best = RefreshRateController.pickBestMode(modes, currentModeId = 1)
		assertEquals(2, best?.id)
		assertEquals(120f, best?.refreshRate)
	}

	@Test
	fun avoidsDroppingToLowResolutionForSlightlyHigherRefresh() {
		val modes = listOf(
			mode(1, 1440, 3200, 120f),
			mode(2, 720, 1600, 144f)
		)
		val best = RefreshRateController.pickBestMode(modes)
		assertEquals(1, best?.id)
		assertEquals(120f, best?.refreshRate)
	}

	@Test
	fun treatsNearbyFloatingRatesAsSameTierAndPrefersLargerArea() {
		val modes = listOf(
			mode(1, 1080, 2400, 119.9f),
			mode(2, 1440, 3200, 120f),
			mode(3, 1440, 3200, 60f)
		)
		val best = RefreshRateController.pickBestMode(modes)
		assertEquals(2, best?.id)
		assertEquals(120f, best!!.refreshRate, 0.001f)
	}

	@Test
	fun tieBreaksCurrentModeIdWhenAreaAndRefreshEqual() {
		val modes = listOf(
			mode(7, 1440, 3200, 120f),
			mode(9, 1440, 3200, 120f)
		)
		assertEquals(9, RefreshRateController.pickBestMode(modes, currentModeId = 9)?.id)
	}
}