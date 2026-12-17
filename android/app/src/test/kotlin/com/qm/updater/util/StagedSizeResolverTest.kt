package com.qm.updater.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 覆盖 [StagedSizeResolver]：正常解析、空输出、非法/缺行、shell 与本地长度互兜底、未知记 0。
 */
class StagedSizeResolverTest {

    @Test
    fun `parses per-file sizes in order`() {
        val sizes = StagedSizeResolver.parseStatSizes("1024\n2048", 2)
        assertEquals(1024L, sizes[0])
        assertEquals(2048L, sizes[1])
    }

    @Test
    fun `empty output yields nulls`() {
        val sizes = StagedSizeResolver.parseStatSizes("", 2)
        assertEquals(2, sizes.size)
        assertNull(sizes[0])
        assertNull(sizes[1])
    }

    @Test
    fun `invalid and missing lines yield null`() {
        // 第 1 行非法、第 2 行非负、第 3 行缺行
        val sizes = StagedSizeResolver.parseStatSizes("abc\n-5", 3)
        assertNull(sizes[0])
        assertNull(sizes[1])
        assertNull(sizes[2])
    }

    @Test
    fun `remote size wins over local`() {
        val resolved = StagedSizeResolver.resolve(
            local = listOf(0L, 500L),
            remote = listOf(1024L, null)
        )
        assertEquals(listOf(1024L, 500L), resolved)
    }

    @Test
    fun `zero remote falls back to local positive`() {
        val resolved = StagedSizeResolver.resolve(
            local = listOf(700L),
            remote = listOf(0L)
        )
        assertEquals(700L, resolved[0])
    }

    @Test
    fun `unknown size recorded as zero`() {
        val resolved = StagedSizeResolver.resolve(
            local = listOf(0L),
            remote = listOf(null)
        )
        assertEquals(0L, resolved[0])
    }
}
