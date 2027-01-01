package com.jaafer12.tarjoman

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** "What's new" after an update, and new versions from GitHub: check, download, install. */
class UpdateCenter(
    private val app: Application,
    private val store: Store,
    private val scope: CoroutineScope,
    private val say: (String) -> Unit,
) {
    val version: String = BuildConfig.VERSION_NAME
    val changelog: List<ChangeEntry> = Updater.changelog(app)
    var showNews by mutableStateOf(store.lastSeenVersion.let { it != null && it != version }) // marked seen when the window is closed; a new install gets the welcome instead
    fun closeNews() { showNews = false; store.lastSeenVersion = version }

    var update by mutableStateOf<Updater.Release?>(null); private set
    var showUpdate by mutableStateOf(false)
    var checking by mutableStateOf(false); private set
    var downloadProgress by mutableStateOf<Float?>(null); private set

    fun checkUpdate(manual: Boolean) {
        if (checking) return
        checking = true
        scope.launch {
            try {
                val r = Updater.latest()
                if (r != null && Updater.isNewer(r.version, version)) {
                    update = r
                    if (manual) showUpdate = true
                } else if (manual) say("عندك آخر إصدار ($version) ✓")
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { if (manual) say("ما گدرت أتحقق من التحديث، تأكد من الإنترنت") }
            finally { checking = false }
        }
    }

    fun installUpdate() {
        val r = update ?: return
        if (downloadProgress != null) return
        downloadProgress = 0f
        scope.launch {
            try {
                val f = Updater.download(app, r) { p -> downloadProgress = p }
                if (!Updater.install(app, f)) say("اسمح بتثبيت التحديثات من هذا التطبيق، وبعدين اضغط «نزّل وثبّت» مرة ثانية")
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { say("فشل تنزيل التحديث، حاول مرة ثانية") }
            finally { downloadProgress = null }
        }
    }
}
