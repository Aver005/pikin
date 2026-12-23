package ru.kiviuly.pikin

import android.Manifest.permission.POST_NOTIFICATIONS
import android.Manifest.permission.READ_MEDIA_IMAGES
import android.Manifest.permission.READ_MEDIA_VIDEO
import android.Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.launch
import ru.kiviuly.pikin.ui.AccessScreen
import ru.kiviuly.pikin.ui.GalleryModel
import ru.kiviuly.pikin.ui.GalleryScreen
import ru.kiviuly.pikin.ui.Mode
import ru.kiviuly.pikin.ui.PikinTheme
import ru.kiviuly.pikin.ui.Tab

private enum class Access { None, Partial, Full }

/** Галерея. Открывается сама по себе и не ждёт приложение, внутри которого живёт. */
class GalleryActivity : ComponentActivity() {
    private val model by viewModels<GalleryModel>()
    private var access by mutableStateOf(Access.None)
    private var partialIsFine by mutableStateOf(false)

    private val scanner = registerForActivityResult(ScanContract()) { result -> result.contents?.let(model::pair) }
    private val permissions = registerForActivityResult(RequestMultiplePermissions()) { answer ->
        val before = access
        updateAccess()
        // Система больше не показывает окно: остаётся только страница настроек.
        val muted = before == access && answer.keys.filter { it != POST_NOTIFICATIONS }.none(::shouldShowRequestPermissionRationale)
        if (access != Access.Full && muted) openSettings()
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        if (state == null) handle(intent)
        lifecycleScope.launch { Pikin.of(this@GalleryActivity).pushes.register() }
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.RESUMED) { model.watchPresence() } }
        setContent {
            PikinTheme {
                if (access == Access.Full || access == Access.Partial && partialIsFine) {
                    GalleryScreen(model, ::scan, ::askFiles)
                } else {
                    AccessScreen(access == Access.Partial, ::askAccess) { partialIsFine = true }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onResume() {
        super.onResume()
        model.docs.refresh()
        updateAccess()
        model.resumeQueue()
    }

    private fun handle(intent: Intent) {
        when (intent.action) {
            Intent.ACTION_VIEW -> intent.dataString?.let(model::pair)
            OPEN_FAVORITES -> { model.show(Mode.Media); model.open(Tab.Favorites) }
            OPEN_TEXT -> model.show(Mode.Text)
            OPEN_SCANNER -> scan()
        }
    }

    private fun updateAccess() {
        val now = when {
            has(READ_MEDIA_IMAGES) && has(READ_MEDIA_VIDEO) -> Access.Full
            has(READ_MEDIA_VISUAL_USER_SELECTED) -> Access.Partial
            else -> Access.None
        }
        // Выбор отдельных фото меняют и в настройках, поэтому частичный доступ перечитываем всегда.
        if (now != Access.None && (now != access || now == Access.Partial)) model.watch()
        access = now
    }

    private fun has(permission: String) = checkSelfPermission(permission) == PERMISSION_GRANTED

    // Уведомление о ходе отправки спрашиваем тут же: второго раза не будет, отказ ничему не мешает.
    private fun askAccess() = permissions.launch(arrayOf(READ_MEDIA_IMAGES, READ_MEDIA_VIDEO, READ_MEDIA_VISUAL_USER_SELECTED, POST_NOTIFICATIONS))

    private fun askFiles() = startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.fromParts("package", packageName, null)))

    private fun openSettings() = startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))

    private fun scan() = scanner.launch(
        ScanOptions().setCaptureActivity(ScanActivity::class.java).setDesiredBarcodeFormats(ScanOptions.QR_CODE).setPrompt("Наведи на код на экране компа").setBeepEnabled(false).setOrientationLocked(false),
    )

    companion object {
        /** Пункты меню значка. Те же слова записаны в shortcuts.xml оболочки. */
        const val OPEN_FAVORITES = "ru.kiviuly.pikin.FAVORITES"
        const val OPEN_TEXT = "ru.kiviuly.pikin.TEXT"
        const val OPEN_SCANNER = "ru.kiviuly.pikin.SCAN"
    }
}
