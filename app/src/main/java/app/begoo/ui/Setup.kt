package app.begoo.ui

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.begoo.R
import app.begoo.typing.BegooAccessibilityService

/** What Android has to allow before the app can work, and the ways to ask for it. */
@Stable
class Setup(val microphone: Boolean, val typing: Boolean, val askMicrophone: () -> Unit, val openAccessibility: () -> Unit, val openAppInfo: () -> Unit) {
    val complete get() = microphone && typing
}

@Composable
fun rememberSetup(): Setup {
    val context = LocalContext.current
    var microphone by remember { mutableStateOf(context.hasMicrophone()) }
    var typingEnabled by remember { mutableStateOf(context.isTypingEnabled()) }
    val running by BegooAccessibilityService.running.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        microphone = context.hasMicrophone()
        typingEnabled = context.isTypingEnabled()
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        microphone = granted
        // After two refusals Android does not ask any more; the way back is in the app's settings.
        val activity = context as? Activity
        if (!granted && activity?.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO) == false) context.openAppInfo()
    }
    val typing = typingEnabled && running
    return remember(microphone, typing) {
        Setup(microphone, typing, { ask.launch(Manifest.permission.RECORD_AUDIO) }, context::openAccessibility, context::openAppInfo)
    }
}

private fun Context.hasMicrophone() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

private val Context.typingService get() = ComponentName(this, BegooAccessibilityService::class.java)

private fun Context.isTypingEnabled(): Boolean {
    val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
    return enabled.split(':').any { ComponentName.unflattenFromString(it) == typingService }
}

private fun Context.openAccessibility() {
    // Most phones scroll to the app and highlight it with these extras; the rest ignore them.
    val name = typingService.flattenToString()
    val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        .putExtra(":settings:fragment_args_key", name)
        .putExtra(":settings:show_fragment_args", Bundle().apply { putString(":settings:fragment_args_key", name) })
    tryStart(intent)
}

private fun Context.openAppInfo() = tryStart(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))

fun Context.openWeb(url: String) = tryStart(Intent(Intent.ACTION_VIEW, url.toUri()))

private fun Context.tryStart(intent: Intent) {
    try {
        startActivity(intent)
    } catch (_: ActivityNotFoundException) {
    }
}

fun Context.copyText(text: String) {
    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(getString(R.string.app_name), text))
    // Android 13 and newer show what was copied by themselves.
    if (Build.VERSION.SDK_INT < 33) Toast.makeText(this, R.string.copied, Toast.LENGTH_SHORT).show()
}

fun Context.shareText(text: String) =
    startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
