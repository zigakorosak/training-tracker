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
import training.app.ui.App
import training.app.ui.AppTheme

class MainActivity : ComponentActivity() {
    private val vm: SessionViewModel by viewModels()

    private val pickFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let { DataFolder.pathFromTreeUri(it) }?.let { vm.folderPicked(it) }
    }

    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent {
            AppTheme {
                App(
                    vm = vm,
                    onPickFolder = { pickFolder.launch(null) },
                    onGrantFiles = {
                        startActivity(
                            Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")),
                        )
                    },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // back from the permission screen or the folder picker; a session or the history view is left alone
        if (vm.screen.value !is Screen.Session && vm.screen.value !is Screen.History) vm.start()
    }
}
