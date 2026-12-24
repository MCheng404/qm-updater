package com.app.market.data.remote.box7723

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Box7723MobileParseTest {
    @Test
    fun parsesMobileSearchItems() {
        val html = """
            <div class="m-general-interface" id="searchList">
              <div class="m-general-interface__item J_item">
                <div class="l">
                  <a href="/apps/24329" class="pic"><img class="m-img" src="https://image.7723.cn/a.png" alt="王者荣耀"></a>
                  <div class="info">
                    <a href="/apps/24329" class="info-title">王者荣耀</a>
                    <p class="info-down"><span>1.87GB</span></p>
                    <p class="info-words">5V5英雄公平对战手游</p>
                  </div>
                </div>
              </div>
              <div class="m-general-interface__item J_item">
                <div class="l">
                  <a href="/apps/109545" class="pic"><img class="m-img" src="https://image.7723.cn/b.png" alt="王者荣耀皮肤展示器"></a>
                  <div class="info">
                    <a href="/apps/109545" class="info-title">王者荣耀皮肤展示器</a>
                    <p class="info-down"><span>2.31MB</span></p>
                    <p class="info-words">王者全皮肤展示器</p>
                  </div>
                </div>
              </div>
            </div>
        """.trimIndent()
        val page = parseBox7723MobileSearch(html)
        assertEquals(2, page.items.size)
        assertFalse(page.hasMore)
        val first = page.items.first()
        assertEquals(24329L, first.appId)
        assertEquals("com.box7723.app24329", first.packageName)
        assertEquals("王者荣耀", first.displayName)
        assertEquals("https://image.7723.cn/a.png", first.icon)
        assertTrue(first.apkSize > 1_800_000_000L)
        assertEquals("5V5英雄公平对战手游", first.changeLog)
        assertEquals("https://www.7723.cn/apps/24329", first.openLink)
        assertEquals("王者荣耀皮肤展示器", page.items[1].displayName)
    }

    @Test
    fun wafChallengePageReturnsEmpty() {
        val html = "<!doctype html><meta name=\"aliyun_waf_aa\" content=\"x\"><title>挑战</title>"
        assertTrue(parseBox7723MobileSearch(html).items.isEmpty())
    }
}