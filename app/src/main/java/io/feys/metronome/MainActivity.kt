package io.feys.metronome

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : Activity() {

    private enum class DrawerTab { METER, SUB, TIMER }

    private lateinit var store: MetronomeStore
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var pkgVer: String = "dev"
    private var pendingUpdateInfo: ReleaseUpdate? = null
    private var readyApkFile: File? = null
    private var updateBusy = false
    private var suppressSeekSync = false
    private var lastFinishedSeq = 0L
    private var openDrawer: DrawerTab? = null
    private var autoUpdateChecked = true

    private val meterViews = mutableListOf<Pair<MeterOption, TextView>>()
    private val subViews = mutableListOf<Pair<Subdivision, TextView>>()
    private val timerViews = mutableListOf<Pair<Int, TextView>>()
    private var customTimerChip: TextView? = null

    private val stateListener: (MetronomeState) -> Unit = { st -> renderState(st) }
    private val exitCallback: () -> Unit = { finishAndRemoveTask() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        MetronomeController.ensureInitialized(this)
        store = MetronomeController.getStore(this)

        pkgVer = try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "dev"
        } catch (_: Exception) {
            "dev"
        }
        findViewById<TextView>(R.id.txt_version).text = "版本号：$pkgVer"

        requestNotificationPermissionIfNeeded()
        setupTypographyAndStaticStyles()
        setupControls()
        setupChipRows()
        setupUpdaterControls()

        MetronomeController.addListener(this, stateListener)
        MetronomeController.addExitCallback(exitCallback)
        updateOverlayButton()
        startUpdateCheck(manual = false, forceDownload = false)
    }

    override fun onResume() {
        super.onResume()
        if (store.isOverlayEnabled()) {
            if (Settings.canDrawOverlays(this)) {
                MetronomeService.syncOverlay(this)
            } else {
                store.setOverlayEnabled(false)
            }
        }
        updateOverlayButton()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val settingsPanel = findViewById<View>(R.id.panel_settings)
        if (settingsPanel.visibility == View.VISIBLE) {
            settingsPanel.visibility = View.GONE
            return
        }
        if (openDrawer != null) {
            toggleDrawer(null)
            return
        }
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    override fun onDestroy() {
        super.onDestroy()
        MetronomeController.removeListener(stateListener)
        MetronomeController.removeExitCallback(exitCallback)
        scope.cancel()
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100)
            }
        }
    }

    private fun setupTypographyAndStaticStyles() {
        // Latin Hero & Display Numerals (Cormorant Garamond)
        FontHelper.applyLatinHero(findViewById(R.id.txt_main_bpm))
        listOf(
            R.id.txt_header_title,
            R.id.txt_settings_brand,
            R.id.btn_bpm_m5,
            R.id.btn_bpm_m1,
            R.id.btn_tap_tempo,
            R.id.btn_bpm_p1,
            R.id.btn_bpm_p5,
            R.id.txt_slider_min,
            R.id.txt_slider_max,
            R.id.slot_meter,
            R.id.slot_timer,
            R.id.txt_main_countdown,
            R.id.txt_main_volume,
            R.id.txt_vol_min,
            R.id.txt_vol_max
        ).forEach { id -> FontHelper.applyLatin(findViewById(id)) }

        // Subtle Carian ornament
        FontHelper.applyCarian(findViewById(R.id.txt_header_carian))

        // Chinese Serif (LXGW Neo ZhiSong Screen)
        listOf(
            R.id.btn_main_update,
            R.id.txt_overlay_label,
            R.id.btn_main_reset_timer,
            R.id.slot_sub,
            R.id.txt_settings_title,
            R.id.lbl_set_volume,
            R.id.lbl_set_volume_desc,
            R.id.lbl_set_tap,
            R.id.lbl_set_tap_desc,
            R.id.btn_toggle_tap_autoplay,
            R.id.lbl_set_upd,
            R.id.txt_version,
            R.id.btn_update_action,
            R.id.lbl_auto_update,
            R.id.lbl_update_proxy
        ).forEach { id -> FontHelper.applyCn(findViewById(id)) }

        // Flat 3-Tier Semantic Styling (Zero Gradients)
        listOf(R.id.btn_bpm_m5, R.id.btn_bpm_m1, R.id.btn_bpm_p1, R.id.btn_bpm_p5).forEach { id ->
            UiHelper.styleTier3(this, findViewById(id))
        }
        UiHelper.styleTier2Band(this, findViewById(R.id.btn_tap_tempo))
        UiHelper.styleTier3(this, findViewById(R.id.btn_main_settings))
        UiHelper.styleTier2(this, findViewById(R.id.btn_close_settings))
        UiHelper.styleTier2(this, findViewById(R.id.btn_main_reset_timer))
        UiHelper.styleTier2(this, findViewById(R.id.btn_main_update))

        val proxyInput = findViewById<EditText>(R.id.input_update_proxy)
        proxyInput.background = UiHelper.flatBox("#FF060C18", "#59DFC384", UiHelper.dp(this, 1).coerceAtLeast(1))

        updateSlotHighlights()
    }

    private fun setupControls() {
        findViewById<View>(R.id.txt_main_bpm).setOnClickListener { showBpmInputDialog() }
        findViewById<View>(R.id.btn_bpm_m5).setOnClickListener { MetronomeController.adjustBpm(this, -5) }
        findViewById<View>(R.id.btn_bpm_m1).setOnClickListener { MetronomeController.adjustBpm(this, -1) }
        findViewById<View>(R.id.btn_bpm_p1).setOnClickListener { MetronomeController.adjustBpm(this, 1) }
        findViewById<View>(R.id.btn_bpm_p5).setOnClickListener { MetronomeController.adjustBpm(this, 5) }
        findViewById<View>(R.id.btn_tap_tempo).setOnClickListener { MetronomeController.tapTempo(this) }
        findViewById<View>(R.id.btn_main_play).setOnClickListener { MetronomeController.togglePlay(this) }
        findViewById<View>(R.id.btn_main_reset_timer).setOnClickListener { MetronomeController.resetTimer(this) }

        // 3-Slot Triptych inline drawer triggers
        findViewById<View>(R.id.slot_meter).setOnClickListener {
            toggleDrawer(if (openDrawer == DrawerTab.METER) null else DrawerTab.METER)
        }
        findViewById<View>(R.id.slot_sub).setOnClickListener {
            toggleDrawer(if (openDrawer == DrawerTab.SUB) null else DrawerTab.SUB)
        }
        findViewById<View>(R.id.slot_timer).setOnClickListener {
            toggleDrawer(if (openDrawer == DrawerTab.TIMER) null else DrawerTab.TIMER)
        }

        // BPM Flat Diamond SeekBar (30 - 200)
        val bpmSeek = findViewById<FlatDiamondSeekBar>(R.id.seek_main_bpm)
        bpmSeek.minValue = 30
        bpmSeek.maxValue = 200
        bpmSeek.onValueChanged = { v, fromUser ->
            if (fromUser && !suppressSeekSync) {
                MetronomeController.setBpm(this@MainActivity, v)
            }
        }

        // Volume Flat Diamond SeekBar inside Settings (0 - 100)
        val volSeek = findViewById<FlatDiamondSeekBar>(R.id.seek_main_volume)
        volSeek.minValue = 0
        volSeek.maxValue = 100
        volSeek.onValueChanged = { v, fromUser ->
            if (fromUser && !suppressSeekSync) {
                MetronomeController.setVolume(this@MainActivity, v / 100f)
            }
        }

        val toggleTapAuto = {
            val cur = MetronomeController.currentState(this).tapAutoPlay
            MetronomeController.setTapAutoPlay(this, !cur)
        }
        findViewById<View>(R.id.row_tap_autoplay).setOnClickListener { toggleTapAuto() }
        findViewById<View>(R.id.btn_toggle_tap_autoplay).setOnClickListener { toggleTapAuto() }

        // Settings Overlay open/close
        val settingsPanel = findViewById<View>(R.id.panel_settings)
        findViewById<View>(R.id.btn_main_settings).setOnClickListener {
            settingsPanel.visibility = View.VISIBLE
        }
        val closeSettings = { settingsPanel.visibility = View.GONE }
        findViewById<View>(R.id.btn_close_settings).setOnClickListener { closeSettings() }
        findViewById<View>(R.id.settings_dismiss_area).setOnClickListener { closeSettings() }

        // Floating Overlay Toggle
        findViewById<View>(R.id.btn_toggle_overlay).setOnClickListener {
            if (store.isOverlayEnabled() && Settings.canDrawOverlays(this)) {
                store.setOverlayEnabled(false)
                MetronomeService.syncOverlay(this)
                updateOverlayButton()
            } else if (Settings.canDrawOverlays(this)) {
                store.setOverlayEnabled(true)
                MetronomeService.syncOverlay(this)
                updateOverlayButton()
            } else {
                store.setOverlayEnabled(true)
                Toast.makeText(this, "请授予“显示在其他应用上层”权限", Toast.LENGTH_SHORT).show()
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                )
            }
        }
    }

    private fun toggleDrawer(tab: DrawerTab?) {
        openDrawer = tab
        val drawerPanel = findViewById<View>(R.id.panel_inline_drawer)
        val meterRow = findViewById<View>(R.id.row_meter_chips)
        val subRow = findViewById<View>(R.id.row_sub_chips)
        val timerRow = findViewById<View>(R.id.row_timer_chips)

        if (tab == null) {
            drawerPanel.visibility = View.GONE
            meterRow.visibility = View.GONE
            subRow.visibility = View.GONE
            timerRow.visibility = View.GONE
        } else {
            drawerPanel.visibility = View.VISIBLE
            meterRow.visibility = if (tab == DrawerTab.METER) View.VISIBLE else View.GONE
            subRow.visibility = if (tab == DrawerTab.SUB) View.VISIBLE else View.GONE
            timerRow.visibility = if (tab == DrawerTab.TIMER) View.VISIBLE else View.GONE
        }
        updateSlotHighlights()
    }

    private fun updateSlotHighlights() {
        UiHelper.styleChip(this, findViewById(R.id.slot_meter), openDrawer == DrawerTab.METER)
        UiHelper.styleChip(this, findViewById(R.id.slot_sub), openDrawer == DrawerTab.SUB)
        UiHelper.styleChip(this, findViewById(R.id.slot_timer), openDrawer == DrawerTab.TIMER)
    }

    private fun setupChipRows() {
        val meterRow = findViewById<LinearLayout>(R.id.row_meter_chips)
        meterRow.removeAllViews()
        meterViews.clear()
        for ((idx, m) in COMMON_METERS.withIndex()) {
            val tv = createChip(m.label, isCn = false, textSp = 15.5f, weight = 1f, marginStartDp = if (idx > 0) 6 else 0)
            tv.setOnClickListener { MetronomeController.setMeter(this, m.beats, m.unit) }
            meterRow.addView(tv)
            meterViews.add(m to tv)
        }

        val subRow = findViewById<LinearLayout>(R.id.row_sub_chips)
        subRow.removeAllViews()
        subViews.clear()
        for ((idx, s) in Subdivision.entries.withIndex()) {
            val tv = createChip(s.label, isCn = true, textSp = 13.5f, weight = 1f, marginStartDp = if (idx > 0) 6 else 0)
            tv.setOnClickListener { MetronomeController.setSubdivision(this, s) }
            subRow.addView(tv)
            subViews.add(s to tv)
        }

        val timerRow = findViewById<LinearLayout>(R.id.row_timer_chips)
        timerRow.removeAllViews()
        timerViews.clear()
        for ((idx, sec) in QUICK_TIMER_SECONDS.withIndex()) {
            val label = if (sec == 0) "∞" else "${sec / 60}m"
            val tv = createChip(label, isCn = false, textSp = 15.5f, weight = 1f, marginStartDp = if (idx > 0) 6 else 0)
            tv.setOnClickListener { MetronomeController.setTimerSeconds(this, sec) }
            timerRow.addView(tv)
            timerViews.add(sec to tv)
        }
        val customChip = createChip("自定义", isCn = true, textSp = 13f, weight = 1.25f, marginStartDp = 6)
        customChip.setOnClickListener { showCustomTimerDialog() }
        timerRow.addView(customChip)
        customTimerChip = customChip
    }

    private fun createChip(label: String, isCn: Boolean, textSp: Float, weight: Float, marginStartDp: Int): TextView =
        TextView(this).apply {
            text = label
            textSize = textSp
            includeFontPadding = false
            gravity = Gravity.CENTER
            if (isCn) FontHelper.applyCn(this) else FontHelper.applyLatin(this)
            layoutParams = LinearLayout.LayoutParams(0, UiHelper.dp(this@MainActivity, 34), weight).apply {
                if (marginStartDp > 0) marginStart = UiHelper.dp(this@MainActivity, marginStartDp)
            }
        }

    private fun renderState(state: MetronomeState) {
        // M3 Cathedral Arch harmonic animation
        findViewById<CathedralArchView>(R.id.arch_pendulum).updateFromState(state)

        // Geometric Diamond / 4-Point Star beat pips
        val beatContainer = findViewById<LinearLayout>(R.id.main_beat_dots)
        UiHelper.renderBeatDots(this, beatContainer, state, dotSizeDp = 20, gapDp = 14) { idx ->
            MetronomeController.cycleBeatLevel(this, idx)
        }

        findViewById<TextView>(R.id.txt_main_bpm).text = "${state.bpm}"

        // Quiet countdown row (hidden when ∞ to preserve gallery silence)
        val countdownRow = findViewById<View>(R.id.row_main_countdown)
        val countdownTv = findViewById<TextView>(R.id.txt_main_countdown)
        val resetTimerBtn = findViewById<TextView>(R.id.btn_main_reset_timer)
        if (state.timerDurationSec > 0) {
            countdownRow.visibility = View.VISIBLE
            countdownTv.text = formatCountdown(state.timerRemainingSec)
            resetTimerBtn.visibility =
                if (state.timerRemainingSec < state.timerDurationSec) View.VISIBLE else View.GONE
        } else {
            countdownRow.visibility = View.GONE
        }

        // Bottom Tier-1 Obsidian Plaque CTA
        findViewById<PlaqueCtaView>(R.id.btn_main_play).playing = state.isPlaying

        // 3-Slot Triptych live labels
        findViewById<TextView>(R.id.slot_meter).text = state.meterLabel
        findViewById<TextView>(R.id.slot_sub).text = state.subdivision.shortLabel
        findViewById<TextView>(R.id.slot_timer).text =
            if (state.timerDurationSec > 0) formatTimerShort(state.timerDurationSec) else "∞"

        // Settings: TAP Auto-Play toggle
        val tapAutoBtn = findViewById<TextView>(R.id.btn_toggle_tap_autoplay)
        if (state.tapAutoPlay) {
            tapAutoBtn.text = "开启"
            UiHelper.styleTier2(this, tapAutoBtn)
        } else {
            tapAutoBtn.text = "关闭"
            UiHelper.styleTier3(this, tapAutoBtn)
        }

        // Sliders sync
        suppressSeekSync = true
        findViewById<FlatDiamondSeekBar>(R.id.seek_main_bpm).setValue(state.bpm, notify = false)
        val volPct = (state.volume * 100f).toInt().coerceIn(0, 100)
        findViewById<FlatDiamondSeekBar>(R.id.seek_main_volume).setValue(volPct, notify = false)
        findViewById<TextView>(R.id.txt_main_volume).text = "$volPct%"
        suppressSeekSync = false

        // Drawer chip active highlights
        for ((m, tv) in meterViews) {
            UiHelper.styleChip(this, tv, m.beats == state.beatsPerBar && m.unit == state.beatUnit)
        }
        for ((s, tv) in subViews) {
            UiHelper.styleChip(this, tv, s == state.subdivision)
        }
        var matchedQuickTimer = false
        for ((sec, tv) in timerViews) {
            val sel = sec == state.timerDurationSec
            if (sel) matchedQuickTimer = true
            UiHelper.styleChip(this, tv, sel)
        }
        customTimerChip?.let { chip ->
            val isCustom = state.timerDurationSec > 0 && !matchedQuickTimer
            chip.text = if (isCustom) formatTimerShort(state.timerDurationSec) else "自定义"
            UiHelper.styleChip(this, chip, isCustom)
        }

        if (state.timerFinishedSeq != lastFinishedSeq && state.timerFinishedSeq > 0L) {
            lastFinishedSeq = state.timerFinishedSeq
            Toast.makeText(this, "定时练习结束", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showBpmInputDialog() {
        val curBpm = MetronomeController.currentState(this).bpm
        SilverPalaceDialogs.showNumberInputDialog(
            activity = this,
            titleCn = "输入速度",
            rangeLatin = "30 – 200 BPM",
            initialText = "$curBpm",
            hintText = "120",
            onConfirm = { v ->
                if (v != null) {
                    MetronomeController.setBpm(this, v)
                }
            }
        )
    }

    private fun showCustomTimerDialog() {
        SilverPalaceDialogs.showNumberInputDialog(
            activity = this,
            titleCn = "自定义定时（分钟）",
            rangeLatin = "0 – 120m",
            initialText = "",
            hintText = "0 为持续",
            onConfirm = { mins ->
                if (mins != null && mins in 0..120) {
                    MetronomeController.setTimerSeconds(this, mins * 60)
                }
            }
        )
    }

    private fun updateOverlayButton() {
        val container = findViewById<View>(R.id.btn_toggle_overlay)
        val dot = findViewById<View>(R.id.dot_overlay_indicator)
        val label = findViewById<TextView>(R.id.txt_overlay_label)
        val on = store.isOverlayEnabled() && Settings.canDrawOverlays(this)
        if (on) {
            UiHelper.styleTier2(this, container)
            label.setTextColor(Color.parseColor("#FFF5E4B8"))
            dot.setBackgroundColor(Color.parseColor("#FFDFC384"))
            dot.alpha = 1f
        } else {
            UiHelper.styleTier3(this, container)
            label.setTextColor(Color.parseColor("#FFC8D4E4"))
            dot.setBackgroundColor(Color.parseColor("#FFC8D4E4"))
            dot.alpha = 0.45f
        }
    }

    private fun renderAutoUpdateCheckbox() {
        val box = findViewById<View>(R.id.box_auto_update)
        val dot = findViewById<View>(R.id.dot_auto_update)
        if (autoUpdateChecked) {
            box.background = UiHelper.flatBox("#FF231F18", "#FFDFC384", UiHelper.dp(this, 1).coerceAtLeast(1))
            dot.visibility = View.VISIBLE
        } else {
            box.background = UiHelper.flatBox("#00000000", "#59DFC384", UiHelper.dp(this, 1).coerceAtLeast(1))
            dot.visibility = View.GONE
        }
    }

    private fun setupUpdaterControls() {
        val autoRow = findViewById<View>(R.id.row_auto_update)
        val proxyInput = findViewById<EditText>(R.id.input_update_proxy)
        val actionBtn = findViewById<TextView>(R.id.btn_update_action)
        val topBadge = findViewById<TextView>(R.id.btn_main_update)

        UiHelper.styleTier3(this, actionBtn)

        autoUpdateChecked = store.isAutoUpdateEnabled()
        renderAutoUpdateCheckbox()
        autoRow.setOnClickListener {
            autoUpdateChecked = !autoUpdateChecked
            store.setAutoUpdateEnabled(autoUpdateChecked)
            renderAutoUpdateCheckbox()
            if (autoUpdateChecked && pendingUpdateInfo != null && readyApkFile == null && !updateBusy) {
                startUpdateCheck(manual = false, forceDownload = true)
            }
        }

        proxyInput.setText(store.updateProxy())
        proxyInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                store.setUpdateProxy(s?.toString().orEmpty())
            }
        })

        topBadge.setOnClickListener {
            readyApkFile?.takeIf { it.exists() }?.let { apk ->
                AppUpdater.installApk(this, apk)
            }
        }

        actionBtn.setOnClickListener {
            if (updateBusy) return@setOnClickListener
            val ready = readyApkFile
            if (ready != null && ready.exists()) {
                AppUpdater.installApk(this, ready)
                return@setOnClickListener
            }
            startUpdateCheck(manual = true, forceDownload = pendingUpdateInfo != null)
        }
    }

    private fun setUpdateUi(label: String, highlight: Boolean, showTopBadge: Boolean) {
        val btn = findViewById<TextView>(R.id.btn_update_action)
        val topBadge = findViewById<TextView>(R.id.btn_main_update)
        btn.text = label
        if (highlight) {
            UiHelper.styleTier2(this, btn)
        } else {
            UiHelper.styleTier3(this, btn)
        }
        topBadge.visibility = if (showTopBadge) View.VISIBLE else View.GONE
    }

    private fun startUpdateCheck(manual: Boolean, forceDownload: Boolean) {
        if (updateBusy) return
        updateBusy = true
        val proxy = store.updateProxy()
        val autoEnabled = store.isAutoUpdateEnabled()
        if (manual) {
            setUpdateUi("检查中…", highlight = false, showTopBadge = readyApkFile != null)
        }

        scope.launch {
            try {
                val info = pendingUpdateInfo?.takeIf { forceDownload }
                    ?: withContext(Dispatchers.IO) {
                        AppUpdater.checkLatest(pkgVer, proxy)
                    }
                if (info == null) {
                    pendingUpdateInfo = null
                    readyApkFile = null
                    setUpdateUi(if (manual) "已是最新" else "检查更新", highlight = false, showTopBadge = false)
                    updateBusy = false
                    return@launch
                }

                pendingUpdateInfo = info
                if (autoEnabled || forceDownload || manual) {
                    setUpdateUi("下载 ${info.version}…", highlight = false, showTopBadge = false)
                    val file = withContext(Dispatchers.IO) {
                        AppUpdater.downloadAndVerify(this@MainActivity, info, proxy, pkgVer)
                    }
                    readyApkFile = file
                    setUpdateUi("安装 ${info.version}", highlight = true, showTopBadge = true)
                    if (manual) {
                        AppUpdater.installApk(this@MainActivity, file)
                    }
                } else {
                    setUpdateUi("更新 ${info.version}", highlight = true, showTopBadge = false)
                }
            } catch (_: Exception) {
                if (manual) {
                    setUpdateUi("检查失败·重试", highlight = false, showTopBadge = readyApkFile != null)
                }
            } finally {
                updateBusy = false
            }
        }
    }
}
