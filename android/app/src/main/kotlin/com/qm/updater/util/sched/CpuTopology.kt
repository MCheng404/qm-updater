package com.qm.updater.util.sched

import java.io.File
import kotlin.math.abs

/** 一个同频/同容量 CPU 簇。 */
data class CpuCluster(
	val cores: List<Int>,
	val maxFreqKhz: Long,
	val capacity: Int
)

/** 自动探测到的 CPU 拓扑与调度分层。 */
data class CpuTopology(
	val clusters: List<CpuCluster>,
	val primeCores: IntArray,
	val bigCores: IntArray,
	val midCores: IntArray,
	val littleCores: IntArray,
	val heavyCores: IntArray,
	val lightCores: IntArray,
	val architecture: CpuArchitectureProfile = CpuArchitectureProfile.UNKNOWN
) {
	/** 重型线程池大小：不超过 heavy 核心数，避免在同一条大核上过度竞争。 */
	val heavyWorkerCount: Int
		get() = if (heavyCores.isEmpty()) 2 else heavyCores.size.coerceIn(1, 4)

	/** 轻量线程池大小：不超过 light 核心数；2 核小簇时只用 2 个线程。 */
	val lightWorkerCount: Int
		get() = if (lightCores.isEmpty()) 2 else lightCores.size.coerceIn(1, 4)

	val summary: String
		get() {
			if (clusters.isEmpty()) return "CPU topology unavailable"
			val coreCount = clusters.sumOf { it.cores.size }
			val layout = architecture.layout.ifBlank {
				clusters.asReversed().joinToString("+") { it.cores.size.toString() }
			}
			val freqs = clusters.asReversed().joinToString(" / ") { "%.2fGHz".format(it.maxFreqKhz / 1_000_000.0) }
			val prefix = architecture.headline.takeIf { it.isNotBlank() }?.let { "$it · " }.orEmpty()
			val heavyRole = architecture.heavyRole.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
			val lightRole = architecture.lightRole.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
			return "${prefix}${coreCount} cores · $layout · $freqs · " +
				"heavy ${heavyCores.size}$heavyRole / light ${lightCores.size}$lightRole"
		}

	companion object {
		val EMPTY = CpuTopology(
			clusters = emptyList(),
			primeCores = IntArray(0),
			bigCores = IntArray(0),
			midCores = IntArray(0),
			littleCores = IntArray(0),
			heavyCores = IntArray(0),
			lightCores = IntArray(0)
		)
	}
}

/**
 * CPU 大小核自动识别。
 *
 * 不同 SoC 的簇数量差异很大：中低端是 4+4 双簇，旗舰常见 1+3+4 / 1+5+2 / 1+3+2+2 / 1+2+5+2，
 * 新一代高通 Oryon 是 2+6 双簇，联发科天玑 9300～9600 是 2～3 簇全大核。
 * 这里优先按内核暴露的 topology/cluster_id 分组，但只在分组数为 2～4 且簇内频率/容量一致时采用，
 * 避免部分新内核「每核一个 cluster_id」或「所有核同一个 cluster_id」造成误判；否则按
 * cpuinfo_max_freq + cpu_capacity 的相近程度自动聚类，并把超过 4 个的碎簇合并到最接近的层级。
 * 离线核心（online=0）会被跳过。
 *
 * 分层策略：
 *  - 1 簇（同构）：heavy / light 都使用全部核心；
 *  - 2 簇：heavy = 高频簇（Prime/Big），light = 低频簇（Performance/Little）；
 *  - 3 簇（如 1+3+4 / 1+5+2）：heavy = 超大核 + 大核，light = 小核/能效核；
 *  - 4 簇（如 1+3+2+2 / 1+2+5+2）：heavy = 超大核 + 大核，light = 中核 + 小核。
 */
object CpuTopologyDetector {

	private val CPU_DIR = Regex("cpu\\d+")

	internal data class Core(
		val id: Int,
		val maxFreqKhz: Long,
		val capacity: Int,
		val clusterId: Int?
	)

	fun detect(
		root: File = File("/sys/devices/system/cpu"),
		socModel: String = "",
		socManufacturer: String = ""
	): CpuTopology {
		val cores = readCores(root)
		if (cores.isEmpty()) return CpuTopology.EMPTY
		return classify(cores, socModel, socManufacturer)
	}

	private fun readCores(root: File): List<Core> {
		val dirs = root.listFiles { file -> file.isDirectory && CPU_DIR.matches(file.name) }
			?.sortedBy { it.name.removePrefix("cpu").toIntOrNull() ?: Int.MAX_VALUE }
			?: return emptyList()
		return dirs.mapNotNull { dir ->
			val id = dir.name.removePrefix("cpu").toIntOrNull() ?: return@mapNotNull null
			val onlineFile = File(dir, "online")
			if (onlineFile.isFile) {
				val online = readLong(onlineFile)
				if (online == 0L) return@mapNotNull null
			}
			val maxFreq = firstPositiveLong(
				File(dir, "cpufreq/cpuinfo_max_freq"),
				File(dir, "cpufreq/scaling_max_freq")
			)
			val capacity = firstPositiveLong(
				File(dir, "cpu_capacity"),
				File(dir, "cpu_capacity_orig")
			)?.toInt()
			val clusterId = readLong(File(dir, "topology/cluster_id"))?.toInt()
			val freq = maxFreq ?: 1_000_000L
			val cap = capacity?.takeIf { it > 0 } ?: (freq / 5_000L).toInt().coerceIn(1, 1024)
			Core(id = id, maxFreqKhz = freq, capacity = cap, clusterId = clusterId)
		}
	}

	internal fun classify(
		cores: List<Core>,
		socModel: String = "",
		socManufacturer: String = ""
	): CpuTopology {
		if (cores.isEmpty()) return CpuTopology.EMPTY
		val groups = chooseGroups(cores)
		val clusters = groups
			.map { group ->
				CpuCluster(
					cores = group.map { it.id }.sorted(),
					maxFreqKhz = group.maxOf { it.maxFreqKhz },
					capacity = group.maxOf { it.capacity }
				)
			}
			.sortedBy { clusterScore(it) }
		val architecture = CpuArchitectureCatalog.identify(socModel, socManufacturer, clusters)

		val n = clusters.size
		val allCores = clusters.flatMap { it.cores }.distinct().sorted().toIntArray()
		return when {
			n == 1 -> CpuTopology(
				clusters = clusters,
				primeCores = IntArray(0),
				bigCores = allCores,
				midCores = IntArray(0),
				littleCores = allCores,
				heavyCores = allCores,
				lightCores = allCores,
				architecture = architecture
			)

			n == 2 -> {
				val low = clusters[0].cores.toIntArray()
				val high = clusters[1].cores.toIntArray()
				val modernAllBig = architecture.allBigCore
				CpuTopology(
					clusters = clusters,
					primeCores = if (modernAllBig) high else IntArray(0),
					bigCores = if (modernAllBig) IntArray(0) else high,
					midCores = IntArray(0),
					littleCores = low,
					heavyCores = high,
					lightCores = low,
					architecture = architecture
				)
			}

			n == 3 -> {
				val little = clusters[0].cores.toIntArray()
				val big = clusters[1].cores.toIntArray()
				val prime = clusters[2].cores.toIntArray()
				CpuTopology(
					clusters = clusters,
					primeCores = prime,
					bigCores = big,
					midCores = IntArray(0),
					littleCores = little,
					heavyCores = mergeCores(prime, big),
					lightCores = little,
					architecture = architecture
				)
			}

			else -> {
				val little = clusters.first().cores.toIntArray()
				val prime = clusters.last().cores.toIntArray()
				val big = clusters[n - 2].cores.toIntArray()
				val mid = clusters.subList(1, n - 2).flatMap { it.cores }.toIntArray()
				CpuTopology(
					clusters = clusters,
					primeCores = prime,
					bigCores = big,
					midCores = mid,
					littleCores = little,
					heavyCores = mergeCores(prime, big),
					lightCores = mergeCores(mid, little),
					architecture = architecture
				)
			}
		}
	}

	private fun chooseGroups(cores: List<Core>): List<List<Core>> {
		val clusterGroups = if (cores.all { it.clusterId != null }) {
			cores.groupBy { it.clusterId }.values.toList()
		} else {
			null
		}
		if (clusterGroups != null &&
			clusterGroups.size in 2..4 &&
			clusterGroups.all { isCoherent(it) }
		) {
			return clusterGroups.map { it.toList() }
		}
		return capGroups(clusterByFrequency(cores))
	}

	/** 同一真实簇内的核心频率/容量应基本一致；不一致说明 cluster_id 不可信或上报过粗。 */
	private fun isCoherent(group: List<Core>): Boolean {
		if (group.isEmpty()) return false
		val freqMax = group.maxOf { it.maxFreqKhz }.toDouble()
		val freqMin = group.minOf { it.maxFreqKhz }.toDouble().coerceAtLeast(1.0)
		val capMax = group.maxOf { it.capacity }.toDouble()
		val capMin = group.minOf { it.capacity }.toDouble().coerceAtLeast(1.0)
		return freqMax <= freqMin * 1.35 && capMax <= capMin * 1.35
	}

	private fun clusterByFrequency(cores: List<Core>): List<List<Core>> {
		val sorted = cores.sortedWith(compareBy<Core> { it.capacity }.thenBy { it.maxFreqKhz })
		val groups = mutableListOf<MutableList<Core>>()
		for (core in sorted) {
			val last = groups.lastOrNull()
			if (last != null) {
				val ref = last.first()
				val freqClose = ref.maxFreqKhz <= 0L || core.maxFreqKhz <= 0L ||
					abs(core.maxFreqKhz - ref.maxFreqKhz) <= maxOf(50_000L, ref.maxFreqKhz / 20L)
				val capClose = ref.capacity <= 0 || core.capacity <= 0 ||
					abs(core.capacity - ref.capacity) <= maxOf(8, ref.capacity / 10)
				if (freqClose && capClose) {
					last.add(core)
					continue
				}
			}
			groups.add(mutableListOf(core))
		}
		return groups
	}

	private fun capGroups(raw: List<List<Core>>): List<List<Core>> {
		val groups = raw.map { it.toMutableList() }
			.sortedBy { groupScore(it) }
			.toMutableList()
		while (groups.size > 4) {
			var bestIndex = 0
			var bestDiff = Long.MAX_VALUE
			for (i in 0 until groups.size - 1) {
				val diff = abs(groupScore(groups[i + 1]) - groupScore(groups[i]))
				if (diff < bestDiff) {
					bestDiff = diff
					bestIndex = i
				}
			}
			groups[bestIndex].addAll(groups.removeAt(bestIndex + 1))
			groups.sortBy { groupScore(it) }
		}
		return groups
	}

	private fun groupScore(group: List<Core>): Long =
		group.maxOf { it.maxFreqKhz } + group.maxOf { it.capacity }.toLong() * 512L

	private fun mergeCores(vararg arrays: IntArray): IntArray =
		arrays.flatMap { it.toList() }.distinct().sorted().toIntArray()

	private fun readLong(file: File): Long? = runCatching {
		if (!file.isFile) return null
		file.readText().trim().toLongOrNull()
	}.getOrNull()

	private fun firstPositiveLong(vararg files: File): Long? {
		for (file in files) {
			val value = readLong(file)
			if (value != null && value > 0L) return value
		}
		return null
	}
}

private fun clusterScore(cluster: CpuCluster): Long =
	cluster.maxFreqKhz + cluster.capacity.toLong() * 512L