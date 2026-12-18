package com.qm.updater.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import android.util.Log
import com.qm.updater.repository.ReferenceDescriptionRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** 关于页「开源引用」描述加载。 */
class AboutViewModel(
	private val references: ReferenceDescriptionRepository
) : ViewModel() {

	companion object {
		private const val TAG = "AboutViewModel"
	}

	fun referenceDescriptions(): StateFlow<Map<String, String>> = references.descriptions()

	/** 进入关于页时触发；缓存新鲜时内部直接跳过网络请求。 */
	fun refreshReferenceDescriptions() {
		viewModelScope.launch {
			try {
				references.refresh()
			} catch (e: CancellationException) {
				throw e
			} catch (e: Exception) {
				Log.w(TAG, "刷新引用仓库描述失败：${e.message ?: e.javaClass.simpleName}")
			}
		}
	}
}