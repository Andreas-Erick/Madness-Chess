package com.andreaserick.multiversechess.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.core.content.ContextCompat
import com.andreaserick.multiversechess.shared.R

internal actual val OnComputer: Boolean = false

@OptIn(ExperimentalTextApi::class)
internal actual fun gameFont(name: String, weight: FontWeight, settings: FontVariation.Settings): Font {
    val resource = when (name) {
        "anybody" -> R.font.anybody
        "archivo" -> R.font.archivo
        "cedarville" -> R.font.cedarville
        "reenie" -> R.font.reenie
        else -> throw IllegalArgumentException("No typeface called $name")
    }
    return Font(resource, weight, variationSettings = settings)
}

internal actual val PieceFont: FontFamily? = null

@Composable
internal actual fun BackHandler(enabled: Boolean, onBack: () -> Unit) = androidx.activity.compose.BackHandler(enabled, onBack)

@Composable
internal actual fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    fun animationsOff() = runCatching {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }.getOrDefault(false)
    var reducedMotion by remember(context) { mutableStateOf(animationsOff()) }
    DisposableEffect(context) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                reducedMotion = animationsOff()
            }
        }
        runCatching {
            context.contentResolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer)
        }
        onDispose { context.contentResolver.unregisterContentObserver(observer) }
    }
    return reducedMotion
}

// Android 17 asks before an app reaches devices on the local network, such as a model server.
// The request waits for the answer; if access is refused, it fails with an explanation.
@Composable
internal actual fun rememberLocalNetworkAccess(): (action: () -> Unit) -> Unit {
    val context = LocalContext.current
    var afterPermission by remember { mutableStateOf<(() -> Unit)?>(null) }
    val localNetwork = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        afterPermission?.invoke()
        afterPermission = null
    }
    return { action ->
        if (Build.VERSION.SDK_INT >= 37 && ContextCompat.checkSelfPermission(context, LOCAL_NETWORK) != PackageManager.PERMISSION_GRANTED) {
            afterPermission = action
            localNetwork.launch(LOCAL_NETWORK)
        } else {
            action()
        }
    }
}

private const val LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"

@Composable
internal actual fun rememberShare(): ((title: String, text: String) -> Unit)? {
    val context = LocalContext.current
    return { title, text ->
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        context.startActivity(Intent.createChooser(send, title))
    }
}

@Composable
internal actual fun rememberCopy(): (text: String) -> Boolean {
    val context = LocalContext.current
    return { text ->
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Invitation", text))
        true
    }
}
