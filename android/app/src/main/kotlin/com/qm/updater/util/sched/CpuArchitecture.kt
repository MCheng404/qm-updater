package com.qm.updater.util.sched

/**
 * 现代移动 SoC 的 CPU 架构档案。
 *
 * 新一代旗舰 SoC 的核心命名与拓扑已经不再只是「大核 + 小核」：
 *  - 高通 Oryon 双簇（骁龙 8 Elite / 8 Elite Gen 5 / 8 Gen 5 / 8 Elite Gen 6）是 2 Prime + 6 Performance；
 *  - 联发科天玑 9300 / 9400 / 9500 / 9600 系列是「全大核」，没有传统 A5xx 小核；
 *  - 骁龙 8 Gen 3 / 8s Gen 4、Exynos 2500 / 2600、Tensor G4 / G5、麒麟 9020 / 9030
 *    则是 3～4 簇 DynamIQ（如 1+3+4、1+5+2、1+3+2+2、1+2+5+2）。
 *
 * 这里把 sysfs 拓扑 + Build.SOC_MODEL 映射成统一的调度角色说明，
 * 供线程池绑定与开发者信息展示使用。
 */
data class CpuArchitectureProfile(
	val socModel: String,
	val displayName: String,
	val family: String,
	val layout: String,
	val heavyRole: String,
	val lightRole: String,
	val allBigCore: Boolean = false
) {
	val headline: String
		get() {
			val base = listOf(socModel, displayName)
				.map { it.trim() }
				.filter { it.isNotEmpty() }
				.distinctBy { it.lowercase() }
				.joinToString(" · ")
			val familyText = family.trim().takeIf {
				it.isNotEmpty() &&
					!it.equals(displayName, true) &&
					!it.equals(socModel, true)
			}
			return when {
				base.isEmpty() -> familyText.orEmpty()
				familyText == null -> base
				base.contains(familyText, ignoreCase = true) -> base
				else -> "$base · $familyText"
			}
		}

	companion object {
		val UNKNOWN = CpuArchitectureProfile(
			socModel = "",
			displayName = "",
			family = "",
			layout = "",
			heavyRole = "Heavy",
			lightRole = "Light"
		)
	}
}

object CpuArchitectureCatalog {

	fun identify(
		socModel: String,
		socManufacturer: String,
		clusters: List<CpuCluster>
	): CpuArchitectureProfile {
		if (clusters.isEmpty()) return CpuArchitectureProfile.UNKNOWN
		val ordered = clusters.sortedBy { clusterScore(it) }
		val model = sanitizeSocModel(socModel)
		val upper = model.uppercase()
		val vendor = socManufacturer.trim().uppercase()
		val layout = layoutOf(ordered)
		val allBig = isAllBigCore(ordered)
		val isQualcomm = vendor.contains("QUALCOMM") || vendor == "QTI" || upper.startsWith("SM")
		val oryonLike = upper.contains("ORYON") || isOryonModel(upper) || (isQualcomm && isOryonLike(ordered))

		// 高通 Oryon 新双簇（骁龙 8 Elite 系列 / 8 Gen 5 / 8 Elite Gen 6）
		if (oryonLike && (ordered.size == 2 || upper.contains("ORYON"))) {
			val displayName = qualcommMarketingName(upper) ?: "Qualcomm Snapdragon Oryon"
			return CpuArchitectureProfile(
				socModel = model,
				displayName = displayName,
				family = "Oryon $layout",
				layout = layout,
				heavyRole = "Prime",
				lightRole = "Performance",
				allBigCore = true
			)
		}

		// 高通骁龙 Arm Cortex 混合簇（8 Gen 3 / 8s Gen 4 / 8 Gen 2 等）
		val snapdragonName = qualcommMarketingName(upper)
		if (snapdragonName != null || isQualcomm) {
			val (heavyRole, lightRole) = rolesFor(ordered, allBig)
			return CpuArchitectureProfile(
				socModel = model,
				displayName = snapdragonName ?: "Qualcomm Snapdragon",
				family = "ARM DynamIQ $layout",
				layout = layout,
				heavyRole = heavyRole,
				lightRole = lightRole,
				allBigCore = allBig
			)
		}

		// 联发科天玑：重点识别无小核的 All-Big-Core 架构（9300/9400/9500/9600 等）
		if (upper.startsWith("MT") || vendor.contains("MEDIATEK")) {
			val (heavyRole, lightRole) = rolesFor(ordered, allBig)
			val displayName = when {
				allBig -> "Dimensity All-Big-Core"
				upper.startsWith("MT69") || upper.startsWith("MT68") || upper.startsWith("MT67") -> "MediaTek Dimensity"
				else -> "MediaTek"
			}
			return CpuArchitectureProfile(
				socModel = model,
				displayName = displayName,
				family = if (allBig) "All-Big-Core $layout" else "DynamIQ $layout",
				layout = layout,
				heavyRole = if (allBig) "Prime + Performance" else heavyRole,
				lightRole = if (allBig) "Efficiency" else lightRole,
				allBigCore = allBig
			)
		}

		// 三星 Exynos / Google Tensor / 华为麒麟
		val vendorName = when {
			upper.startsWith("S5E") || vendor.contains("SAMSUNG") -> "Samsung Exynos"
			upper.contains("TENSOR") || upper.startsWith("GS") -> "Google Tensor"
			upper.startsWith("HI") || upper.contains("KIRIN") -> "HiSilicon Kirin"
			else -> null
		}
		if (vendorName != null) {
			val (heavyRole, lightRole) = rolesFor(ordered, allBig)
			return CpuArchitectureProfile(
				socModel = model,
				displayName = vendorName,
				family = "DynamIQ $layout",
				layout = layout,
				heavyRole = heavyRole,
				lightRole = lightRole,
				allBigCore = allBig
			)
		}

		// 未收录 SoC：按实际拓扑给出可读架构标签，调度分层仍走通用规则
		val (heavyRole, lightRole) = rolesFor(ordered, allBig)
		val displayName = when {
			ordered.size == 1 -> "Homogeneous CPU"
			allBig -> "All-Big-Core CPU"
			ordered.size == 2 -> "Dual-cluster CPU"
			ordered.size == 3 -> "Tri-cluster CPU"
			else -> "Multi-cluster CPU"
		}
		return CpuArchitectureProfile(
			socModel = model,
			displayName = displayName,
			family = if (allBig) "All-Big-Core $layout" else "DynamIQ $layout",
			layout = layout,
			heavyRole = heavyRole,
			lightRole = lightRole,
			allBigCore = allBig
		)
	}

	private fun sanitizeSocModel(raw: String): String =
		raw.trim().takeUnless { it.isEmpty() || it.equals("unknown", ignoreCase = true) }.orEmpty()

	private fun qualcommMarketingName(upper: String): String? = when {
		upper.startsWith("SM895") -> "Snapdragon 8 Elite Gen 6"
		upper.startsWith("SM885") -> "Snapdragon 8 Elite Gen 5"
		upper.startsWith("SM875") -> "Snapdragon 8 Elite"
		upper.startsWith("SM884") -> "Snapdragon 8 Gen 5"
		upper.startsWith("SM873") -> "Snapdragon 8s Gen 4"
		upper.startsWith("SM865") -> "Snapdragon 8 Gen 3"
		upper.startsWith("SM863") -> "Snapdragon 8s Gen 3"
		upper.startsWith("SM855") || upper.startsWith("SM847") -> "Snapdragon 8 Gen 2"
		upper.startsWith("SM845") -> "Snapdragon 8 Gen 1"
		upper.startsWith("SM835") -> "Snapdragon 888"
		else -> null
	}

	private fun isOryonModel(upper: String): Boolean =
		upper.startsWith("SM875") ||
			upper.startsWith("SM885") ||
			upper.startsWith("SM884") ||
			upper.startsWith("SM895")

	/** 双簇且低簇已经是 2.6GHz / 600 capacity 以上，属于 Oryon 2+6 或双大簇全大核。 */
	private fun isOryonLike(ordered: List<CpuCluster>): Boolean {
		if (ordered.size != 2) return false
		val low = ordered.first()
		return low.maxFreqKhz >= 2_600_000L && low.capacity >= 600
	}

	/**
	 * 是否「全大核」：最小簇仍达到 A720/C1-Pro 级别，而不是传统 A5xx 小核。
	 * 天玑 9300 的 A720 频率约 2.0GHz、capacity 约 500+；A520 通常只有 1.8～2.0GHz / 300～400。
	 */
	private fun isAllBigCore(ordered: List<CpuCluster>): Boolean {
		if (ordered.size < 2) return false
		val low = ordered.first()
		return low.capacity >= 500 && low.maxFreqKhz >= 1_950_000L
	}

	private fun rolesFor(ordered: List<CpuCluster>, allBig: Boolean): Pair<String, String> = when (ordered.size) {
		0 -> "Heavy" to "Light"
		1 -> "All cores" to "All cores"
		2 -> if (allBig) "Prime" to "Performance" else "Big" to "Little"
		3 -> if (allBig) "Prime + Performance" to "Efficiency" else "Prime + Big" to "Little"
		else -> if (allBig) "Prime + Performance" to "Efficiency" else "Prime + Big" to "Mid + Little"
	}

	private fun layoutOf(ordered: List<CpuCluster>): String =
		ordered.asReversed().joinToString("+") { it.cores.size.toString() }

	private fun clusterScore(cluster: CpuCluster): Long =
		cluster.maxFreqKhz + cluster.capacity.toLong() * 512L
}