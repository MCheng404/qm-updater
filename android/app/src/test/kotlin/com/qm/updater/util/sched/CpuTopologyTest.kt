package com.qm.updater.util.sched

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class CpuTopologyTest {

	private fun fakeSysfs(
		cores: List<Triple<Int, Pair<Long, Int>, Int?>>,
		onTempDir: (File) -> Unit = {}
	): File {
		val root = Files.createTempDirectory("qm-cpu-topology").toFile()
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
	fun detectsDualClusterBigLittle() {
		val root = fakeSysfs(
			(0..3).map { Triple(it, 1_800_000L to 400, null) } +
				(4..7).map { Triple(it, 2_800_000L to 900, null) }
		)
		val topology = CpuTopologyDetector.detect(root)
		assertEquals(2, topology.clusters.size)
		assertEquals(4, topology.littleCores.size)
		assertEquals(4, topology.bigCores.size)
		assertArrayEquals(intArrayOf(0, 1, 2, 3), topology.littleCores)
		assertArrayEquals(intArrayOf(4, 5, 6, 7), topology.bigCores)
		assertArrayEquals(intArrayOf(4, 5, 6, 7), topology.heavyCores)
		assertArrayEquals(intArrayOf(0, 1, 2, 3), topology.lightCores)
		assertTrue(topology.summary.contains("8 cores"))
	}

	@Test
	fun detectsPrimePlusBigPlusLittle() {
		// 1+3+4 三簇：超大核 + 大核 -> heavy，小核 -> light
		val root = fakeSysfs(
			(0..3).map { Triple(it, 1_800_000L to 350, null) } +
				(4..6).map { Triple(it, 2_800_000L to 850, null) } +
				listOf(Triple(7, 3_300_000L to 1024, null))
		)
		val topology = CpuTopologyDetector.detect(root)
		assertEquals(3, topology.clusters.size)
		assertArrayEquals(intArrayOf(0, 1, 2, 3), topology.littleCores)
		assertArrayEquals(intArrayOf(4, 5, 6), topology.bigCores)
		assertArrayEquals(intArrayOf(7), topology.primeCores)
		assertArrayEquals(intArrayOf(4, 5, 6, 7), topology.heavyCores)
		assertArrayEquals(intArrayOf(0, 1, 2, 3), topology.lightCores)
	}

	@Test
	fun detectsFourClustersAndUsesMidForLightTasks() {
		val root = fakeSysfs(
			listOf(
				Triple(0, 1_800_000L to 300, null),
				Triple(1, 1_800_000L to 300, null),
				Triple(2, 2_200_000L to 600, null),
				Triple(3, 2_200_000L to 600, null),
				Triple(4, 2_800_000L to 900, null),
				Triple(5, 2_800_000L to 900, null),
				Triple(6, 2_800_000L to 900, null),
				Triple(7, 3_300_000L to 1024, null)
			)
		)
		val topology = CpuTopologyDetector.detect(root)
		assertEquals(4, topology.clusters.size)
		assertArrayEquals(intArrayOf(0, 1), topology.littleCores)
		assertArrayEquals(intArrayOf(2, 3), topology.midCores)
		assertArrayEquals(intArrayOf(4, 5, 6), topology.bigCores)
		assertArrayEquals(intArrayOf(7), topology.primeCores)
		assertArrayEquals(intArrayOf(4, 5, 6, 7), topology.heavyCores)
		assertArrayEquals(intArrayOf(0, 1, 2, 3), topology.lightCores)
	}

	@Test
	fun skipsOfflineCoresAndFallsBackForHomogeneousCpu() {
		val root = fakeSysfs(
			listOf(
				Triple(0, 2_000_000L to 1024, null),
				Triple(1, 2_000_000L to 1024, null),
				Triple(2, 2_000_000L to 1024, null)
			),
			onTempDir = { dir -> File(dir, "cpu2/online").writeText("0") }
		)
		val topology = CpuTopologyDetector.detect(root)
		assertEquals(1, topology.clusters.size)
		assertArrayEquals(intArrayOf(0, 1), topology.heavyCores)
		assertArrayEquals(intArrayOf(0, 1), topology.lightCores)
		assertArrayEquals(intArrayOf(0, 1), topology.littleCores)
		assertArrayEquals(intArrayOf(0, 1), topology.bigCores)
	}

	@Test
	fun prefersClusterIdWhenProvided() {
		val root = fakeSysfs(
			listOf(
				Triple(0, 1_800_000L to 400, 0),
				Triple(1, 1_800_000L to 400, 0),
				Triple(2, 2_600_000L to 800, 1),
				Triple(3, 2_800_000L to 900, 2)
			)
		)
		val topology = CpuTopologyDetector.detect(root)
		assertEquals(3, topology.clusters.size)
		assertArrayEquals(intArrayOf(2, 3), topology.heavyCores)
		assertArrayEquals(intArrayOf(0, 1), topology.lightCores)
	}

	@Test
	fun missingSysfsReturnsEmptyTopology() {
		val missing = File(Files.createTempDirectory("qm-cpu-missing").toFile(), "does-not-exist")
		val topology = CpuTopologyDetector.detect(missing)
		assertEquals(CpuTopology.EMPTY, topology)
		assertTrue(topology.heavyCores.isEmpty())
		assertTrue(topology.lightCores.isEmpty())
	}
}