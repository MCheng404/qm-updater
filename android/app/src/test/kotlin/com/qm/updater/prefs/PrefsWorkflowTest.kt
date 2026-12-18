package com.qm.updater.prefs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrefsWorkflowTest {

    private class MemoryStorage : PreferenceStorage {
        val values: MutableMap<String, Any?> = mutableMapOf()
        override fun read(key: String): Any? = values[key]
        override fun write(key: String, value: Any?) {
            if (value == null) values.remove(key) else values[key] = value
        }
    }

    @Test
    fun `github channel and apkmirror defaults are on`() {
        val prefs = Prefs(MemoryStorage())
        assertTrue(prefs.githubUseReleases.get())
        assertTrue(prefs.githubUseWorkflows.get())
        assertEquals(0, prefs.apkMirrorMode.get())
    }

    @Test
    fun `records workflow artifacts per package without duplicates`() {
        val prefs = Prefs(MemoryStorage())
        assertFalse(prefs.isGithubWorkflowArtifactInstalled("com.example.app", 123L))

        prefs.markGithubWorkflowArtifactInstalled("com.example.app", 123L)
        assertTrue(prefs.isGithubWorkflowArtifactInstalled("com.example.app", 123L))
        assertFalse(prefs.isGithubWorkflowArtifactInstalled("com.other.app", 123L))
        assertFalse(prefs.isGithubWorkflowArtifactInstalled("com.example.app", 124L))

        // 重复记录同一产物不产生重复行
        prefs.markGithubWorkflowArtifactInstalled("com.example.app", 123L)
        assertEquals(1, prefs.githubWorkflowInstalled.get().lines().size)

        prefs.markGithubWorkflowArtifactInstalled("com.example.app", 124L)
        assertTrue(prefs.isGithubWorkflowArtifactInstalled("com.example.app", 124L))
        assertEquals(2, prefs.githubWorkflowInstalled.get().lines().size)
    }
}