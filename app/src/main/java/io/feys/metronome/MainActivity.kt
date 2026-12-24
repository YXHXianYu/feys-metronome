package io.feys.metronome

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.SeekBar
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

    private lateinit var store: MetronomeStore
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var pkgVer: String = "dev"
    private var pendingUpdateInfo: ReleaseUpdate? = null
    private var readyApkFile: File? = null
    private var updateBusy = false
    private var suppressSeekSync = false
    private var lastFinishedSeq = 0L

    private val meterViews = mutableListOf<Pair<MeterOption, TextView>>()
    private val subViews = mutableListOf<Pair<Subdivision, TextView>>()
    private val timerViews = mutableListOf<Pair<Int, TextView>>()
    private var customTimerChip: TextView? = null
    private val soundViews = mutableListOf<Pair<SoundProfile, TextView>>()

    private val stateListener: (MetronomeState) -> Unit = { st -> renderState(st) }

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
        findViewById<TextView>(R.id.txt_version).text = "feys-metronome $pkgVer"

        requestNotificationPermissionIfNeeded()
        setupStaticStyles()
        setupControls()
        setupChipRows()
        setupUpdaterControls()

        MetronomeController.addListener(this, stateListener)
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

    override fun onDestroy() {
        super.onDestroy()
        MetronomeController.removeListener(stateListener)
        scope.cancel()
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100)
            }
        }
    }

    private fun setupStaticStyles() {
        val btnM5 = findViewById<TextView>(R.id.btn_bpm_m5)
        val btnM1 = findViewById<TextView>(R.id.btn_bpm_m1)
        val btnP1 = findViewById<TextView>(R.id.btn_bpm_p1)
        val btnP5 = findViewById<TextView>(R.id.btn_bpm_p5)
        val btnTap = findViewById<TextView>(R.id.btn_tap_tempo)
        val btnSavePreset = findViewById<TextView>(R.id.btn_save_preset)
        val btnResetTimer = findViewById<TextView>(R.id.btn_main_reset_timer)
        val btnMainUpdate = findViewById<TextView>(R.id.btn_main_update)

        listOf(btnM5, btnM1, btnP1, btnP5).forEach {
            UiHelper.styleButton(this, it, "#18FFFFFF", "#26FFFFFF", 10)
        }
        UiHelper.styleButton(this, btnTap, "#2AF5A623", "#77F5A623", 10)
        UiHelper.styleButton(this, btnSavePreset, "#223FB950", "#553FB950", 8)
        UiHelper.styleButton(this, btnResetTimer, "#22F5A623", "#55F5A623", 6)
        UiHelper.styleButton(this, btnMainUpdate, "#CC2EA043", "#FF3FB950", 8)
    }

    private fun setupControls() {
        findViewById<View>(R.id.btn_bpm_m5).setOnClickListener { MetronomeController.adjustBpm(this, -5) }
        findViewById<View>(R.id.btn_bpm_m1).setOnClickListener { MetronomeController.adjustBpm(this, -1) }
        findViewById<View>(R.id.btn_bpm_p1).setOnClickListener { MetronomeController.adjustBpm(this, 1) }
        findViewById<View>(R.id.btn_bpm_p5).setOnClickListener { MetronomeController.adjustBpm(this, 5) }
        findViewById<View>(R.id.btn_tap_tempo).setOnClickListener { MetronomeController.tapTempo(this) }
        findViewById<View>(R.id.btn_main_play).setOnClickListener { MetronomeController.togglePlay(this) }
        findViewById<View>(R.id.btn_main_reset_timer).setOnClickListener { MetronomeController.resetTimer(this) }

        findViewById<SeekBar>(R.id.seek_main_bpm).setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser && !suppressSeekSync) {
                    MetronomeController.setBpm(this@MainActivity, progress + 30)
                }
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })

        findViewById<SeekBar>(R.id.seek_main_volume).setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser && !suppressSeekSync) {
                    MetronomeController.setVolume(this@MainActivity, progress / 100f)
                }
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })

        val settingsPanel = findViewById<View>(R.id.panel_settings)
        findViewById<View>(R.id.btn_main_settings).setOnClickListener {
            settingsPanel.visibility = if (settingsPanel.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }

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

        findViewById<View>(R.id.btn_save_preset).setOnClickListener { showSavePresetDialog() }
    }

    private fun setupChipRows() {
        val meterRow = findViewById<LinearLayout>(R.id.row_meter_chips)
        meterRow.removeAllViews()
        meterViews.clear()
        for ((idx, m) in COMMON_METERS.withIndex()) {
            val tv = createChip(m.label, weight = 1f, marginStartDp = if (idx > 0) 6 else 0)
            tv.setOnClickListener { MetronomeController.setMeter(this, m.beats, m.unit) }
            meterRow.addView(tv)
            meterViews.add(m to tv)
        }

        val subRow = findViewById<LinearLayout>(R.id.row_sub_chips)
        subRow.removeAllViews()
        subViews.clear()
        for ((idx, s) in Subdivision.entries.withIndex()) {
            val tv = createChip(s.label, weight = 1f, marginStartDp = if (idx > 0) 6 else 0)
            tv.setOnClickListener { MetronomeController.setSubdivision(this, s) }
            subRow.addView(tv)
            subViews.add(s to tv)
        }

        val timerRow = findViewById<LinearLayout>(R.id.row_timer_chips)
        timerRow.removeAllViews()
        timerViews.clear()
        for ((idx, sec) in QUICK_TIMER_SECONDS.withIndex()) {
            val label = if (sec == 0) "∞ 持续" else "${sec / 60}m"
            val tv = createWrapChip(label, marginStartDp = if (idx > 0) 6 else 0)
            tv.setOnClickListener { MetronomeController.setTimerSeconds(this, sec) }
            timerRow.addView(tv)
            timerViews.add(sec to tv)
        }
        val customChip = createWrapChip("自定义", marginStartDp = 6)
        customChip.setOnClickListener { showCustomTimerDialog() }
        timerRow.addView(customChip)
        customTimerChip = customChip

        val soundRow = findViewById<LinearLayout>(R.id.row_sound_chips)
        soundRow.removeAllViews()
        soundViews.clear()
        for ((idx, sp) in SoundProfile.entries.withIndex()) {
            val tv = createChip(sp.shortLabel, weight = 1f, marginStartDp = if (idx > 0) 6 else 0)
            tv.setOnClickListener { MetronomeController.setSoundProfile(this, sp) }
            soundRow.addView(tv)
            soundViews.add(sp to tv)
        }
    }

    private fun createChip(label: String, weight: Float, marginStartDp: Int): TextView =
        TextView(this).apply {
            text = label
            textSize = 12f
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, UiHelper.dp(this@MainActivity, 32), weight).apply {
                if (marginStartDp > 0) marginStart = UiHelper.dp(this@MainActivity, marginStartDp)
            }
        }

    private fun createWrapChip(label: String, marginStartDp: Int): TextView =
        TextView(this).apply {
            text = label
            textSize = 12f
            gravity = Gravity.CENTER
            setPadding(UiHelper.dp(this@MainActivity, 12), 0, UiHelper.dp(this@MainActivity, 12), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                UiHelper.dp(this@MainActivity, 32)
            ).apply {
                if (marginStartDp > 0) marginStart = UiHelper.dp(this@MainActivity, marginStartDp)
            }
        }

    private fun renderState(state: MetronomeState) {
        val beatContainer = findViewById<LinearLayout>(R.id.main_beat_dots)
        UiHelper.renderBeatDots(this, beatContainer, state, dotSizeDp = 34, gapDp = 10) { idx ->
            MetronomeController.cycleBeatLevel(this, idx)
        }

        findViewById<TextView>(R.id.txt_main_bpm).text = "${state.bpm}"

        val countdownTv = findViewById<TextView>(R.id.txt_main_countdown)
        val resetTimerBtn = findViewById<TextView>(R.id.btn_main_reset_timer)
        if (state.timerDurationSec > 0) {
            countdownTv.text = "定时剩余 ${formatCountdown(state.timerRemainingSec)}"
            countdownTv.setTextColor(Color.parseColor("#FFF5A623"))
            resetTimerBtn.visibility =
                if (state.timerRemainingSec < state.timerDurationSec) View.VISIBLE else View.GONE
        } else {
            countdownTv.text = "持续播放 ∞"
            countdownTv.setTextColor(Color.parseColor("#FF9AA3B2"))
            resetTimerBtn.visibility = View.GONE
        }

        val playBtn = findViewById<TextView>(R.id.btn_main_play)
        if (state.isPlaying) {
            playBtn.text = "❚❚  暂停节拍"
            UiHelper.styleButton(this, playBtn, "#CCDA4A47", "#FFF25F5C", 12)
        } else {
            playBtn.text = "▶  开始节拍"
            UiHelper.styleButton(this, playBtn, "#CC2EA043", "#FF3FB950", 12)
        }

        suppressSeekSync = true
        val bpmSeek = findViewById<SeekBar>(R.id.seek_main_bpm)
        val bpmProg = (state.bpm - 30).coerceIn(0, 270)
        if (bpmSeek.progress != bpmProg) bpmSeek.progress = bpmProg

        val volSeek = findViewById<SeekBar>(R.id.seek_main_volume)
        val volPct = (state.volume * 100f).toInt().coerceIn(0, 100)
        if (volSeek.progress != volPct) volSeek.progress = volPct
        findViewById<TextView>(R.id.txt_main_volume).text = "$volPct%"
        suppressSeekSync = false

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
            UiHelper.styleChip(this, tv, sel, accentHex = "#3FB950")
        }
        customTimerChip?.let { chip ->
            val isCustom = state.timerDurationSec > 0 && !matchedQuickTimer
            chip.text = if (isCustom) formatTimerShort(state.timerDurationSec) else "自定义"
            UiHelper.styleChip(this, chip, isCustom, accentHex = "#3FB950")
        }
        for ((sp, tv) in soundViews) {
            UiHelper.styleChip(this, tv, sp == state.soundProfile)
        }

        renderPresetsList(state)

        if (state.timerFinishedSeq != lastFinishedSeq && state.timerFinishedSeq > 0L) {
            lastFinishedSeq = state.timerFinishedSeq
            Toast.makeText(this, "定时练习结束 ✓", Toast.LENGTH_SHORT).show()
        }
    }

    private fun renderPresetsList(state: MetronomeState) {
        val container = findViewById<LinearLayout>(R.id.container_main_presets)
        val tag = state.presets.joinToString("|") {
            "${it.id}:${it.name}:${it.bpm}:${it.beatsPerBar}/${it.beatUnit}:${it.subdivision.stepsPerBeat}:${it.timerSeconds}"
        }
        if (container.tag == tag) return
        container.tag = tag
        container.removeAllViews()

        for ((idx, preset) in state.presets.withIndex()) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(
                    UiHelper.dp(this@MainActivity, 12),
                    UiHelper.dp(this@MainActivity, 9),
                    UiHelper.dp(this@MainActivity, 12),
                    UiHelper.dp(this@MainActivity, 9)
                )
                background = UiHelper.roundedBg("#12FFFFFF", UiHelper.dpF(this@MainActivity, 10), "#1EFFFFFF", UiHelper.dp(this@MainActivity, 1))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (idx > 0) topMargin = UiHelper.dp(this@MainActivity, 6)
                }
                setOnClickListener {
                    MetronomeController.applyPreset(this@MainActivity, preset)
                    Toast.makeText(this@MainActivity, "已切换：${preset.name}", Toast.LENGTH_SHORT).show()
                }
                setOnLongClickListener {
                    confirmDeletePreset(preset)
                    true
                }
            }

            val titleTv = TextView(this).apply {
                text = preset.name
                textSize = 14f
                setTextColor(Color.parseColor("#FFE6E8EC"))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            val timerLabel = if (preset.timerSeconds > 0) " · ${formatTimerShort(preset.timerSeconds)}" else " · ∞"
            val metaTv = TextView(this).apply {
                text = "${preset.bpm} BPM · ${preset.beatsPerBar}/${preset.beatUnit} ${preset.subdivision.shortLabel}$timerLabel"
                textSize = 12f
                setTextColor(Color.parseColor("#FF9AA3B2"))
            }

            row.addView(titleTv)
            row.addView(metaTv)
            container.addView(row)
        }
    }

    private fun showCustomTimerDialog() {
        val edit = EditText(this).apply {
            hint = "输入分钟数（例如 4，填 0 为持续）"
            inputType = InputType.TYPE_CLASS_NUMBER
            setTextColor(Color.parseColor("#FFE6E8EC"))
            setHintTextColor(Color.parseColor("#669AA3B2"))
            val p = UiHelper.dp(this@MainActivity, 14)
            setPadding(p, p, p, p)
        }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("自定义定时（分钟）")
            .setView(edit)
            .setPositiveButton("确定") { _, _ ->
                val mins = edit.text?.toString()?.trim()?.toIntOrNull()
                if (mins != null && mins in 0..120) {
                    MetronomeController.setTimerSeconds(this, mins * 60)
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun showSavePresetDialog() {
        val st = MetronomeController.currentState(this)
        val edit = EditText(this).apply {
            hint = "例如：单击 140"
            setText("${st.bpm} BPM 练习")
            setSelection(text.length)
            setTextColor(Color.parseColor("#FFE6E8EC"))
            setHintTextColor(Color.parseColor("#669AA3B2"))
            val p = UiHelper.dp(this@MainActivity, 14)
            setPadding(p, p, p, p)
        }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("保存当前配置为预设")
            .setView(edit)
            .setPositiveButton("保存") { _, _ ->
                MetronomeController.saveCurrentAsPreset(this, edit.text?.toString().orEmpty())
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun confirmDeletePreset(preset: MetronomePreset) {
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("删除预设")
            .setMessage("确定删除「${preset.name}」吗？")
            .setPositiveButton("删除") { _, _ ->
                MetronomeController.deletePreset(this, preset.id)
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun updateOverlayButton() {
        val btn = findViewById<TextView>(R.id.btn_toggle_overlay)
        val on = store.isOverlayEnabled() && Settings.canDrawOverlays(this)
        btn.text = if (on) "悬浮窗：开" else "悬浮窗：关"
        if (on) {
            UiHelper.styleButton(this, btn, "#333FB950", "#883FB950", 8)
        } else {
            UiHelper.styleButton(this, btn, "#18FFFFFF", "#26FFFFFF", 8)
        }
    }

    private fun setupUpdaterControls() {
        val autoChk = findViewById<CheckBox>(R.id.chk_auto_update)
        val proxyInput = findViewById<EditText>(R.id.input_update_proxy)
        val actionBtn = findViewById<TextView>(R.id.btn_update_action)
        val topBadge = findViewById<TextView>(R.id.btn_main_update)

        UiHelper.styleButton(this, actionBtn, "#18FFFFFF", "#26FFFFFF", 8)

        autoChk.isChecked = store.isAutoUpdateEnabled()
        autoChk.setOnCheckedChangeListener { _, checked ->
            store.setAutoUpdateEnabled(checked)
            if (checked && pendingUpdateInfo != null && readyApkFile == null && !updateBusy) {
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
            UiHelper.styleButton(this, btn, "#443FB950", "#883FB950", 8)
            btn.setTextColor(Color.parseColor("#FFE6E8EC"))
        } else {
            UiHelper.styleButton(this, btn, "#18FFFFFF", "#26FFFFFF", 8)
            btn.setTextColor(Color.parseColor("#FF9AA3B2"))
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
