package com.qm.updater.util.play

import com.aurora.gplayapi.model.Restriction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

class PlayPolicyTest {

	@Test
	fun regionLocaleFollowsSystemWhenAuto() {
		val system = Locale.forLanguageTag("zh-CN")
		assertEquals(system, PlayRegions.localeFor(system, ""))
		assertEquals(system, PlayRegions.localeFor(system, "invalid"))
	}

	@Test
	fun regionLocaleOverridesCountryOnly() {
		val system = Locale.forLanguageTag("zh-CN")
		val us = PlayRegions.localeFor(system, "us")
		assertEquals("zh", us.language)
		assertEquals("US", us.country)
	}

	@Test
	fun normalizeSupportsCaseAndRejectsUnknown() {
		assertEquals("JP", PlayRegions.normalize("jp"))
		assertEquals("CN", PlayRegions.normalize(" CN "))
		assertEquals("", PlayRegions.normalize("XX"))
		assertEquals("", PlayRegions.normalize(null))
	}

	@Test
	fun blocksAppsUnavailableInCurrentRegion() {
		assertEquals(
			PlayBlockReason.REGION,
			PlayPolicy.blockReason(Restriction.UNAVAILABLE_COUNTRY, inPlayStore = true)
		)
		assertEquals(
			PlayBlockReason.REGION,
			PlayPolicy.blockReason(Restriction.UNAVAILABLE_COUNTRY_OR_CARRIER, inPlayStore = true)
		)
		assertEquals(
			PlayBlockReason.NOT_IN_STORE,
			PlayPolicy.blockReason(Restriction.AVAILABLE, inPlayStore = false)
		)
	}

	@Test
	fun allowsAvailableOrUnknownRestriction() {
		assertNull(PlayPolicy.blockReason(Restriction.AVAILABLE, inPlayStore = true))
		assertNull(PlayPolicy.blockReason(Restriction.GENERIC, inPlayStore = true))
		assertNull(PlayPolicy.blockReason(Restriction.UNAVAILABLE_DEVICE_HARDWARE, inPlayStore = true))
	}

	@Test
	fun blocksRemovedAndBannedApps() {
		assertEquals(
			PlayBlockReason.REMOVED,
			PlayPolicy.blockReason(Restriction.UNAVAILABLE_REMOVED, inPlayStore = true)
		)
		assertEquals(
			PlayBlockReason.REMOVED,
			PlayPolicy.blockReason(Restriction.UNAVAILABLE_DISCONTINUED, inPlayStore = true)
		)
		assertEquals(
			PlayBlockReason.BANNED,
			PlayPolicy.blockReason(Restriction.UNAVAILABLE_BANNED, inPlayStore = true)
		)
	}

	@Test
	fun regionBlockMessageMentionsRegionAndAvailableCountries() {
		val message = PlayPolicy.blockMessage(
			displayName = "Test App",
			packageName = "com.example.test",
			reason = PlayBlockReason.REGION,
			region = "CN",
			availableCountries = "可用地区：United States"
		)
		val compact = message.replace("\n", " ")
		assertEquals(true, compact.contains("CN"))
		assertEquals(true, compact.contains("可用地区"))
	}
}