@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package training.app

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.window.ComposeUIViewController
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSURL
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationWillEnterForegroundNotification
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UniformTypeIdentifiers.UTTypeFolder
import platform.darwin.NSObject
import training.app.ui.App
import training.app.ui.AppTheme

/** The view controller on top, to present pickers and the share sheet from. */
internal fun topController(): UIViewController? {
    val window = UIApplication.sharedApplication.connectedScenes.firstNotNullOfOrNull { scene ->
        (scene as? platform.UIKit.UIWindowScene)?.windows?.firstOrNull { (it as? UIWindow)?.isKeyWindow() == true } as? UIWindow
    } ?: UIApplication.sharedApplication.keyWindow
    var vc = window?.rootViewController
    while (vc?.presentedViewController != null) vc = vc.presentedViewController
    return vc
}

/** Picks a folder in the Files app and hands back its bookmark (see [Bookmarks]). */
private class FolderPicker(private val picked: (String) -> Unit) : NSObject(), UIDocumentPickerDelegateProtocol {
    override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) {
        (didPickDocumentsAtURLs.firstOrNull() as? NSURL)?.let { Bookmarks.save(it) }?.let(picked)
    }

    fun show() {
        val picker = UIDocumentPickerViewController(forOpeningContentTypes = listOf(UTTypeFolder))
        picker.delegate = this
        picker.allowsMultipleSelection = false
        topController()?.presentViewController(picker, true, null)
    }
}

private val platform by lazy { IosPlatform() }
private val vm by lazy { SessionViewModel(platform) }
// the picker's delegate is a weak reference: keep it alive here
private var picker: FolderPicker? = null

/** The app's one screen for Swift (ios/Training/ContentView.swift). */
@Suppress("FunctionName", "unused")
fun MainViewController(): UIViewController = ComposeUIViewController {
    LaunchedEffect(Unit) { vm.start() }
    // back from the background: read the folder again, unless a session or other page is open
    DisposableEffect(Unit) {
        val observer = NSNotificationCenter.defaultCenter.addObserverForName(UIApplicationWillEnterForegroundNotification, null, NSOperationQueue.mainQueue) { _ ->
            val s = vm.screen.value
            if (s !is Screen.Session && s !is Screen.History && s !is Screen.Maxes && s !is Screen.Settings) vm.start()
        }
        onDispose { NSNotificationCenter.defaultCenter.removeObserver(observer) }
    }
    val pick = remember { { picker = FolderPicker { vm.folderPicked(it) }.also { it.show() } } }
    AppTheme {
        App(
            vm = vm,
            onPickFolder = pick,
            onPickBackupFolder = {},
            onGrantFiles = {},
        )
    }
}
