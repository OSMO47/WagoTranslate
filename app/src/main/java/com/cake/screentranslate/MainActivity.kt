package com.cake.screentranslate

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings as SysSettings
import android.speech.tts.TextToSpeech
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.activity.result.IntentSenderRequest
import com.cake.screentranslate.ui.AccountActions
import com.google.android.gms.auth.api.identity.Identity
import kotlinx.coroutines.tasks.await
import com.cake.screentranslate.ui.EngineTestScreen
import com.cake.screentranslate.ui.HomeScreen
import com.cake.screentranslate.ui.OnboardingScreen
import com.cake.screentranslate.ui.ReviewScreen
import com.cake.screentranslate.ui.Screen
import com.cake.screentranslate.ui.SettingsScreen
import com.cake.screentranslate.ui.VocabScreen
import com.cake.screentranslate.ui.WT
import com.cake.screentranslate.ui.WagoTheme
import kotlinx.coroutines.launch
import java.util.Locale

class MainActivity : ComponentActivity() {

    companion object {
        const val EXTRA_SCREEN = "screen"
    }

    private var screen by mutableStateOf(Screen.Home)
    private var refresh by mutableIntStateOf(0)
    private var running by mutableStateOf(false)
    private var overlayOk by mutableStateOf(false)
    private var obStep by mutableIntStateOf(0)
    private var obStatus by mutableStateOf("")
    private var tts: TextToSpeech? = null

    private val projectionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK && result.data != null) {
                val svc = Intent(this, TranslateService::class.java).apply {
                    putExtra(TranslateService.EXTRA_CODE, result.resultCode)
                    putExtra(TranslateService.EXTRA_DATA, result.data)
                }
                ContextCompat.startForegroundService(this, svc)
                running = true
                Toast.makeText(this, "เริ่มแล้ว · แตะ 訳 = แปล · กดค้าง = เมนู", Toast.LENGTH_LONG).show()
                moveTaskToBack(true)
            } else {
                Toast.makeText(this, "ไม่ได้อนุญาตให้จับภาพหน้าจอ", Toast.LENGTH_SHORT).show()
            }
        }

    private val authLauncher =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
            if (res.resultCode == Activity.RESULT_OK) {
                lifecycleScope.launch {
                    try {
                        val r = Identity.getAuthorizationClient(this@MainActivity)
                            .getAuthorizationResultFromIntent(res.data)
                        GoogleSync.onAuthorized(applicationContext, r)
                        refresh++
                    } catch (e: Exception) {
                        GoogleSync.status.value = "ล็อกอินไม่สำเร็จ: ${e.message}"
                    }
                }
            } else GoogleSync.status.value = "ยกเลิกการล็อกอิน"
        }

    private val account by lazy {
        AccountActions(
            signIn = ::signIn,
            signOut = { GoogleSync.signOut(this) },
            syncNow = { lifecycleScope.launch { GoogleSync.sync(applicationContext); refresh++ } },
            openSheet = {
                GoogleSync.sheetUrl(this)?.let { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it))) }
                    ?: Toast.makeText(this, "ยังไม่มี Sheet: กดซิงก์ก่อน", Toast.LENGTH_SHORT).show()
            }
        )
    }

    private fun signIn() {
        lifecycleScope.launch {
            try {
                val r = Identity.getAuthorizationClient(this@MainActivity).authorize(GoogleSync.request()).await()
                val pi = r.pendingIntent
                if (r.hasResolution() && pi != null) {
                    authLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
                } else {
                    GoogleSync.onAuthorized(applicationContext, r)
                    refresh++
                }
            } catch (e: Exception) {
                GoogleSync.status.value = "ล็อกอินไม่สำเร็จ: ${e.message}"
            }
        }
    }

    private val notifStartLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { askProjection() }

    private val notifOnboardLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { obStep = 2 }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this) {}
        GoogleSync.init(this)
        if (!Stats.onboarded(this)) screen = Screen.Onboarding
        handleIntent(intent)

        setContent {
            WagoTheme {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(WT.Bg)
                        .safeDrawingPadding()
                ) {
                    BackHandler(enabled = screen != Screen.Home && screen != Screen.Onboarding) {
                        screen = if (screen == Screen.Review) Screen.Vocab else Screen.Home
                    }
                    when (screen) {
                        Screen.Home -> HomeScreen(refresh, running, overlayOk, ::toggle) { screen = it }
                        Screen.Onboarding -> OnboardingScreen(obStep, obStatus, ::onboardAction) { finishOnboarding() }
                        Screen.Settings -> SettingsScreen(
                            onBack = { screen = Screen.Home },
                            openUrl = { url -> startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) },
                            account = account
                        )
                        Screen.Test -> EngineTestScreen { screen = Screen.Home }
                        Screen.Vocab -> VocabScreen(
                            onBack = { screen = Screen.Home; refresh++ },
                            onReview = { screen = Screen.Review },
                            onExport = ::export,
                            speak = ::speak
                        )
                        Screen.Review -> ReviewScreen({ screen = Screen.Vocab }, ::speak)
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent?) {
        when (i?.getStringExtra(EXTRA_SCREEN)) {
            "vocab" -> screen = Screen.Vocab
            "review" -> screen = Screen.Review
        }
    }

    override fun onResume() {
        super.onResume()
        overlayOk = SysSettings.canDrawOverlays(this)
        running = TranslateService.running
        refresh++
        GoogleSync.syncInBackground(this)
        if (screen == Screen.Onboarding && obStep == 0 && overlayOk) obStep = 1
    }

    override fun onDestroy() {
        tts?.shutdown()
        super.onDestroy()
    }

    // ---------- Onboarding ----------

    private fun onboardAction(step: Int) {
        when (step) {
            0 -> if (SysSettings.canDrawOverlays(this)) obStep = 1 else openOverlaySettings()
            1 -> if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) notifOnboardLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) else obStep = 2
            2 -> obStep = 3
            else -> {
                obStatus = "กำลังโหลดโมเดล…"
                lifecycleScope.launch {
                    val tr = Translators(applicationContext)
                    tr.prepare { obStatus = it }
                    tr.close()
                    finishOnboarding()
                }
            }
        }
    }

    private fun finishOnboarding() {
        Stats.setOnboarded(this)
        screen = Screen.Home
        refresh++
    }

    // ---------- เริ่ม / หยุด ----------

    private fun toggle() {
        if (running) {
            stopService(Intent(this, TranslateService::class.java))
            running = false
            return
        }
        if (!SysSettings.canDrawOverlays(this)) {
            openOverlaySettings()
            Toast.makeText(this, "เปิดสวิตช์ให้ WagoTranslate แล้วกลับมากดเริ่มอีกครั้ง", Toast.LENGTH_LONG).show()
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifStartLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        askProjection()
    }

    private fun openOverlaySettings() {
        startActivity(Intent(SysSettings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
    }

    private fun askProjection() {
        val mpm = getSystemService(MediaProjectionManager::class.java)
        projectionLauncher.launch(mpm.createScreenCaptureIntent())
    }

    // ---------- อื่นๆ ----------

    private fun speak(text: String, lang: String) {
        tts?.language = if (lang == "ja") Locale.JAPANESE else Locale.US
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "v")
    }

    private fun export() {
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "WagoTranslate vocab.tsv")
            putExtra(Intent.EXTRA_TEXT, VocabStore.exportTsv(this@MainActivity))
        }, "ส่งออกคำศัพท์"))
        Toast.makeText(this, "รูปแบบ: ด้านหน้า<TAB>ด้านหลัง ใช้ Import ใน Anki ได้", Toast.LENGTH_LONG).show()
    }
}
