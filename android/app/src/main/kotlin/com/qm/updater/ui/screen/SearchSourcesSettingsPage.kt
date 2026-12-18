package com.qm.updater.ui.screen

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.qm.updater.R
import com.qm.updater.data.ui.BuiltInSource
import com.qm.updater.data.ui.SourceCategory
import com.qm.updater.ui.component.SettingsSubPage
import com.qm.updater.ui.frontend.LocalSettingsListState
import com.qm.updater.ui.frontend.UiGroup
import com.qm.updater.ui.frontend.UiNote
import com.qm.updater.ui.frontend.UiSectionTitle
import com.qm.updater.ui.frontend.UiSwitchRow
import com.qm.updater.viewmodel.SettingsViewModel

/**
 * 搜索来源设置。
 *
 * 与「更新来源」解耦：每个来源有独立的搜索开关，可只让某几个商店参与关键词搜索；
 * 顶部总开关关闭后，[com.qm.updater.repository.SearchRepository] 不再向任何来源（含扩展源）发请求。
 */
@Composable
fun SearchSourcesSettingsPage(vm: SettingsViewModel, onBack: () -> Unit) {
	val s = vm.state().collectAsStateWithLifecycle().value

	SettingsSubPage(title = stringResource(R.string.search_sources_title), onBack = onBack) { pad ->
		LazyColumn(modifier = Modifier, state = LocalSettingsListState.current, contentPadding = pad) {
			item(key = "search-master") {
				UiGroup {
					UiSwitchRow(
						title = stringResource(R.string.search_enabled),
						summary = stringResource(R.string.search_enabled_summary),
						checked = s.searchEnabled,
						onCheckedChange = vm::setSearchEnabled
					)
				}
				UiNote(stringResource(R.string.search_sources_note))
			}

			SourceCategory.entries.forEach { category ->
				item(key = "search-sources-${category.name}") {
					val heading = when (category) {
						SourceCategory.DOMESTIC -> R.string.search_sources_group_domestic
						SourceCategory.GLOBAL -> R.string.search_sources_group_global
					}
					UiSectionTitle(stringResource(heading))
					UiGroup {
						BuiltInSource.entries
							.filter { it.category == category }
							.forEach { source ->
								UiSwitchRow(
									title = stringResource(source.titleRes),
									summary = source.summaryRes?.let { stringResource(it) },
									checked = source.isSearchEnabled(s),
									enabled = s.searchEnabled,
									onCheckedChange = { vm.setSearchSourceEnabled(source, it) }
								)
							}
					}
				}
			}

			item(key = "search-filters") {
				UiSectionTitle(stringResource(R.string.search_filter_group))
				UiGroup {
					UiSwitchRow(
						title = stringResource(R.string.search_filter_ads),
						summary = stringResource(R.string.search_filter_ads_summary),
						checked = s.searchFilterAds,
						enabled = s.searchEnabled,
						onCheckedChange = vm::setSearchFilterAds
					)
					UiSwitchRow(
						title = stringResource(R.string.search_filter_quick_games),
						summary = stringResource(R.string.search_filter_quick_games_summary),
						checked = s.searchFilterQuickGames,
						enabled = s.searchEnabled,
						onCheckedChange = vm::setSearchFilterQuickGames
					)
					UiSwitchRow(
						title = stringResource(R.string.search_filter_reservation),
						summary = stringResource(R.string.search_filter_reservation_summary),
						checked = s.searchFilterReservation,
						enabled = s.searchEnabled,
						onCheckedChange = vm::setSearchFilterReservation
					)
				}
			}
		}
	}
}