package com.qm.updater.util.sched

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class CpuArchitectureTest {

	private fun fakeSysfs(
		cores: List<Triple<Int, Pair<Long, Int>, Int?>>,
		onTempDir: (File) -> Unit = {}
	): File {
		val root = Files.createTempDirectory("qm-cpu-arch").toFile()
		cores.forEach { (id, freqCap, clusterId) ->
			val dir = File(root, "cpu$id")
			File(dir, "cpufreq").mkdirs()
			File(dir, "cpufreq/cpuinfo_max_freq").writeText(freqCap.first.toString())
			File(dir, "cpu_capacity").writeText(freqCap.second.toString())
			clusterId?.let {
				File(dir, "topology").mkdirs()
				File(dir, "topology/cluster_id").writeText(it.toString())
			}
		}
		onTempDir(root)
		return root
	}

	@Test
	fun detectsSnapdragon8EliteOryonTwoCluster() {
		// 真机 SM8750：6 × Oryon Performance 3.53GHz + 2 × Oryon Prime 4.32GHz
		val root = fakeSysfs(
			(0..5).map { Triple(it, 3_528_000L to 792, 0) } +
				(6..7).map { Triple(it, 4_320_000L to 1024, 1) }
		)
		val topology = CpuTopologyDetector.detect(root, socModel = "SM8750", socManufacturer = "QTI")
		assertEquals(2, topology.clusters.size)
		assertArrayEquals(intArrayOf(6, 7), topology.primeCores)
		assertArrayEquals(intArrayOf(), topology.bigCores)
		assertArrayEquals(intArrayOf(6, 7), topology.heavyCores)
		assertArrayEquals(intArrayOf(0, 1, 2, 3, 4, 5), topology.lightCores)
		assertEquals("Snapdragon 8 Elite", topology.architecture.displayName)
		assertEquals("Oryon 2+6", topology.architecture.family)
		assertEquals("2+6", topology.architecture.layout)
		assertEquals("Prime", topology.architecture.heavyRole)
		assertEquals("Performance", topology.architecture.lightRole)
		assertTrue(topology.architecture.allBigCore)
		assertEquals(2, topology.heavyWorkerCount)
		assertEquals(4, topology.lightWorkerCount)
		assertTrue(topology.summary.contains("SM8750"))
		assertTrue(topology.summary.contains("Oryon 2+6"))
		assertTrue(topology.summary.contains("heavy 2 (Prime)"))
		assertTrue(topology.summary.contains("light 6 (Performance)"))
	}

	@Test
	fun detectsSnapdragon8EliteGen5() {
		val root = fakeSysfs(
			(0..5).map { Triple(it, 3_620_000L to 820, 0) } +
				(6..7).map { Triple(it, 4_600_000L to 1024, 1) }
		)
		val topology = CpuTopologyDetector.detect(root, socModel = "SM8850", socManufacturer = "QTI")
		assertEquals("Snapdragon 8 Elite Gen 5", topology.architecture.displayName)
		assertEquals("Oryon 2+6", topology.architecture.family)
		assertArrayEquals(intArrayOf(6, 7), topology.heavyCores)
		assertEquals(6, topology.lightCores.size)
	}

	@Test
	fun detectsDimensity9500AllBigCore() {
		// 天玑 9500：1 × C1 Ultra 4.21GHz + 3 × C1 Premium 3.5GHz + 4 × C1 Pro 2.7GHz
		val root = fakeSysfs(
			(0..3).map { Triple(it, 2_700_000L to 600, 0) } +
				(4..6).map { Triple(it, 3_500_000L to 850, 1) } +
				listOf(Triple(7, 4_210_000L to 1024, 2))
		)
		val topology = CpuTopologyDetector.detect(root, socModel = "MT6997", socManufacturer = "MediaTek")
		assertEquals(3, topology.clusters.size)
		assertArrayEquals(intArrayOf(4, 5, 6, 7), topology.heavyCores)
		assertArrayEquals(intArrayOf(0, 1, 2, 3), topology.lightCores)
		assertEquals("Dimensity All-Big-Core", topology.architecture.displayName)
		assertEquals("All-Big-Core 1+3+4", topology.architecture.family)
		assertEquals("Prime + Performance", topology.architecture.heavyRole)
		assertEquals("Efficiency", topology.architecture.lightRole)
		assertTrue(topology.architecture.allBigCore)
		assertEquals(4, topology.heavyWorkerCount)
		assertEquals(4, topology.lightWorkerCount)
		assertTrue(topology.summary.contains("All-Big-Core 1+3+4"))
	}

	@Test
	fun detectsDimensity9600Pro2Plus3Plus3() {
		val root = fakeSysfs(
			(0..2).map { Triple(it, 2_900_000L to 650, 0) } +
				(3..5).map { Triple(it, 3_800_000L to 880, 1) } +
				(6..7).map { Triple(it, 4_550_000L to 1024, 2) }
		)
		val topology = CpuTopologyDetector.detect(root, socModel = "MT6999", socManufacturer = "MediaTek")
		assertEquals("2+3+3", topology.architecture.layout)
		assertTrue(topology.architecture.allBigCore)
		assertEquals(5, topology.heavyCores.size)
		assertEquals(3, topology.lightCores.size)
		assertEquals(4, topology.heavyWorkerCount)
		assertEquals(3, topology.lightWorkerCount)
	}

	@Test
	fun detectsTensorG5TriClusterWithLittleCores() {
		// Tensor G5：1 + 5 + 2，底部仍是 A520 小核，不应误判为全大核
		val root = fakeSysfs(
			(0..1).map { Triple(it, 2_250_000L to 400, 0) } +
				(2..6).map { Triple(it, 3_050_000L to 800, 1) } +
				listOf(Triple(7, 3_780_000L to 1024, 2))
		)
		val topology = CpuTopologyDetector.detect(root, socModel = "Tensor G5", socManufacturer = "Google")
		assertEquals("Google Tensor", topology.architecture.displayName)
		assertEquals("1+5+2", topology.architecture.layout)
		assertFalse(topology.architecture.allBigCore)
		assertEquals("Prime + Big", topology.architecture.heavyRole)
		assertEquals("Little", topology.architecture.lightRole)
		assertEquals(6, topology.heavyCores.size)
		assertEquals(2, topology.lightCores.size)
		assertEquals(4, topology.heavyWorkerCount)
		assertEquals(2, topology.lightWorkerCount)
	}

	@Test
	fun fragmentedClusterIdsFallBackToFrequencyGrouping() {
		// 部分新内核给每个核心独立 cluster_id；不能因此把 2+6 拆成 8 个簇
		val root = fakeSysfs(
			(0..5).map { Triple(it, 3_528_000L to 792, it) } +
				(6..7).map { Triple(it, 4_320_000L to 1024, it) }
		)
		val topology = CpuTopologyDetector.detect(root, socModel = "SM8750", socManufacturer = "QTI")
		assertEquals(2, topology.clusters.size)
		assertArrayEquals(intArrayOf(6, 7), topology.heavyCores)
		assertArrayEquals(intArrayOf(0, 1, 2, 3, 4, 5), topology.lightCores)
		assertEquals("Oryon 2+6", topology.architecture.family)
	}

	@Test
	fun sharedOrIncoherentClusterIdFallsBackToFrequencyGrouping() {
		// 所有核心报同一个 cluster_id，但频率明显不同：交给频率聚类
		val root = fakeSysfs(
			(0..3).map { Triple(it, 1_800_000L to 350, 0) } +
				(4..7).map { Triple(it, 2_800_000L to 900, 0) }
		)
		val topology = CpuTopologyDetector.detect(root)
		assertEquals(2, topology.clusters.size)
		assertArrayEquals(intArrayOf(4, 5, 6, 7), topology.heavyCores)
		assertArrayEquals(intArrayOf(0, 1, 2, 3), topology.lightCores)
		assertEquals("Big", topology.architecture.heavyRole)
		assertEquals("Little", topology.architecture.lightRole)
	}
}