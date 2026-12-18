package com.qm.updater.ui.activity

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.qm.updater.prefs.Prefs
import com.qm.updater.ui.screen.MainScreen
import com.qm.updater.util.display.RefreshRateController
import org.koin.android.ext.android.inject

class MainActivity : ComponentActivity() {

	private val prefs: Prefs by inject()

	override fun onCreate(savedInstanceState: Bundle?) {
		enableEdgeToEdge()
		super.onCreate(savedInstanceState)
		RefreshRateController.attach(this)
		RefreshRateController.apply(window, prefs.highRefreshRate.get())
		setContent { MainScreen() }
	}

	override fun onResume() {
		super.onResume()
		RefreshRateController.attach(this)
		RefreshRateController.apply(window, prefs.highRefreshRate.get())
	}

	override fun onDestroy() {
		RefreshRateController.detach(this)
		super.onDestroy()
	}
}