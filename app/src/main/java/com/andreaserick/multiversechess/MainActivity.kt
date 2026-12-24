package com.andreaserick.multiversechess

import android.content.ComponentCallbacks2
import android.content.Intent
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.andreaserick.multiversechess.ui.Appearance

class MainActivity : ComponentActivity() {
    private val viewModel: GameViewModel by viewModels {
        viewModelFactory { initializer { GameViewModel(AndroidPlatform(applicationContext, BuildConfig.RELAY_URL)) } }
    }

    /**
     * Once the app is in the background list, Android kills the biggest processes first: drop the
     * phone's own AI model (by far the largest thing held) rather than lose the whole app.
     */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) viewModel.releaseDeviceModel()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppLog.minLevel = if (BuildConfig.DEBUG) AppLog.Level.DEBUG else AppLog.Level.INFO
        AppLog.sink = ::logToAndroid
        AppLog.installCrashTrap(applicationContext.filesDir)
        lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                viewModel.setAppInForeground(event.targetState.isAtLeast(Lifecycle.State.RESUMED))
            },
        )
        if (savedInstanceState == null) openInvitation(intent)
        val systemDark = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        drawBehindSystemBars(viewModel.appearance.isDark(systemDark))
        setContent {
            LaunchedEffect(viewModel.appearance) { openIn(viewModel.appearance) }
            MadnessChess(viewModel, systemDark, onDark = ::drawBehindSystemBars)
        }
    }

    /** Has Android open the app in this appearance from now on, so a dark app doesn't start with a pale flash. */
    private fun openIn(appearance: Appearance) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        splashScreen.setSplashScreenTheme(
            when (appearance) {
                Appearance.SYSTEM -> Resources.ID_NULL
                Appearance.LIGHT -> R.style.Theme_MultiverseChess_Light
                Appearance.DARK -> R.style.Theme_MultiverseChess_Dark
            },
        )
    }

    /** Transparent system bars, with icons that show up on a [dark] or light screen. */
    private fun drawBehindSystemBars(dark: Boolean) {
        val clear = Color.Transparent.toArgb()
        val bars = if (dark) SystemBarStyle.dark(clear) else SystemBarStyle.light(clear, Color.Black.copy(alpha = 0.5f).toArgb())
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openInvitation(intent)
    }

    /** An invitation link to an online game (https://<relay>/join/<code>) joins it. */
    private fun openInvitation(intent: Intent) {
        if (intent.action != Intent.ACTION_VIEW) return
        val segments = intent.data?.pathSegments ?: return
        if (segments.size == 2 && segments[0] == "join") viewModel.joinFriend(segments[1])
    }
}
