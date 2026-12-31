package dev.haider.setbook

import android.content.Intent
import androidx.core.net.toUri
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect

@Composable
internal fun UpdatePanel(vm: Coach, book: Book) {
    val context = LocalContext.current
    val updates = (context.applicationContext as KivoApp).updates
    var allowed by remember { mutableStateOf(context.packageManager.canRequestPackageInstalls()) }
    var installAfterGrant by rememberSaveable { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        allowed = context.packageManager.canRequestPackageInstalls()
        onPauseOrDispose { }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        allowed = context.packageManager.canRequestPackageInstalls()
        if (installAfterGrant && allowed) updates.install()
        installAfterGrant = false
    }
    fun grant(install: Boolean) {
        installAfterGrant = install
        try {
            permission.launch(Intent(AndroidSettings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                "package:${context.packageName}".toUri()))
        } catch (_: Exception) {
            installAfterGrant = false
            updates.report("Open Android settings and allow Kivo to install unknown apps.")
        }
    }
    Panel {
        Toggle("Auto-update Kivo", updates.enabled) { enabled ->
            updates.auto(enabled)
            if (updates.enabled && !allowed) grant(false)
        }
        Hint("Check haider-9/kivo on GitHub twice daily and download on unmetered networks. " +
            if (Build.VERSION.SDK_INT >= 31) "Install while Kivo is closed and no workout is active. Android may ask for approval."
            else "Android needs your approval for each installation.")
        if (updates.enabled && !allowed) {
            TextButton({ grant(false) }) { Text("Allow Kivo to install updates") }
        }
        Gap()
        Line()
        val version = updates.ready
        val safe = canReplaceApp(book, vm.busy || vm.saving, vm.failure != null)
        Text(if (version == null) "Installed · ${BuildConfig.VERSION_NAME}" else "Kivo $version is ready")
        updates.status?.let { Hint(it) }
        if (version != null) {
            if (!safe) Hint("Finish your workout and save your journal before updating.")
            TextButton(onClick = {
                if (context.packageManager.canRequestPackageInstalls()) updates.install() else grant(true)
            }, enabled = !updates.busy && safe) { Text("Install Kivo $version") }
        }
        TextButton(onClick = { updates.check() }, enabled = !updates.busy) { Text("Check for updates") }
        Hint("Manual checks can download an update using mobile data.")
    }
}

@Composable
internal fun UpdatePrompt(vm: Coach, book: Book, home: Boolean, review: () -> Unit) {
    val context = LocalContext.current
    val updates = (context.applicationContext as KivoApp).updates
    val safe = canReplaceApp(book, vm.busy || vm.saving, vm.failure != null)
    val approval = updates.approval
    LaunchedEffect(approval, updates.launchApproval) {
        if (updates.launchApproval && approval != null) {
            updates.launchApproval = false
            if (safe) {
                try {
                    context.startActivity(approval)
                } catch (_: Exception) {
                    updates.report("Couldn’t open Android’s installer. Try again from Settings.")
                }
            }
        }
    }
    val version = updates.ready ?: return
    if (home && safe && updates.enabled && !updates.busy && updates.dismissed != version) {
        val later = { updates.dismissed = version }
        AlertDialog(onDismissRequest = later, title = { Title("Kivo $version is ready") },
            text = { Text("The signed update is downloaded. Kivo will restart when Android installs it.") },
            confirmButton = {
                TextButton({
                    later()
                    if (context.packageManager.canRequestPackageInstalls()) updates.install() else review()
                }) {
                    Text(if (context.packageManager.canRequestPackageInstalls()) "Install now" else "Review in Settings")
                }
            },
            dismissButton = { TextButton(later) { Text("Later") } })
    }
}
