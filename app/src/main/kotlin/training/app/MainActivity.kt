package training.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import training.app.ui.App
import training.app.ui.AppTheme

class MainActivity : ComponentActivity() {
    private val vm: SessionViewModel by viewModels {
        viewModelFactory { initializer { SessionViewModel(AndroidPlatform(application)) } }
    }

    private val pickFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let { TreeUri.pathFromTreeUri(it) }?.let { vm.folderPicked(it) }
    }

    private val pickBackupFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let { TreeUri.pathFromTreeUri(it) }?.let { vm.backupFolderPicked(it) }
    }

    /** Where a widget tap asked to go; handled in onResume, after onCreate or onNewIntent. */
    private var target: String? = null

    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MainActivityRef.set(this)
        if (savedInstanceState == null) target = intent?.getStringExtra(EXTRA_OPEN)
        enableEdgeToEdge()
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent {
            AppTheme(dynamic = { dynamicColors(this, it) }) {
                App(
                    vm = vm,
                    onPickFolder = { pickFolder.launch(null) },
                    onPickBackupFolder = { pickBackupFolder.launch(null) },
                    onGrantFiles = {
                        startActivity(
                            Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")),
                        )
                    },
                )
            }
        }
    }

    override fun onDestroy() {
        if (MainActivityRef.get() == this) MainActivityRef.set(null)
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        target = intent.getStringExtra(EXTRA_OPEN)
    }

    override fun onResume() {
        super.onResume()
        target?.let { target = null; vm.openFrom(it); return }
        // back from the permission screen or a folder picker; a session, history, maxes or settings are left alone
        val s = vm.screen.value
        if (s !is Screen.Session && s !is Screen.History && s !is Screen.Maxes && s !is Screen.Settings) vm.start()
    }

    // the floating rest timer shows only while the app is out of sight
    override fun onStart() { super.onStart(); RestTimerService.appVisible = true }
    override fun onStop() { super.onStop(); RestTimerService.appVisible = false }

    companion object {
        /** Intent extra: what to open (TARGET_SESSION, TARGET_VOLUME, TARGET_BODYWEIGHT), from a widget. */
        const val EXTRA_OPEN = "open"
    }
}
