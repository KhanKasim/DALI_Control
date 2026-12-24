package ru.dalicontrol

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.Context
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Paint
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class MainActivity : Activity() {
    companion object {
        private const val REQUEST_EXPORT_CONFIG = 4101
        private const val REQUEST_IMPORT_CONFIG = 4102
    }
    private val worker = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var watchdogScheduled = false
    @Volatile private var networkTaskRunning = false
    private val watchdogIntervalMs = 5_000L
    private val watchdogRunnable = Runnable { runConnectionWatchdog() }
    private val tx = AtomicInteger(1)
    private lateinit var store: AppConfigStore
    private lateinit var root: LinearLayout
    private var projectorWeb: android.webkit.WebView? = null
    private lateinit var log: TextView
    private val lamps = mutableListOf<LampConfig>()
    private val groups = mutableListOf<GroupConfig>()
    private val relays = mutableListOf<RelayConfig>()
    private val scenes = mutableListOf<SceneConfig>()
    private val statuses = mutableMapOf<String, Boolean>()
    private val lampFaults = mutableMapOf<String, String>()
    private val relayStatuses = mutableMapOf<Int, Boolean>()
    private val lampLevels = mutableMapOf<String, Int>()
    private var activeSceneId: String? = null
    private val activeGroupOperations = mutableSetOf<String>()
    private var currentScreen = "home"
    private var connectionState: Boolean? = null
    private var connectionStatusText: TextView? = null
    private var clockText: TextView? = null
    private var wifiStatusView: WifiStatusView? = null
    private var batteryStatusView: BatteryStatusView? = null

    private val topInfoRunnable = object : Runnable {
        override fun run() {
            clockText?.text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
            wifiStatusView?.setConnected(isWifiConnected())
            updateBatteryStatus()
            mainHandler.postDelayed(this, 1_000L)
        }
    }

    private fun updateBatteryStatus() {
        val battery = registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = battery?.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, -1) ?: -1
        val status = battery?.getIntExtra(android.os.BatteryManager.EXTRA_STATUS, -1) ?: -1
        val percent = if (level >= 0 && scale > 0) (level * 100 / scale).coerceIn(0, 100) else -1
        val charging = status == android.os.BatteryManager.BATTERY_STATUS_CHARGING ||
            status == android.os.BatteryManager.BATTERY_STATUS_FULL
        batteryStatusView?.setBattery(percent, charging)
    }

    private fun isWifiConnected(): Boolean {
        val manager = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = manager.activeNetwork ?: return false
        val capabilities = manager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    private inner class WifiStatusView : View(this@MainActivity) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var connected = false
        fun setConnected(value: Boolean) { if (connected != value) { connected = value; invalidate() } }
        override fun onDraw(canvas: android.graphics.Canvas) {
            super.onDraw(canvas)
            paint.color = (if (connected) 0xFFF5A93C.toInt() else 0xFFD8DBE2.toInt())
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = dp(2).toFloat()
            paint.strokeCap = Paint.Cap.ROUND
            val cx = width / 2f
            val cy = height * 0.50f
            val r = minOf(width, height) * 0.40f
            val path = Path().apply {
                moveTo(cx - r, cy - r * 0.42f); quadTo(cx, cy - r * 1.28f, cx + r, cy - r * 0.42f)
                moveTo(cx - r * 0.65f, cy - r * 0.05f); quadTo(cx, cy - r * 0.72f, cx + r * 0.65f, cy - r * 0.05f)
                moveTo(cx - r * 0.29f, cy + r * 0.25f); quadTo(cx, cy - r * 0.10f, cx + r * 0.29f, cy + r * 0.25f)
            }
            canvas.drawPath(path, paint)
            paint.style = Paint.Style.FILL
            canvas.drawCircle(cx, cy + r * 0.43f, dp(2).toFloat(), paint)
        }
    }

    private inner class BatteryStatusView : View(this@MainActivity) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var level = -1
        private var charging = false
        fun setBattery(value: Int, isCharging: Boolean) {
            if (level != value || charging != isCharging) {
                level = value
                charging = isCharging
                contentDescription = if (level >= 0) "Батарея: $level%${if (charging) ", зарядка" else ""}" else "Состояние батареи"
                invalidate()
            }
        }
        override fun onDraw(canvas: android.graphics.Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            val body = RectF(w * 0.12f, h * 0.23f, w * 0.83f, h * 0.77f)
            paint.color = 0xFFD8DBE2.toInt()
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = dp(1.7f).toFloat()
            canvas.drawRoundRect(body, dp(2).toFloat(), dp(2).toFloat(), paint)
            paint.style = Paint.Style.FILL
            canvas.drawRoundRect(RectF(w * 0.84f, h * 0.39f, w * 0.94f, h * 0.61f), dp(1).toFloat(), dp(1).toFloat(), paint)
            if (level >= 0) {
                val inset = dp(2).toFloat()
                val fillRight = body.left + inset + (body.width() - inset * 2f) * level / 100f
                paint.color = 0xFFD8DBE2.toInt()
                canvas.drawRoundRect(RectF(body.left + inset, body.top + inset, fillRight.coerceAtLeast(body.left + inset), body.bottom - inset), dp(1).toFloat(), dp(1).toFloat(), paint)
            }
            if (charging) {
                paint.color = 0xFFD8DBE2.toInt()
                val bolt = Path().apply {
                    moveTo(w * 0.56f, h * 0.27f)
                    lineTo(w * 0.39f, h * 0.53f)
                    lineTo(w * 0.51f, h * 0.53f)
                    lineTo(w * 0.44f, h * 0.73f)
                    lineTo(w * 0.65f, h * 0.46f)
                    lineTo(w * 0.53f, h * 0.46f)
                    close()
                }
                canvas.drawPath(bolt, paint)
            }
        }
    }

    private fun applyImmersiveMode() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        )
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyImmersiveMode()
    }

    override fun onResume() {
        super.onResume()
        applyImmersiveMode()
        if (clockText != null) { mainHandler.removeCallbacks(topInfoRunnable); mainHandler.post(topInfoRunnable) }
    }

    override fun onPause() {
        mainHandler.removeCallbacks(topInfoRunnable)
        super.onPause()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyImmersiveMode()
        store = AppConfigStore(this)
        lamps.addAll(store.loadLamps())
        groups.addAll(store.loadGroups())
        relays.addAll(store.loadRelays())
        scenes.addAll(store.loadScenes())
        // Однократный сброс старых отметок: после обновления на Пульте сначала только «ВСЕ».
        val homeMigration = getSharedPreferences("dali_home_migration", MODE_PRIVATE)
        if (!homeMigration.getBoolean("selection_reset_v1_0_2", false)) {
            lamps.indices.forEach { i -> lamps[i] = lamps[i].copy(showOnHome = false) }
            groups.indices.forEach { i -> groups[i] = groups[i].copy(showOnHome = false) }
            relays.indices.forEach { i -> relays[i] = relays[i].copy(showOnHome = false) }
            store.save(lamps, groups, relays, scenes)
            homeMigration.edit().putBoolean("selection_reset_v1_0_2", true).apply()
        }
        log = TextView(this).apply {
            text = "Журнал DALI Control готов."
            textSize = 13f
            setTextColor(0xFFD8DBE2.toInt())
            setTextIsSelectable(true)
        }
        showHome()
        refreshRelayStatuses()
        mainHandler.postDelayed({
            restoreSavedStates()
            refreshLampStatuses()
        }, 5_000L)
    }

    private fun saveRestoreSnapshot() {
        val prefs = getSharedPreferences("dali_restore", MODE_PRIVATE)
        val lampJson = try { org.json.JSONObject(prefs.getString("lamp_levels", "{}") ?: "{}") }
            catch (_: Exception) { org.json.JSONObject() }
        val relayJson = try { org.json.JSONObject(prefs.getString("relay_states", "{}") ?: "{}") }
            catch (_: Exception) { org.json.JSONObject() }
        lampLevels.forEach { (key, level) -> lampJson.put(key, level) }
        relayStatuses.forEach { (index, on) -> relayJson.put(index.toString(), on) }
        getSharedPreferences("dali_restore", MODE_PRIVATE).edit()
            .putString("lamp_levels", lampJson.toString())
            .putString("relay_states", relayJson.toString())
            .apply()
    }

    private fun restoreSavedStates() {
        if (isFinishing || isDestroyed) return
        val prefs = getSharedPreferences("dali_restore", MODE_PRIVATE)
        val lampJson = try { org.json.JSONObject(prefs.getString("lamp_levels", "{}") ?: "{}") }
            catch (_: Exception) { org.json.JSONObject() }
        val relayJson = try { org.json.JSONObject(prefs.getString("relay_states", "{}") ?: "{}") }
            catch (_: Exception) { org.json.JSONObject() }

        val savedLamps = lamps.mapNotNull { lamp ->
            if (lampJson.has(lamp.key)) {
                val level = lampJson.optInt(lamp.key, -1)
                if (level in listOf(0, 25, 50, 75, 100)) lamp to level else null
            } else null
        }
        val savedRelays = (1..4).mapNotNull { index ->
            if (relayJson.has(index.toString())) index to relayJson.optBoolean(index.toString()) else null
        }
        if (savedLamps.isEmpty() && savedRelays.isEmpty()) {
            append("Автовосстановление: сохранённых состояний пока нет.")
            return
        }
        append("Автовосстановление: через 5 секунд после запуска восстановление ${savedLamps.size} светильников и ${savedRelays.size} реле.")
        savedLamps.forEach { (lamp, level) -> setLampBrightness(lamp, if (level == 0) -1 else level) }
        savedRelays.forEach { (index, on) -> setRelay(index, on) }
    }

    private fun connectionStatusSpannable(): CharSequence {
        val prefix = "MEAN WELL DCL-02  ·  Modbus TCP  ·  "
        val state = when (connectionState) {
            true -> "● онлайн"
            false -> "● нет связи"
            null -> "● ожидание связи"
        }
        val text = SpannableString(prefix + state)
        text.setSpan(ForegroundColorSpan(0xFF949AA3.toInt()), 0, prefix.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val stateColor = if (connectionState == false) 0xFFD8DBE2.toInt() else 0xFFF5A93C.toInt()
        text.setSpan(ForegroundColorSpan(stateColor), prefix.length, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return text
    }
    private fun baseScreen(titleText: String, backToHome: Boolean = false, addAction: (() -> Unit)? = null): LinearLayout {
        projectorWeb?.apply { stopLoading(); (parent as? ViewGroup)?.removeView(this); destroy() }
        projectorWeb = null
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(10))
            setBackgroundColor(0xFF171920.toInt())
        }
        fun statusLine() {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val status = TextView(this).apply {
                text = connectionStatusSpannable()
                textSize = 15f
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(2), dp(4), 0, dp(4))
                gravity = Gravity.CENTER_VERTICAL
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            connectionStatusText = status
            row.addView(status, LinearLayout.LayoutParams(0, dp(30), 1f))

            val wifi = WifiStatusView().apply { contentDescription = "Состояние Wi-Fi" }
            wifiStatusView = wifi
            row.addView(wifi, LinearLayout.LayoutParams(dp(24), dp(30)).apply {
                leftMargin = dp(10)
                rightMargin = dp(8)
            })

            val battery = BatteryStatusView()
            batteryStatusView = battery
            row.addView(battery, LinearLayout.LayoutParams(dp(34), dp(30)).apply {
                leftMargin = dp(8)
                rightMargin = dp(8)
            })

            val clock = TextView(this@MainActivity).apply {
                text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
                textSize = 15f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(0xFFD8DBE2.toInt())
                gravity = Gravity.CENTER_VERTICAL
            }
            clockText = clock
            row.addView(clock, LinearLayout.LayoutParams(-2, dp(30)))
            updateBatteryStatus()

            root.addView(row, LinearLayout.LayoutParams(-1, dp(34)).apply {
                bottomMargin = dp(5)
            })
            mainHandler.removeCallbacks(topInfoRunnable)
            mainHandler.post(topInfoRunnable)
        }
        statusLine()
        val tabs = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val destinations = listOf(
            "Свет" to "home",
            "Медиацентр" to "mediaCenter",
            "Проектор" to "projector",
            "Настройки" to "service"
        )
        destinations.forEach { (caption, target) ->
            val selected = when (target) {
                "service" -> currentScreen in setOf("service", "serviceSubmenu", "network", "connection", "configuration", "lamps", "groups", "scenes", "relays", "journal", "diagnostics", "mediaCenterSettings", "projectorSettings")
                else -> currentScreen == target
            }
            val tab = Button(this).apply {
                text = caption
                isAllCaps = false
                textSize = 35f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(if (selected) 0xFF181A20.toInt() else 0xFFD8DBE2.toInt())
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(if (selected) 0xFFF5A93C.toInt() else 0xFF242830.toInt())
                    cornerRadius = dp(13).toFloat()
                    setStroke(1, if (selected) 0xFFF5A93C.toInt() else 0xFF3E4450.toInt())
                }
                minHeight = dp(48)
                gravity = Gravity.CENTER
                includeFontPadding = false
                setPadding(dp(8), 0, dp(8), 0)
                setOnClickListener {
                    when (target) {
                        "home" -> showHome()
                        "mediaCenter" -> showMediaCenter()
                        "projector" -> showProjector()
                        "service" -> showServiceMenu()
                    }
                }
            }
            val tabWeight = 1f
            tabs.addView(tab, LinearLayout.LayoutParams(0, dp(48), tabWeight).apply {
                leftMargin = dp(3); rightMargin = dp(3)
            })
        }
        if (addAction != null) tabs.addView(actionButton("+") { addAction() }, LinearLayout.LayoutParams(dp(54), dp(44)).apply { leftMargin = dp(6) })
        root.addView(tabs, LinearLayout.LayoutParams(-1, dp(52)))
        setContentView(root)
        return root
    }

    private fun card(parent: LinearLayout, fixedHeight: Boolean = false, minHeightDp: Int = 0, verticalPaddingDp: Int = 14, fixedHeightDp: Int = 118, bottomMarginDp: Int = if (fixedHeight) 8 else 12, backgroundColor: Int = 0xFF242830.toInt(), borderColor: Int = 0xFF3E4450.toInt(), content: (LinearLayout) -> Unit) {
        val block = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(verticalPaddingDp), dp(18), dp(verticalPaddingDp))
            if (minHeightDp > 0) minimumHeight = dp(minHeightDp)
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(backgroundColor)
                cornerRadius = dp(16).toFloat()
                setStroke(1, borderColor)
            }
        }
        content(block)
        parent.addView(block, LinearLayout.LayoutParams(-1, if (fixedHeight) dp(fixedHeightDp) else -2).apply { bottomMargin = dp(bottomMarginDp) })
    }

    private fun addScroll(parent: LinearLayout): LinearLayout {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(12), 0, dp(10))
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(content)
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(scroll, LinearLayout.LayoutParams(-1, -1))
        parent.addView(row, LinearLayout.LayoutParams(-1, 0, 1f))
        return content
    }

    // Two-column settings grid: six cards vertically in each column, then horizontal scrolling.
    private fun addHorizontalGrid(parent: LinearLayout, itemCount: Int): List<LinearLayout> {
        val columnsCount = maxOf(1, (itemCount + 5) / 6)
        val availableWidth = resources.displayMetrics.widthPixels - dp(36) - dp(12)
        val columnWidth = maxOf(dp(260), availableWidth / 2)
        val columns = mutableListOf<LinearLayout>()
        val strip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(12), 0, dp(10))
        }
        repeat(columnsCount) {
            val column = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, 0, dp(12), 0)
            }
            columns.add(column)
            strip.addView(column, LinearLayout.LayoutParams(columnWidth, -1))
        }
        val horizontalScroll = HorizontalScrollView(this).apply {
            isFillViewport = false
            isHorizontalScrollBarEnabled = true
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            addView(strip, ViewGroup.LayoutParams(-2, -1))
        }
        parent.addView(horizontalScroll, LinearLayout.LayoutParams(-1, 0, 1f))
        return columns
    }

    // Height is calculated so six settings tiles fit in the visible vertical area.
    private fun settingsTileHeightDp(): Int {
        val density = resources.displayMetrics.density
        val screenHeightDp = (resources.displayMetrics.heightPixels / density).toInt()
        // Root padding, status line, top tabs, grid padding and six card bottom margins.
        val fixedChromeDp = 183
        return ((screenHeightDp - fixedChromeDp) / 6).coerceAtLeast(82)
    }

    // One base cell for the 5x8 home grid; the three zones use 1, 2 and 2 columns.
    private fun homeGridCellHeightDp(): Int {
        val density = resources.displayMetrics.density
        val screenHeightDp = (resources.displayMetrics.heightPixels / density).toInt()
        // Root padding, status line, tabs and workspace top inset.
        return ((screenHeightDp - 125) / 8).coerceAtLeast(42)
    }

    private fun section(parent: LinearLayout, text: String) {
        parent.addView(TextView(this).apply {
            this.text = text
            textSize = 20f
            setTextColor(0xFFF5A93C.toInt())
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(14), 0, dp(7))
        })
    }

    private fun label(parent: LinearLayout, text: String, size: Float = 14f) {
        parent.addView(TextView(this).apply {
            this.text = text
            textSize = size
            setTextColor(0xFFD8DBE2.toInt())
            setPadding(0, dp(4), 0, dp(4))
        })
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()
    private fun dp(value: Float): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun actionButton(text: String, action: () -> Unit): Button =
        Button(this).apply {
            this.text = text
            isAllCaps = false
            textSize = 13f
            setTextColor(0xFFD8DBE2.toInt())
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0xFF2F343D.toInt())
                cornerRadius = dp(9).toFloat()
                setStroke(1, 0xFF3E4450.toInt())
            }
            setPadding(dp(12), dp(8), dp(12), dp(8))
            minHeight = dp(44)
            setOnClickListener { action() }
        }

    private fun showHome() {
        currentScreen = "home"
        val page = baseScreen("СВЕТ")
        val cellHeight = homeGridCellHeightDp()
        val doubleTileHeight = cellHeight * 2 - 4
        val workspace = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
            setPadding(0, dp(12), 0, 0)
        }
        page.addView(workspace, LinearLayout.LayoutParams(-1, 0, 1f))
        val zone1 = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(6), 0, dp(12), 0) }
        val zone2 = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, dp(12), 0) }
        val zone3 = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, dp(4), 0) }
        workspace.addView(zone1, LinearLayout.LayoutParams(0, -1, 1f))
        workspace.addView(dashedDivider(), LinearLayout.LayoutParams(dp(2), -1))
        workspace.addView(zone2, LinearLayout.LayoutParams(0, -1, 2f))
        workspace.addView(dashedDivider(), LinearLayout.LayoutParams(dp(2), -1))
        workspace.addView(zone3, LinearLayout.LayoutParams(0, -1, 2f))

        card(zone1, fixedHeight = true, fixedHeightDp = doubleTileHeight, verticalPaddingDp = 4, bottomMarginDp = 4, backgroundColor = 0xFF292E38.toInt(), borderColor = 0xFF454C58.toInt()) { block ->
            label(block, "ВСЕ", 20f)
            val allLevel = lamps.mapNotNull { lampLevels[it.key] }.distinct().singleOrNull()
            addVerticalDimmingControls(block, allLevel) { level ->
                val all = GroupConfig("system:all", "ВСЕ", true, lamps.map { it.key }.toSet())
                lamps.forEach { lamp -> lampLevels[lamp.key] = level }
                saveRestoreSnapshot()
                setGroupBrightness(all, if (level == 0) -1 else level)
                // CTRL-001: «ВСЕ» also controls every relay; below 50% OFF, 50% and above ON.
                setAllRelays(level >= 50)
            }
        }
        if (scenes.any { it.showOnHome }) {
            zone1.addView(dashedHorizontalDivider(), LinearLayout.LayoutParams(-1, dp(2)).apply {
                topMargin = dp(4)
                bottomMargin = dp(8)
            })
        }
        scenes.filter { it.showOnHome }.forEach { scene ->
            card(zone1, fixedHeight = true, fixedHeightDp = cellHeight, verticalPaddingDp = 4, bottomMarginDp = 4, backgroundColor = 0xFF292E38.toInt(), borderColor = 0xFF454C58.toInt()) { block ->
                block.addView(
                    stateButton(scene.name, activeSceneId == scene.id, fontSize = 13f) { activateScene(scene) },
                    LinearLayout.LayoutParams(-1, dp(cellHeight - 8))
                )
            }
        }
        val groupColumns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.TOP }
        val leftGroups = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val rightGroups = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        groupColumns.addView(leftGroups, LinearLayout.LayoutParams(0, -1, 1f).apply { rightMargin = dp(8) })
        groupColumns.addView(rightGroups, LinearLayout.LayoutParams(0, -1, 1f).apply { leftMargin = dp(8) })
        zone2.addView(groupColumns)
        val visibleGroups = groups.filter { it.showOnHome }
        visibleGroups.forEachIndexed { index, group ->
            val target = if (index % 2 == 0) leftGroups else rightGroups
            val members = lamps.filter { it.key in group.lampKeys }
            card(target, fixedHeight = true, fixedHeightDp = doubleTileHeight, verticalPaddingDp = 4, bottomMarginDp = 4, backgroundColor = 0xFF292E38.toInt(), borderColor = 0xFF454C58.toInt()) { block ->
                label(block, group.name, 18f)
                val selectedLevel = members.mapNotNull { lampLevels[it.key] }.distinct().singleOrNull()
                addVerticalDimmingControls(block, selectedLevel) { level ->
                    members.forEach { lamp -> lampLevels[lamp.key] = level }
                    saveRestoreSnapshot()
                    setGroupBrightness(group, if (level == 0) -1 else level)
                }
            }
        }

        val rightColumns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.TOP }
        val relayColumn = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val lampColumn = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        rightColumns.addView(relayColumn, LinearLayout.LayoutParams(0, -1, 0.50f).apply { rightMargin = dp(7) })
        rightColumns.addView(lampColumn, LinearLayout.LayoutParams(0, -1, 0.50f).apply { leftMargin = dp(7) })
        zone3.addView(rightColumns)
        relays.filter { it.showOnHome }.sortedBy { it.index }.forEach { relay ->
            card(relayColumn, fixedHeight = true, fixedHeightDp = doubleTileHeight, verticalPaddingDp = 3, bottomMarginDp = 4, backgroundColor = 0xFF292E38.toInt(), borderColor = 0xFF454C58.toInt()) { block ->
                label(block, relayDisplayName(relay), 18f)
                val state = relayStatuses[relay.index]
                val offButton = stateButton("ВЫКЛ", state == false, 0xFFF5A93C.toInt()) { setRelay(relay.index, false) }
                val onButton = stateButton("ВКЛ", state == true, 0xFFF5A93C.toInt()) { setRelay(relay.index, true) }
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                row.addView(offButton, LinearLayout.LayoutParams(0, dp(40), 1f).apply { rightMargin = dp(3) })
                row.addView(onButton, LinearLayout.LayoutParams(0, dp(40), 1f).apply { leftMargin = dp(3) })
                // Keep the existing button widths, make each button square, and anchor the row at the tile bottom.
                block.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
                block.addView(row, LinearLayout.LayoutParams(-1, -2))
                row.post {
                    val offParams = offButton.layoutParams
                    val onParams = onButton.layoutParams
                    val squareHeight = maxOf(offButton.width, onButton.width)
                    if (squareHeight > 0) {
                        offParams.height = squareHeight
                        onParams.height = squareHeight
                        offButton.layoutParams = offParams
                        onButton.layoutParams = onParams
                        row.layoutParams = row.layoutParams.apply { height = squareHeight }
                    }
                }
            }
        }
        lamps.filter { it.showOnHome }.sortedWith(compareBy<LampConfig> { it.bus }.thenBy { it.address }).forEach { lamp ->
            card(lampColumn, fixedHeight = true, fixedHeightDp = cellHeight - 4, verticalPaddingDp = 3, bottomMarginDp = 4, backgroundColor = 0xFF292E38.toInt(), borderColor = 0xFF454C58.toInt()) { block ->
                label(block, "Светильник ${lamp.label}", 15f)
                addCompactDimmingControls(block, lamp) { level ->
                    lampLevels[lamp.key] = level
                    saveRestoreSnapshot()
                    setLampBrightness(lamp, if (level == 0) -1 else level)
                }
            }
        }
    }

    private fun dashedHorizontalDivider(): View = object : View(this) {
        private val paint = android.graphics.Paint(1).apply {
            color = 0xFF565C66.toInt()
            strokeWidth = dp(2).toFloat()
            pathEffect = android.graphics.DashPathEffect(floatArrayOf(dp(7).toFloat(), dp(7).toFloat()), 0f)
        }
        override fun onDraw(canvas: android.graphics.Canvas) {
            super.onDraw(canvas)
            val y = height / 2f
            canvas.drawLine(0f, y, width.toFloat(), y, paint)
        }
    }

    private fun dashedDivider(): View = object : View(this) {
        private val paint = android.graphics.Paint(1).apply {
            color = 0xFF565C66.toInt()
            strokeWidth = dp(2).toFloat()
            pathEffect = android.graphics.DashPathEffect(floatArrayOf(dp(7).toFloat(), dp(7).toFloat()), 0f)
        }
        override fun onDraw(canvas: android.graphics.Canvas) {
            super.onDraw(canvas)
            val x = width / 2f
            canvas.drawLine(x, 0f, x, height.toFloat(), paint)
        }
    }

    private fun addVerticalDimmingControls(parent: LinearLayout, selected: Int? = null, action: (Int) -> Unit) {
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            weightSum = 2f
        }
        val rows = listOf(
            listOf("ВКЛ" to 100, "ВЫКЛ" to 0),
            listOf("25%" to 25, "50%" to 50, "75%" to 75)
        )
        rows.forEachIndexed { rowIndex, values ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            values.forEachIndexed { index, (caption, level) ->
                row.addView(
                    stateButton(caption, selected == level, 0xFFF5A93C.toInt(), minHeightDp = 34) { action(level) },
                    LinearLayout.LayoutParams(0, -1, 1f).apply {
                        if (index > 0) leftMargin = dp(3)
                        if (index < values.lastIndex) rightMargin = dp(3)
                    }
                )
            }
            controls.addView(row, LinearLayout.LayoutParams(-1, 0, 1f).apply {
                if (rowIndex > 0) topMargin = dp(3)
            })
        }
        parent.addView(controls, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    private fun addCompactDimmingControls(parent: LinearLayout, lamp: LampConfig, action: (Int) -> Unit) {
        val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        listOf("ВЫКЛ" to 0, "25%" to 25, "50%" to 50, "75%" to 75, "ВКЛ" to 100).forEach { (caption, level) ->
            controls.addView(stateButton(caption, lampLevels[lamp.key] == level, 0xFFF5A93C.toInt(), fontSize = 11f) { action(level) },
                LinearLayout.LayoutParams(0, dp(30), 1f).apply { leftMargin = dp(1); rightMargin = dp(1) })
        }
        parent.addView(controls)
    }

    private fun addDimmingControls(parent: LinearLayout, selectedLevel: Int? = null, action: (Int) -> Unit) {
        val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        listOf("ВЫКЛ" to -1, "25%" to 25, "50%" to 50, "75%" to 75, "ВКЛ" to 100).forEach { (caption, value) ->
            val selected = if (value == -1) selectedLevel == 0 else selectedLevel == value
            controls.addView(stateButton(caption, selected) { action(value) },
                LinearLayout.LayoutParams(0, dp(30), 1f).apply { leftMargin = dp(3); rightMargin = dp(3) })
        }
        parent.addView(controls)
    }

    private fun stateButton(text: String, active: Boolean, activeColor: Int = 0xFFF5A93C.toInt(), inactiveColor: Int = 0xFF2F343D.toInt(), fontSize: Float = 14f, minHeightDp: Int = 42, action: () -> Unit): Button =
        Button(this).apply {
            this.text = text
            isAllCaps = false
            textSize = fontSize
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(if (active) 0xFF181A20.toInt() else 0xFFD8DBE2.toInt())
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(if (active) activeColor else inactiveColor)
                cornerRadius = dp(12).toFloat()
                setStroke(1, if (active) activeColor else 0xFF3E4450.toInt())
            }
            minHeight = dp(minHeightDp)
            setPadding(dp(2), dp(4), dp(2), dp(4))
            setOnClickListener { action() }
        }

    private fun requestServiceAccess() {
        val security = getSharedPreferences("dali_security", MODE_PRIVATE)
        // Если запись защиты неполная (например, после сбоя сохранения), не оставляем
        // пользователя без доступа к настройкам — предлагаем создать пароль заново.
        if (!security.contains("password_hash") || !security.contains("password_salt")) {
            showPasswordSetup()
            return
        }
        val input = EditText(this).apply {
            inputType = 129
            hint = "Пароль"
            setSingleLine(true)
        }
        AlertDialog.Builder(this)
            .setTitle("Доступ к настройкам")
            .setMessage("Введите пароль сервисного меню.")
            .setView(input)
            .setNegativeButton("Отмена", null)
            .setNeutralButton("Забыли пароль?") { _, _ ->
                AlertDialog.Builder(this)
                    .setTitle("Сброс пароля")
                    .setMessage("Локальная защита будет сброшена. После этого потребуется создать новый пароль.")
                    .setNegativeButton("Отмена", null)
                    .setPositiveButton("Сбросить") { _, _ ->
                        security.edit().clear().apply()
                        showPasswordSetup()
                    }
                    .show()
            }
            .setPositiveButton("Войти") { _, _ ->
                if (verifyPassword(input.text.toString())) {
                    showProtectedServiceMenu()
                } else {
                    toast("Неверный пароль. Можно повторить вход или воспользоваться восстановлением доступа.")
                    requestServiceAccess()
                }
            }
            .show()
    }

    private fun showPasswordSetup() {
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 8, 24, 0) }
        val first = EditText(this).apply { inputType = 129; hint = "Новый пароль"; setSingleLine(true) }
        val second = EditText(this).apply { inputType = 129; hint = "Повторите пароль"; setSingleLine(true) }
        panel.addView(first); panel.addView(second)
        AlertDialog.Builder(this).setTitle("Создание пароля")
            .setMessage("Задайте пароль для сервисного меню (не менее 4 символов).")
            .setView(panel).setNegativeButton("Отмена", null)
            .setPositiveButton("Сохранить") { _, _ ->
                val a = first.text.toString(); val b = second.text.toString()
                if (a.length < 4) toast("Пароль должен содержать не менее 4 символов.")
                else if (a != b) toast("Пароли не совпадают.")
                else { savePassword(a); toast("Пароль сохранён."); showProtectedServiceMenu() }
            }.show()
    }

    private fun showPasswordChange() {
        val current = EditText(this).apply { inputType = 129; hint = "Текущий пароль"; setSingleLine(true) }
        AlertDialog.Builder(this).setTitle("Смена пароля").setView(current)
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Продолжить") { _, _ ->
                if (verifyPassword(current.text.toString())) showPasswordSetup() else toast("Неверный текущий пароль.")
            }.show()
    }

    private fun savePassword(password: String) {
        val salt = ByteArray(16).also { java.security.SecureRandom().nextBytes(it) }
        val spec = javax.crypto.spec.PBEKeySpec(password.toCharArray(), salt, 120000, 256)
        val hash = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        spec.clearPassword()
        getSharedPreferences("dali_security", MODE_PRIVATE).edit()
            .putString("password_salt", android.util.Base64.encodeToString(salt, android.util.Base64.NO_WRAP))
            .putString("password_hash", android.util.Base64.encodeToString(hash, android.util.Base64.NO_WRAP)).apply()
    }

    private fun verifyPassword(password: String): Boolean {
        val prefs = getSharedPreferences("dali_security", MODE_PRIVATE)
        val saltText = prefs.getString("password_salt", null) ?: return false
        val hashText = prefs.getString("password_hash", null) ?: return false
        return try {
            val salt = android.util.Base64.decode(saltText, android.util.Base64.NO_WRAP)
            val expected = android.util.Base64.decode(hashText, android.util.Base64.NO_WRAP)
            val spec = javax.crypto.spec.PBEKeySpec(password.toCharArray(), salt, 120000, 256)
            val actual = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            spec.clearPassword()
            java.security.MessageDigest.isEqual(expected, actual)
        } catch (_: Exception) { false }
    }

    private fun showMediaCenter() {
        showDevicePlaceholder(
            screen = "mediaCenter",
            title = "МЕДИАЦЕНТР",
            message = "Раздел подготовлен. Содержимое и подключение будут настроены позже.",
            backToNetwork = false
        )
    }

    private fun projectorUrl(): String = "http://${store.projectorHost()}:${store.projectorPort()}/"

    private fun showProjector() {
        currentScreen = "projector"
        val page = baseScreen("ПРОЕКТОР", true)
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val state = TextView(this).apply { text = "Загрузка…"; setTextColor(0xFFD8DBE2.toInt()) }
        bar.addView(state, LinearLayout.LayoutParams(0, dp(40), 1f))
        val frame = FrameLayout(this)
        val web = android.webkit.WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            webChromeClient = android.webkit.WebChromeClient()
            var failed = false
            webViewClient = object : android.webkit.WebViewClient() {
                override fun shouldOverrideUrlLoading(view: android.webkit.WebView, request: android.webkit.WebResourceRequest): Boolean {
                    val uri = request.url
                    return uri.scheme != "http" || uri.host != store.projectorHost() || (if (uri.port == -1) 80 else uri.port) != store.projectorPort()
                }
                override fun onPageStarted(view: android.webkit.WebView, url: String, favicon: android.graphics.Bitmap?) {
                    failed = false; state.text = "Загрузка…"
                }
                override fun onPageFinished(view: android.webkit.WebView, url: String) {
                    if (!failed) state.text = "Веб-интерфейс загружен"
                }
                override fun onReceivedError(view: android.webkit.WebView, request: android.webkit.WebResourceRequest, error: android.webkit.WebResourceError) {
                    if (request.isForMainFrame) { failed = true; state.text = "Проектор недоступен — нажмите ПОВТОРИТЬ" }
                }
                override fun onReceivedHttpError(view: android.webkit.WebView, request: android.webkit.WebResourceRequest, response: android.webkit.WebResourceResponse) {
                    if (request.isForMainFrame && response.statusCode >= 500) { failed = true; state.text = "Ошибка проектора: ${response.statusCode}" }
                }
            }
        }
        projectorWeb = web
        bar.addView(actionButton("ОБНОВИТЬ") { web.loadUrl(projectorUrl()) }, LinearLayout.LayoutParams(dp(160), dp(40)))
        bar.addView(actionButton("ПОВТОРИТЬ") { web.loadUrl(projectorUrl()) }, LinearLayout.LayoutParams(dp(160), dp(40)))
        page.addView(bar)
        frame.addView(web, FrameLayout.LayoutParams(-1, -1))
        page.addView(frame, LinearLayout.LayoutParams(-1, 0, 1f))
        web.loadUrl(projectorUrl())
    }

    private fun showMediaCenterSettings() {
        showDevicePlaceholder(
            screen = "mediaCenterSettings",
            title = "НАСТРОЙКА МЕДИАЦЕНТРА",
            message = "Параметры подключения будут добавлены после согласования.",
            backToNetwork = true
        )
    }

    private fun showProjectorSettings() {
        currentScreen = "projectorSettings"
        val page = baseScreen("НАСТРОЙКА ПРОЕКТОРА", true)
        val content = addScroll(page)
        card(content) { block ->
            section(block, "Проектор")
            val host = EditText(this).apply { setText(store.projectorHost()); hint = "IP-адрес"; setTextColor(0xFFFFFFFF.toInt()); inputType = android.text.InputType.TYPE_CLASS_PHONE }
            val port = EditText(this).apply { setText(store.projectorPort().toString()); hint = "Порт"; setTextColor(0xFFFFFFFF.toInt()); inputType = android.text.InputType.TYPE_CLASS_NUMBER }
            block.addView(host, LinearLayout.LayoutParams(-1, dp(48)))
            block.addView(port, LinearLayout.LayoutParams(-1, dp(48)))
            block.addView(actionButton("СОХРАНИТЬ") {
                val h = host.text.toString().trim(); val p = port.text.toString().toIntOrNull()
                if (!store.validProjectorHost(h) || p == null || p !in 1..65535) {
                    Toast.makeText(this, "Проверьте IP и порт", Toast.LENGTH_SHORT).show()
                } else {
                    store.saveProjector(h, p)
                    Toast.makeText(this, "Настройки проектора сохранены", Toast.LENGTH_SHORT).show()
                }
            }, LinearLayout.LayoutParams(-1, dp(48)))
            block.addView(actionButton("ОТКРЫТЬ ПРОЕКТОР") { showProjector() }, LinearLayout.LayoutParams(-1, dp(48)))
        }
    }

    private fun showDevicePlaceholder(screen: String, title: String, message: String, backToNetwork: Boolean) {
        currentScreen = screen
        val page = baseScreen(title, true)
        val content = addScroll(page)
        card(content) { block ->
            section(block, title)
            label(block, message, 16f)
            if (backToNetwork) {
                block.addView(actionButton("НАЗАД К СЕТИ") { showNetworkMenu() },
                    LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(12) })
            }
        }
    }

    private fun showServiceMenu() {
        currentScreen = "service"
        val page = baseScreen("НАСТРОЙКИ")
        val content = addScroll(page)

        card(content) { block ->
            val tools = listOf(
                "Светильники" to { showLampTable() },
                "Группы" to { showGroupTable() },
                "Реле" to { showRelays() },
                "Сцены" to { showScenes() },
                "Сервисное меню" to { requestServiceAccess() }
            )
            tools.forEach { (caption, action) ->
                block.addView(actionButton(caption.uppercase()) { action() },
                    LinearLayout.LayoutParams(-1, dp(48)).apply { bottomMargin = dp(7) })
            }
        }

        card(content) { block ->
            section(block, "Контроллер")
            settingRow(block, "Модель", "Mean Well DCL-02")
            settingRow(block, "Версия прошивки", "—")
            settingRow(block, "Период опроса", "По запросу")
        }
    }

    private fun showNetworkMenu() {
        currentScreen = "network"
        val page = baseScreen("СЕТЬ", true)
        val content = addScroll(page)
        card(content) { block ->
            section(block, "Сетевые устройства")
            val tools = listOf(
                "Свет" to { showConnection() },
                "Медиацентр" to { showMediaCenterSettings() },
                "Проектор" to { showProjectorSettings() }
            )
            tools.forEach { (caption, action) ->
                block.addView(actionButton(caption.uppercase()) { action() },
                    LinearLayout.LayoutParams(-1, dp(52)).apply { bottomMargin = dp(8) })
            }
        }
    }

    private fun showProtectedServiceMenu() {
        currentScreen = "serviceSubmenu"
        val page = baseScreen("СЕРВИСНОЕ МЕНЮ", true)
        val content = addScroll(page)
        card(content) { block ->
            section(block, "Защищённые функции")
            val tools = listOf(
                "Сеть" to { showNetworkMenu() },
                "Сменить пароль" to { showPasswordChange() },
                "Диагностика" to { showDiagnostics() },
                "Журнал" to { showJournal() },
                "Конфигурация" to { showConfiguration() }
            )
            tools.forEach { (caption, action) ->
                block.addView(actionButton(caption.uppercase()) { action() },
                    LinearLayout.LayoutParams(-1, dp(52)).apply { bottomMargin = dp(8) })
            }
        }
    }

    private fun contextLabel(parent: LinearLayout, text: String, size: Float = 14f) {
        parent.addView(TextView(this).apply {
            this.text = text
            textSize = size
            setTextColor(0xFF949AA3.toInt())
            setPadding(0, dp(4), 0, dp(4))
        })
    }

    private fun compactTileLabel(parent: LinearLayout, text: String, size: Float = 20f) {
        parent.addView(TextView(this).apply {
            this.text = text
            textSize = size
            setTextColor(0xFFD8DBE2.toInt())
            setPadding(0, 0, 0, 0)
        })
    }

    private fun compactTileContext(parent: LinearLayout, text: String, size: Float = 14f) {
        parent.addView(TextView(this).apply {
            this.text = text
            textSize = size
            setTextColor(0xFF949AA3.toInt())
            setPadding(0, 0, 0, 0)
        })
    }

    private fun relayDisplayName(relay: RelayConfig): String = if (relay.name == "K${relay.index}") "Реле ${relay.index}" else relay.name

    private fun styleStateButton(button: Button, active: Boolean) {
        button.setTextColor(if (active) 0xFF181A20.toInt() else 0xFFD8DBE2.toInt())
        button.background = android.graphics.drawable.GradientDrawable().apply {
            setColor(if (active) 0xFFF5A93C.toInt() else 0xFF2F343D.toInt())
            cornerRadius = dp(12).toFloat()
            setStroke(1, if (active) 0xFFF5A93C.toInt() else 0xFF3E4450.toInt())
        }
    }

    private fun settingRow(parent: LinearLayout, name: String, value: String) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(14), 0, dp(14))
        }
        row.addView(TextView(this).apply {
            text = name
            textSize = 15f
            setTextColor(0xFFD8DBE2.toInt())
        }, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(TextView(this).apply {
            text = value
            textSize = 15f
            setTextColor(0xFF949AA3.toInt())
        })
        parent.addView(row)
    }

    private fun showConfiguration() {
        currentScreen = "configuration"
        val page = baseScreen("КОНФИГУРАЦИЯ", true)
        val content = addScroll(page)
        label(content, "Перенос полной конфигурации DALI Control на другой телефон.")
        content.addView(actionButton("СОХРАНИТЬ КОНФИГУРАЦИЮ") {
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "application/json"
                putExtra(Intent.EXTRA_TITLE, "DALI-Control-config.json")
            }
            startActivityForResult(intent, REQUEST_EXPORT_CONFIG)
        }, LinearLayout.LayoutParams(-1, -2))
        content.addView(actionButton("ЗАГРУЗИТЬ КОНФИГУРАЦИЮ") {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                // Некоторые файловые менеджеры не показывают JSON при строгом MIME-фильтре.
                type = "*/*"
                putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/json", "text/json"))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivityForResult(intent, REQUEST_IMPORT_CONFIG)
        }, LinearLayout.LayoutParams(-1, -2))
    }

    private fun showConnection() {
        currentScreen = "connection"
        val page = baseScreen("СВЕТ", true)
        val content = addScroll(page)
        label(content, "IP-адрес контроллера")
        val host = EditText(this).apply {
            setSingleLine(true); setText(store.host()); setTextColor(0xFFFFFFFF.toInt())
        }
        content.addView(host)
        label(content, "TCP-порт")
        val port = EditText(this).apply {
            setSingleLine(true); inputType = 2; setText(store.port().toString()); setTextColor(0xFFFFFFFF.toInt())
        }
        content.addView(port)
        label(content, "Unit ID: 255 (0xFF) — фиксированное значение протокола.")
        content.addView(actionButton("СОХРАНИТЬ") {
            val p = port.text.toString().toIntOrNull()
            if (host.text.toString().trim().isEmpty() || p == null || p !in 1..65535) {
                toast("Проверьте IP и порт.")
            } else {
                store.saveConnection(host.text.toString().trim(), p!!)
                toast("Параметры подключения сохранены.")
            }
        })
    }

    private fun showLampTable() {
        currentScreen = "lamps"
        val page = baseScreen("СВЕТИЛЬНИКИ", true) { showAddLampDialog() }
        val columns = addHorizontalGrid(page, lamps.size)
        val tileHeightDp = settingsTileHeightDp()
        lamps.sortedWith(compareBy<LampConfig> { it.bus }.thenBy { it.address }).forEachIndexed { index, lamp ->
            val content = columns[index / 6]
            card(content, true, verticalPaddingDp = 2, fixedHeightDp = tileHeightDp) { block ->
                compactTileLabel(block, "Светильник ${lamp.label}")
                val memberships = groups.filter { lamp.key in it.lampKeys }.joinToString(", ") { it.name }.ifBlank { "—" }
                compactTileContext(block, "Входит в группы: $memberships")
                val homeCheck = CheckBox(this).apply {
                    text = "На главный"
                    isChecked = lamp.showOnHome
                    setTextColor(0xFFD8DBE2.toInt())
                    minHeight = dp(36)
                    setPadding(0, 0, 0, 0)
                    setOnCheckedChangeListener { _, checked ->
                        val index = lamps.indexOfFirst { it.key == lamp.key }
                        if (index >= 0) {
                            lamps[index] = lamps[index].copy(showOnHome = checked)
                            persist()
                        }
                    }
                }
                block.addView(homeCheck)
                block.setOnLongClickListener {
                    AlertDialog.Builder(this).setTitle(lamp.label)
                        .setItems(arrayOf("Удалить светильник")) { _, _ -> confirmDeleteLamp(lamp) }.show()
                    true
                }
            }
        }
    }

    private fun showAddLampDialog() {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 8, 24, 0)
        }
        val busChoice = RadioGroup(this).apply {
            orientation = RadioGroup.HORIZONTAL
        }
        val busA = RadioButton(this).apply { id = View.generateViewId(); text = "Шина A" }
        val busB = RadioButton(this).apply { id = View.generateViewId(); text = "Шина B" }
        busChoice.addView(busA)
        busChoice.addView(busB)
        busChoice.check(busA.id)
        val address = Spinner(this)
        fun selectedBusId(): Int = if (busChoice.checkedRadioButtonId == busB.id) 2 else 1
        fun refreshAvailableAddresses() {
            val busId = selectedBusId()
            val available = (0..63).filter { addr -> lamps.none { it.bus == busId && it.address == addr } }
            address.adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                available.map { it.toString() }
            )
            address.isEnabled = available.isNotEmpty()
        }
        busChoice.setOnCheckedChangeListener { _, _ -> refreshAvailableAddresses() }
        refreshAvailableAddresses()
        panel.addView(TextView(this).apply { text = "Шина" })
        panel.addView(busChoice)
        panel.addView(TextView(this).apply { text = "Свободный адрес (0–63)" })
        panel.addView(address)
        AlertDialog.Builder(this)
            .setTitle("Добавить светильник")
            .setView(panel)
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Добавить") { _, _ ->
                val busId = selectedBusId()
                val addr = address.selectedItem?.toString()?.toIntOrNull()
                if (addr == null) {
                    toast("На выбранной шине нет свободных адресов.")
                } else if (lamps.any { it.bus == busId && it.address == addr }) {
                    toast("Этот адрес уже добавлен.")
                } else {
                    lamps.add(LampConfig(busId, addr))
                    lamps.sortWith(compareBy<LampConfig> { it.bus }.thenBy { it.address })
                    persist()
                    showLampTable()
                }
            }.show()
    }

    private fun confirmDeleteLamp(lamp: LampConfig) {
        AlertDialog.Builder(this)
            .setMessage("Удалить ${lamp.label}? Светильник также будет исключён из групп.")
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Удалить") { _, _ ->
                lamps.removeAll { it.key == lamp.key }
                groups.indices.forEach { i -> groups[i] = groups[i].copy(lampKeys = groups[i].lampKeys - lamp.key) }
                persist()
                showLampTable()
            }.show()
    }

    private fun showGroupTable() {
        currentScreen = "groups"
        val page = baseScreen("ГРУППЫ", true) { showCreateGroupDialog() }
        val columns = addHorizontalGrid(page, groups.size)
        val tileHeightDp = settingsTileHeightDp()
        groups.toList().forEachIndexed { index, group ->
            val content = columns[index / 6]
            card(content, true, verticalPaddingDp = 2, fixedHeightDp = tileHeightDp) { block ->
                compactTileLabel(block, group.name)
                val members = lamps.filter { it.key in group.lampKeys }.joinToString(", ") { it.label }.ifBlank { "—" }
                compactTileContext(block, "Состав: $members")
                val homeCheck = CheckBox(this).apply {
                    text = "На главный"
                    isChecked = group.showOnHome
                    setTextColor(0xFFD8DBE2.toInt())
                    minHeight = dp(36)
                    setPadding(0, 0, 0, 0)
                    setOnCheckedChangeListener { _, checked ->
                        val index = groups.indexOfFirst { it.id == group.id }
                        if (index >= 0) {
                            groups[index] = groups[index].copy(showOnHome = checked)
                            persist()
                        }
                    }
                }
                block.addView(homeCheck)
                // Tap the tile to edit its membership; a separate action button is unnecessary.
                block.setOnClickListener { showGroupMembersDialog(group) }
                block.setOnLongClickListener {
                    AlertDialog.Builder(this).setTitle(group.name)
                        .setItems(arrayOf("Изменить состав", "Переименовать", "Удалить")) { _, which ->
                            when (which) {
                                0 -> showGroupMembersDialog(group)
                                1 -> showRenameGroupDialog(group)
                                2 -> confirmDeleteGroup(group)
                            }
                        }.show()
                    true
                }
            }
        }
    }

    private fun showScenes() {
        currentScreen = "scenes"
        val page = baseScreen("СЦЕНЫ", false) { showCreateSceneDialog() }
        val content = addScroll(page)
        scenes.forEach { scene ->
            card(content, true) { block ->
                label(block, scene.name, 20f)
                val names = scene.groupLevels.keys.mapNotNull { id -> groups.firstOrNull { it.id == id }?.name }
                val namesText = names.joinToString(", ").ifBlank { "—" }
                val relayNames = scene.relayStates.keys.sorted().mapNotNull { index -> relays.firstOrNull { it.index == index }?.name }
                val relayText = relayNames.joinToString(", ").ifBlank { "—" }
                contextLabel(block, "Группы: $namesText  ·  Реле: $relayText", 14f)
                block.addView(stateButton("ВКЛ", activeSceneId == scene.id) {
                    activateScene(scene)
                }, LinearLayout.LayoutParams(-1, dp(36)))
                block.setOnClickListener { showSceneEditorDialog(scene) }
                block.setOnLongClickListener {
                    AlertDialog.Builder(this).setTitle(scene.name)
                        .setItems(arrayOf("Изменить", "Удалить")) { _, which ->
                            if (which == 0) showSceneEditorDialog(scene) else confirmDeleteScene(scene)
                        }.show()
                    true
                }
            }
        }
    }

    private fun levelLabel(level: Int): String = when (level) {
        0 -> "ВЫКЛ"; 25 -> "25%"; 50 -> "50%"; 75 -> "75%"; 100 -> "ВКЛ"; else -> "—"
    }

    private fun showCreateSceneDialog() {
        val input = EditText(this).apply { hint = "Название сцены"; setSingleLine(true) }
        AlertDialog.Builder(this).setTitle("Новая сцена").setView(input)
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Далее") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isBlank()) toast("Введите название сцены.")
                else if (scenes.any { it.name.equals(name, true) }) toast("Сцена с таким названием уже существует.")
                else {
                    val scene = SceneConfig(UUID.randomUUID().toString(), name)
                    scenes.add(scene)
                    persist()
                    showSceneEditorDialog(scene)
                }
            }.show()
    }

    private fun showSceneEditorDialog(scene: SceneConfig) {
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(22, 8, 22, 0) }
        val nameInput = EditText(this).apply { setSingleLine(true); setText(scene.name); hint = "Название сцены" }
        panel.addView(nameInput)
        val showOnHomeCheck = CheckBox(this).apply {
            text = "Показывать на пульте"
            isChecked = scene.showOnHome
            setTextColor(0xFFD8DBE2.toInt())
        }
        panel.addView(showOnHomeCheck)
        val levelValues = listOf<Int?>(null, 0, 25, 50, 75, 100)
        val levelLabels = listOf("НЕ ИСПОЛЬЗОВАТЬ", "ВЫКЛ", "25%", "50%", "75%", "ВКЛ")
        val selectors = mutableMapOf<String, Spinner>()
        groups.forEach { group ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            row.addView(TextView(this).apply {
                text = group.name; textSize = 14f; setTextColor(0xFFE0E0E0.toInt())
            }, LinearLayout.LayoutParams(0, -2, 1f))
            val spinner = Spinner(this).apply {
                adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, levelLabels)
                val selected = levelValues.indexOf(scene.groupLevels[group.id])
                setSelection(if (selected < 0) 0 else selected)
            }
            selectors[group.id] = spinner
            row.addView(spinner, LinearLayout.LayoutParams(0, -2, 1f))
            panel.addView(row)
        }
        if (groups.isEmpty()) label(panel, "Группы светильников пока не созданы.")
        section(panel, "РЕЛЕ")
        val relayValues = listOf<Boolean?>(null, false, true)
        val relayLabels = listOf("НЕ ИСПОЛЬЗОВАТЬ", "ВЫКЛ", "ВКЛ")
        val relaySelectors = mutableMapOf<Int, Spinner>()
        relays.sortedBy { it.index }.forEach { relay ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            row.addView(TextView(this).apply {
                text = relayDisplayName(relay); textSize = 14f; setTextColor(0xFFE0E0E0.toInt())
            }, LinearLayout.LayoutParams(0, -2, 1f))
            val spinner = Spinner(this).apply {
                adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, relayLabels)
                val selected = relayValues.indexOf(scene.relayStates[relay.index])
                setSelection(if (selected < 0) 0 else selected)
            }
            relaySelectors[relay.index] = spinner
            row.addView(spinner, LinearLayout.LayoutParams(0, -2, 1f))
            panel.addView(row)
        }
        val scroll = ScrollView(this).apply { addView(panel) }
        AlertDialog.Builder(this).setTitle("Настройка сцены").setView(scroll)
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Сохранить") { _, _ ->
                val name = nameInput.text.toString().trim()
                if (name.isBlank()) toast("Введите название сцены.")
                else if (scenes.any { it.id != scene.id && it.name.equals(name, true) }) toast("Такое название уже используется.")
                else {
                    val levels = selectors.mapNotNull { (groupId, spinner) ->
                        val value = levelValues[spinner.selectedItemPosition]
                        if (value == null) null else groupId to value
                    }.toMap()
                    val relayStates = relaySelectors.mapNotNull { (relayIndex, spinner) ->
                        val value = relayValues[spinner.selectedItemPosition]
                        if (value == null) null else relayIndex to value
                    }.toMap()
                    val index = scenes.indexOfFirst { it.id == scene.id }
                    if (index >= 0) scenes[index] = scene.copy(
                        name = name,
                        groupLevels = levels,
                        relayStates = relayStates,
                        showOnHome = showOnHomeCheck.isChecked
                    )
                    persist()
                    showScenes()
                }
            }.show()
    }

    private fun confirmDeleteScene(scene: SceneConfig) {
        AlertDialog.Builder(this).setMessage("Удалить сцену «${scene.name}»?")
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Удалить") { _, _ ->
                scenes.removeAll { it.id == scene.id }
                if (activeSceneId == scene.id) activeSceneId = null
                persist()
                showScenes()
            }.show()
    }

    private fun activateScene(scene: SceneConfig) {
        if (scene.groupLevels.isEmpty() && scene.relayStates.isEmpty()) {
            toast("В сцене не назначены группы или реле.")
            return
        }
        // Прежняя логика: меняем уровни групп сцены и отключаем только те
        // группы, которые используются другими сценами, но не назначены этой.
        val targetLevels = scene.groupLevels.toMutableMap()
        scenes.filter { it.id != scene.id }
            .flatMap { it.groupLevels.keys }
            .distinct()
            .forEach { groupId -> if (groupId !in targetLevels) targetLevels[groupId] = 0 }

        val selectedGroups = groups.filter { it.id in targetLevels.keys }
        if (targetLevels.keys.any { id -> selectedGroups.none { it.id == id } }) {
            toast("В сцене есть ссылка на отсутствующую группу.")
            return
        }
        if (selectedGroups.isEmpty() && scene.relayStates.isEmpty()) {
            toast("В сцене нет назначенных групп.")
            return
        }

        val targetLevelsByLamp = mutableMapOf<String, Int>()
        selectedGroups.forEach { group ->
            val level = targetLevels[group.id] ?: return@forEach
            group.lampKeys.forEach { key ->
                val previous = targetLevelsByLamp.putIfAbsent(key, level)
                if (previous != null && previous != level) {
                    val lamp = lamps.firstOrNull { it.key == key }
                    toast("Конфликт уровней для " + (lamp?.label ?: key) + " в группах сцены.")
                    return
                }
            }
        }

        activeSceneId = scene.id
        runNetwork("Включение сцены «" + scene.name + "»", onComplete = {
            refreshHomeIfVisible()
            if (currentScreen == "scenes") showScenes()
        }) {
            val client = ModbusTcp(store.host(), store.port())
            val requests = mutableListOf<ByteArray>()
            data class Pending(
                val lamp: LampConfig, val writeId: Int, val statusId: Int,
                val level: Int, val write: ByteArray, val status: ByteArray
            )
            val pending = mutableListOf<Pending>()
            selectedGroups.forEach { group ->
                val level = targetLevels[group.id] ?: return@forEach
                lamps.filter { it.key in group.lampKeys }
                    .sortedWith(compareBy<LampConfig> { it.bus }.thenBy { it.address })
                    .forEach { lamp ->
                        lampLevels[lamp.key] = level
                        saveRestoreSnapshot()
                        val writeId = nextTx()
                        val statusId = nextTx()
                        val write = when (level) {
                            0 -> Dlc02Protocol.setLamp(writeId, lamp.protocolAddress(), false)
                            100 -> Dlc02Protocol.setLamp(writeId, lamp.protocolAddress(), true)
                            else -> Dlc02Protocol.setBrightness(writeId, lamp.protocolAddress(), level)
                        }
                        val status = Dlc02Protocol.readStatus(statusId, lamp.protocolAddress())
                        pending.add(Pending(lamp, writeId, statusId, level, write, status))
                        requests.add(write)
                        requests.add(status)
                    }
            }

            val exchanges = if (requests.isEmpty()) emptyList() else client.exchangeSequence(requests)
            val output = mutableListOf<String>()
            val updates = mutableMapOf<String, Boolean>()
            var lampCommandsFailed = false
            pending.forEachIndexed { index, item ->
                val writeResult = exchanges.getOrNull(index * 2)
                val statusResult = exchanges.getOrNull(index * 2 + 1)
                val reply = writeResult?.response
                if (reply == null) {
                    lampCommandsFailed = true
                    output.add(item.lamp.label + ": ошибка команды: " + (writeResult?.error ?: "нет ответа"))
                } else {
                    val diagnosis = diagnoseFc16Reply(reply, item.writeId)
                    var line = item.lamp.label + " → " + levelLabel(item.level) + ": " + diagnosis
                    if (!diagnosis.startsWith("ПОДТВЕРЖДЕНО")) {
                        lampCommandsFailed = true
                    } else if (statusResult?.response != null) {
                        try {
                            val status = Dlc02Protocol.parseStatus(
                                statusResult.response, item.statusId, item.lamp.protocolAddress()
                            )
                            recordLampStatus(item.lamp, status)
                            updates[item.lamp.key] = status.on
                            line += "; " + if (status.on) "ВКЛ" else "ВЫКЛ"
                        } catch (e: Exception) {
                            line += "; ошибка статуса: " + (e.message ?: "неизвестная ошибка")
                        }
                    } else {
                        line += "; статус не получен: " + (statusResult?.error ?: "нет ответа")
                    }
                    output.add(line)
                }
            }
            runOnUiThread { statuses.putAll(updates); refreshHomeIfVisible() }

            // Состояния неназначенных реле не меняем.
            val relayAssignments = scene.relayStates.filterKeys { it in 1..4 }
            if (!lampCommandsFailed && relayAssignments.isNotEmpty()) {
                try {
                    val readId = nextTx()
                    val readRequest = Dlc02Protocol.readRelays(readId)
                    val readReply = client.exchange(readRequest)
                    val relayStates = Dlc02Protocol.parseRelays(readReply, readId).states.toMutableList()
                    relayAssignments.forEach { (index, state) -> relayStates[index - 1] = state }
                    val writeId = nextTx()
                    val writeRequest = Dlc02Protocol.setRelays(writeId, relayStates)
                    val writeReply = client.exchange(writeRequest)
                    val diagnosis = diagnoseFc16Reply(writeReply, writeId, 0xA7F9)
                    output.add("Реле: " + diagnosis)
                    if (diagnosis.startsWith("ПОДТВЕРЖДЕНО")) {
                        val verifyId = nextTx()
                        val verifyRequest = Dlc02Protocol.readRelays(verifyId)
                        val verifyReply = client.exchange(verifyRequest)
                        val actual = Dlc02Protocol.parseRelays(verifyReply, verifyId).states
                        runOnUiThread {
                            actual.forEachIndexed { i, value -> relayStatuses[i + 1] = value }
                        saveRestoreSnapshot()
                            if (currentScreen == "home") showHome()
                            if (currentScreen == "relays") showRelays()
                        }
                        relayAssignments.forEach { (index, expected) ->
                            output.add("K" + index + ": ожидалось " + (if (expected) "ВКЛ" else "ВЫКЛ") +
                                ", получено " + (if (actual[index - 1]) "ВКЛ" else "ВЫКЛ"))
                        }
                    }
                } catch (e: Exception) {
                    output.add("ОШИБКА управления реле: " + (e.message ?: e.javaClass.simpleName))
                }
            } else if (lampCommandsFailed && relayAssignments.isNotEmpty()) {
                output.add("Реле не переключались: есть ошибки команд светильников.")
            }

            if (lampCommandsFailed) {
                "Сцена «" + scene.name + "»: не все команды светильников выполнены.\n" + output.joinToString("\n")
            } else {
                "Сцена «" + scene.name + "»: схема применена.\n" + output.joinToString("\n")
            }
        }
    }

    private fun showRelays() {
        currentScreen = "relays"
        val page = baseScreen("РЕЛЕ")
        val columns = addHorizontalGrid(page, relays.size)
        val tileHeightDp = settingsTileHeightDp()
        relays.sortedBy { it.index }.forEachIndexed { index, relay ->
            val content = columns[index / 6]
            card(content, true, verticalPaddingDp = 2, fixedHeightDp = tileHeightDp) { block ->
                compactTileLabel(block, relay.name)
                compactTileContext(block, "Нагрузка: —")
                val homeCheck = CheckBox(this).apply {
                    text = "На главный"
                    isChecked = relay.showOnHome
                    setTextColor(0xFFD8DBE2.toInt())
                    minHeight = dp(36)
                    setPadding(0, 0, 0, 0)
                    setOnCheckedChangeListener { _, checked ->
                        val index = relays.indexOfFirst { it.index == relay.index }
                        if (index >= 0) {
                            relays[index] = relays[index].copy(showOnHome = checked)
                            persist()
                        }
                    }
                }
                block.addView(homeCheck)
                block.setOnLongClickListener {
                    AlertDialog.Builder(this).setTitle(relay.name)
                        .setItems(arrayOf("Переименовать")) { _, _ -> renameRelay(relay) }
                        .show()
                    true
                }
            }
        }
    }

    private fun renameRelay(relay: RelayConfig) {
        val input = EditText(this).apply { setSingleLine(true); setText(relay.name) }
        AlertDialog.Builder(this).setTitle("Название реле K${relay.index}").setView(input)
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Сохранить") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isBlank()) toast("Введите название реле.")
                else {
                    val i = relays.indexOfFirst { it.index == relay.index }
                    if (i >= 0) relays[i] = relays[i].copy(name = name)
                    persist(); showRelays()
                }
            }.show()
    }

    private fun refreshRelayStatuses() {
        runNetwork("Чтение состояний реле") {
            val id = nextTx()
            val request = Dlc02Protocol.readRelays(id)
            val reply = ModbusTcp(store.host(), store.port()).exchange(request)
            val state = Dlc02Protocol.parseRelays(reply, id)
            runOnUiThread {
                state.states.forEachIndexed { index, on -> relayStatuses[index + 1] = on }
                if (currentScreen == "home") showHome()
                if (currentScreen == "relays") showRelays()
            }
            "Реле: " + state.states.mapIndexed { index, on -> "K${index + 1}=${if (on) "ВКЛ" else "ВЫКЛ"}" }.joinToString(", ") +
                "\nREQ: ${request.toHex()}\nRESP: ${reply.toHex()}"
        }
    }

    private fun setAllRelays(on: Boolean) {
        runNetwork("Все реле: ${if (on) "ВКЛ" else "ВЫКЛ"} по команде плитки «ВСЕ»") {
            val client = ModbusTcp(store.host(), store.port())
            client.withSession { exchange ->
                val readId = nextTx()
                val readRequest = Dlc02Protocol.readRelays(readId)
                val readReply = exchange(readRequest)
                val current = Dlc02Protocol.parseRelays(readReply, readId).states
                val desired = List(4) { on }

                if (current == desired) {
                    runOnUiThread {
                        current.forEachIndexed { i, value -> relayStatuses[i + 1] = value }
                        saveRestoreSnapshot()
                        if (currentScreen == "home") showHome()
                    }
                    "Реле уже находятся в требуемом состоянии: ${if (on) "все ВКЛ" else "все ВЫКЛ"}. Запись не требуется."
                } else {
                    val writeId = nextTx()
                    val writeRequest = Dlc02Protocol.setRelays(writeId, desired)
                    val writeReply = exchange(writeRequest)
                    val diagnosis = diagnoseFc16Reply(writeReply, writeId, 0xA7F9)
                    if (!diagnosis.startsWith("ПОДТВЕРЖДЕНО")) {
                        "$diagnosis\nRead REQ: ${readRequest.toHex()}\nRead RESP: ${readReply.toHex()}\nWrite REQ: ${writeRequest.toHex()}\nWrite RESP: ${writeReply.toHex()}"
                    } else {
                        val verifyId = nextTx()
                        val verifyRequest = Dlc02Protocol.readRelays(verifyId)
                        val verifyReply = exchange(verifyRequest)
                        val actual = Dlc02Protocol.parseRelays(verifyReply, verifyId).states
                        runOnUiThread {
                            actual.forEachIndexed { i, value -> relayStatuses[i + 1] = value }
                        saveRestoreSnapshot()
                            if (currentScreen == "home") showHome()
                        }
                        val verified = actual == desired
                        val result = if (verified) {
                            "ПРОВЕРЕНО: все четыре реле ${if (on) "ВКЛ" else "ВЫКЛ"}."
                        } else {
                            "НЕ ВЫПОЛНЕНО: ожидалось ${if (on) "все ВКЛ" else "все ВЫКЛ"}, фактически: " +
                                actual.mapIndexed { i, value -> "K${i + 1}=${if (value) "ВКЛ" else "ВЫКЛ"}" }.joinToString(", ")
                        }
                        "$result\n$diagnosis\nRead REQ: ${readRequest.toHex()}\nRead RESP: ${readReply.toHex()}\nWrite REQ: ${writeRequest.toHex()}\nWrite RESP: ${writeReply.toHex()}\nVerify REQ: ${verifyRequest.toHex()}\nVerify RESP: ${verifyReply.toHex()}"
                    }
                }
            }
        }
    }

    private fun setRelay(index: Int, on: Boolean) {
        if (index !in 1..4) return
        runNetwork("Реле K$index: ${if (on) "ВКЛ" else "ВЫКЛ"}") {
            val client = ModbusTcp(store.host(), store.port())
            client.withSession { exchange ->
                val readId = nextTx()
                val readRequest = Dlc02Protocol.readRelays(readId)
                val readReply = exchange(readRequest)
                val current = Dlc02Protocol.parseRelays(readReply, readId).states.toMutableList()
                current[index - 1] = on

                val writeId = nextTx()
                val writeRequest = Dlc02Protocol.setRelays(writeId, current)
                val writeReply = exchange(writeRequest)
                val diagnosis = diagnoseFc16Reply(writeReply, writeId, 0xA7F9)
                if (!diagnosis.startsWith("ПОДТВЕРЖДЕНО")) {
                    "$diagnosis\nRead REQ: ${readRequest.toHex()}\nRead RESP: ${readReply.toHex()}\nWrite REQ: ${writeRequest.toHex()}\nWrite RESP: ${writeReply.toHex()}"
                } else {
                    val statusId = nextTx()
                    val statusRequest = Dlc02Protocol.readRelays(statusId)
                    val statusReply = exchange(statusRequest)
                    val actual = Dlc02Protocol.parseRelays(statusReply, statusId).states
                    runOnUiThread {
                        actual.forEachIndexed { i, value -> relayStatuses[i + 1] = value }
                        saveRestoreSnapshot()
                        if (currentScreen == "home") showHome()
                        if (currentScreen == "relays") showRelays()
                    }
                    val actualState = actual[index - 1]
                    val verification = if (actualState == on) {
                        "ПРОВЕРЕНО: состояние реле соответствует команде."
                    } else {
                        "НЕ ВЫПОЛНЕНО: контроллер подтвердил запись, но статус реле не изменился. Ожидалось ${if (on) "ВКЛ" else "ВЫКЛ"}."
                    }
                    "K$index: ${if (actualState) "ВКЛ" else "ВЫКЛ"}; $diagnosis; $verification\nRead REQ: ${readRequest.toHex()}\nRead RESP: ${readReply.toHex()}\nWrite REQ: ${writeRequest.toHex()}\nWrite RESP: ${writeReply.toHex()}\nVerify REQ: ${statusRequest.toHex()}\nVerify RESP: ${statusReply.toHex()}"
                }
            }
        }
    }

    private fun showCreateGroupDialog() {
        val input = EditText(this).apply { hint = "Название группы"; setSingleLine(true) }
        AlertDialog.Builder(this)
            .setTitle("Новая группа")
            .setView(input)
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Далее") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isBlank()) toast("Введите название группы.")
                else if (groups.any { it.name.equals(name, true) }) toast("Группа с таким названием уже есть.")
                else {
                    val group = GroupConfig(UUID.randomUUID().toString(), name)
                    groups.add(group)
                    persist()
                    showGroupMembersDialog(group)
                }
            }.show()
    }

    private fun showGroupMembersDialog(group: GroupConfig) {
        if (lamps.isEmpty()) { toast("Сначала добавьте светильники."); return }
        val sortedLamps = lamps.sortedWith(compareBy<LampConfig> { it.bus }.thenBy { it.address })
        val labels = sortedLamps.map { it.label }.toTypedArray()
        val checked = BooleanArray(sortedLamps.size) { sortedLamps[it].key in group.lampKeys }
        AlertDialog.Builder(this)
            .setTitle("Состав группы: ${group.name}")
            .setMultiChoiceItems(labels, checked) { _, which, isChecked -> checked[which] = isChecked }
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Сохранить") { _, _ ->
                val selected = sortedLamps.indices.filter { checked[it] }.map { sortedLamps[it].key }.toSet()
                updateGroup(group.id) { it.copy(lampKeys = selected) }
                syncLampGroupIds()
                persist()
                showGroupTable()
            }.show()
    }

    private fun showRenameGroupDialog(group: GroupConfig) {
        val input = EditText(this).apply {
            setSingleLine(true)
            setText(group.name)
        }
        AlertDialog.Builder(this)
            .setTitle("Переименовать группу")
            .setView(input)
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Сохранить") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isBlank()) toast("Введите название группы.")
                else if (groups.any { it.id != group.id && it.name.equals(name, true) }) toast("Такое название уже используется.")
                else {
                    updateGroup(group.id) { it.copy(name = name) }
                    showGroupTable()
                }
            }.show()
    }

    private fun confirmDeleteGroup(group: GroupConfig) {
        AlertDialog.Builder(this)
            .setMessage("Удалить группу «${group.name}»?")
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Удалить") { _, _ ->
                groups.removeAll { it.id == group.id }
                scenes.indices.forEach { i -> scenes[i] = scenes[i].copy(groupLevels = scenes[i].groupLevels - group.id) }
                syncLampGroupIds()
                persist()
                showGroupTable()
            }.show()
    }

    private fun syncLampGroupIds() {
        lamps.indices.forEach { i ->
            lamps[i] = lamps[i].copy(groupIds = groups.filter { lamps[i].key in it.lampKeys }.map { it.id }.toSet())
        }
    }

    private fun updateLamp(key: String, transform: (LampConfig) -> LampConfig) {
        val i = lamps.indexOfFirst { it.key == key }
        if (i >= 0) lamps[i] = transform(lamps[i])
        persist()
    }

    private fun updateGroup(id: String, transform: (GroupConfig) -> GroupConfig) {
        val i = groups.indexOfFirst { it.id == id }
        if (i >= 0) groups[i] = transform(groups[i])
        persist()
    }

    private fun persist() = store.save(lamps, groups, relays, scenes)

    private fun showJournal() {
        currentScreen = "journal"
        val page = baseScreen("ЖУРНАЛ", true)
        val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        controls.addView(actionButton("КОПИРОВАТЬ") { copyLog() }, LinearLayout.LayoutParams(0, -2, 1f))
        controls.addView(actionButton("ОЧИСТИТЬ") {
            log.text = "Журнал очищен."
            showJournal()
        }, LinearLayout.LayoutParams(0, -2, 1f))
        page.addView(controls, LinearLayout.LayoutParams(-1, -2))
        (log.parent as? android.view.ViewGroup)?.removeView(log)
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = true
            clipToPadding = false
            addView(log, android.widget.FrameLayout.LayoutParams(-1, -2))
        }
        page.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    private fun showDiagnostics() {
        currentScreen = "diagnostics"
        val page = baseScreen("ДИАГНОСТИКА", true)
        val content = addScroll(page)
        label(content, "DALI Control • версия 1.0")
        label(content, "Контроллер: Mean Well DCL-02")
        label(content, "Протокол: Modbus TCP")
        label(content, "FC16: управление ON/OFF, регистры 41001–41004")
        label(content, "FC23: чтение статуса")
        label(content, "Unit ID: 255 (0xFF)")
        label(content, "Количество светильников: ${lamps.size}")
        label(content, "Количество групп: ${groups.size}")
        label(content, "Количество сцен: ${scenes.size}")
        label(content, "Количество реле: ${relays.size}")
        section(content, "Состояние светильников и аварии")
        lamps.sortedWith(compareBy<LampConfig> { it.bus }.thenBy { it.address }).forEach { lamp ->
            val state = statuses[lamp.key]?.let { if (it) "ВКЛ" else "ВЫКЛ" } ?: "НЕТ ДАННЫХ"
            val fault = lampFaults[lamp.key]
            label(content, "${lamp.label}: $state" + if (fault.isNullOrBlank()) " • аварий нет" else " • АВАРИЯ: $fault")
        }
        content.addView(actionButton("ОТКРЫТЬ ЖУРНАЛ") { showJournal() })
    }

    private fun setLamp(lamp: LampConfig, on: Boolean) {
        activeSceneId = null
        lampLevels[lamp.key] = if (on) 100 else 0
        saveRestoreSnapshot()
        runNetwork("Команда ${lamp.label}") {
            val id = nextTx()
            val request = Dlc02Protocol.setLamp(id, lamp.protocolAddress(), on)
            val client = ModbusTcp(store.host(), store.port())
            client.withSession { exchange ->
                val reply = exchange(request)
                val diagnosis = diagnoseFc16Reply(reply, id)
                val exchangeLog = "TX=$id\nREQ: ${request.toHex()}\nRESP: ${reply.toHex()}"
                if (diagnosis.startsWith("ПОДТВЕРЖДЕНО")) {
                    val statusId = nextTx()
                    val statusRequest = Dlc02Protocol.readStatus(statusId, lamp.protocolAddress())
                    val statusReply = exchange(statusRequest)
                    val status = Dlc02Protocol.parseStatus(statusReply, statusId, lamp.protocolAddress())
                    recordLampStatus(lamp, status)
                    val value = status.on
                    runOnUiThread { statuses[lamp.key] = value; refreshHomeIfVisible() }
                    "${lamp.label}: $diagnosis; статус после команды: ${if (value) "ВКЛ" else "ВЫКЛ"}\n$exchangeLog\nFC23 REQ: ${statusRequest.toHex()}\nFC23 RESP: ${statusReply.toHex()}"
                } else "${lamp.label}: $diagnosis\n$exchangeLog"
            }
        }
    }

    private fun setLampBrightness(lamp: LampConfig, percent: Int) {
        activeSceneId = null
        lampLevels[lamp.key] = if (percent == -1) 0 else percent
        saveRestoreSnapshot()
        if (percent == -1) { setLamp(lamp, false); return }
        if (percent == 100) { setLamp(lamp, true); return }
        runNetwork("Яркость ${lamp.label}: $percent%") {
            val id = nextTx()
            val request = Dlc02Protocol.setBrightness(id, lamp.protocolAddress(), percent)
            val client = ModbusTcp(store.host(), store.port())
            client.withSession { exchange ->
                val reply = exchange(request)
                val diagnosis = diagnoseFc16Reply(reply, id)
                val exchangeLog = "TX=$id\nREQ: ${request.toHex()}\nRESP: ${reply.toHex()}"
                if (diagnosis.startsWith("ПОДТВЕРЖДЕНО")) {
                    val statusId = nextTx()
                    val statusRequest = Dlc02Protocol.readStatus(statusId, lamp.protocolAddress())
                    val statusReply = exchange(statusRequest)
                    val status = Dlc02Protocol.parseStatus(statusReply, statusId, lamp.protocolAddress())
                    recordLampStatus(lamp, status)
                    runOnUiThread { statuses[lamp.key] = status.on; refreshHomeIfVisible() }
                    "${lamp.label}: яркость $percent% принята; состояние: ${if (status.on) "ВКЛ" else "ВЫКЛ"}\n$exchangeLog\nFC23 REQ: ${statusRequest.toHex()}\nFC23 RESP: ${statusReply.toHex()}"
                } else "${lamp.label}: $diagnosis\n$exchangeLog"
            }
        }
    }

    private fun setGroupBrightness(group: GroupConfig, percent: Int) {
        activeSceneId = null
        lamps.filter { it.key in group.lampKeys }.forEach { lampLevels[it.key] = if (percent == -1) 0 else percent }
        saveRestoreSnapshot()
        if (percent == -1) { setGroup(group, false); return }
        if (percent == 100) { setGroup(group, true); return }
        val members = lamps.filter { it.key in group.lampKeys }.sortedWith(compareBy<LampConfig> { it.bus }.thenBy { it.address })
        if (members.isEmpty()) { toast("В группе нет светильников."); return }
        activeGroupOperations.add(group.id)
        refreshHomeIfVisible()
        runNetwork("Яркость группы ${group.name}: $percent%", onComplete = {
            activeGroupOperations.remove(group.id)
            refreshHomeIfVisible()
        }) {
            val commands = members.map { lamp ->
                val commandId = nextTx(); val statusId = nextTx()
                Triple(lamp, commandId, Triple(Dlc02Protocol.setBrightness(commandId, lamp.protocolAddress(), percent),
                    Dlc02Protocol.readStatus(statusId, lamp.protocolAddress()), statusId))
            }
            val exchanges = ModbusTcp(store.host(), store.port()).exchangeSequence(commands.flatMap { listOf(it.third.first, it.third.second) })
            val output = mutableListOf<String>()
            val statusUpdates = mutableMapOf<String, Boolean>()
            commands.forEachIndexed { index, command ->
                val lamp = command.first
                val writeResult = exchanges.getOrNull(index * 2)
                val statusResult = exchanges.getOrNull(index * 2 + 1)
                val writeReply = writeResult?.response
                if (writeReply == null) output.add("${lamp.label}: ошибка записи: ${writeResult?.error ?: "ответ не получен"}")
                else {
                    val diagnosis = diagnoseFc16Reply(writeReply, command.second)
                    var line = "${lamp.label}: $diagnosis"
                    if (diagnosis.startsWith("ПОДТВЕРЖДЕНО") && statusResult?.response != null) {
                        try {
                            val status = Dlc02Protocol.parseStatus(statusResult.response, command.third.third, lamp.protocolAddress())
                            recordLampStatus(lamp, status)
                            statusUpdates[lamp.key] = status.on
                            line += "; состояние: ${if (status.on) "ВКЛ" else "ВЫКЛ"}"
                        } catch (e: Exception) { line += "; ошибка чтения статуса: ${e.message}" }
                    }
                    line += "\nFC16 REQ: ${command.third.first.toHex()}\nFC16 RESP: ${writeReply.toHex()}"
                    if (statusResult?.response != null) line += "\nFC23 REQ: ${command.third.second.toHex()}\nFC23 RESP: ${statusResult.response.toHex()}"
                    output.add(line)
                }
            }
            runOnUiThread { statuses.putAll(statusUpdates); refreshHomeIfVisible() }
            output.joinToString("\n\n")
        }
    }
    private fun setGroup(group: GroupConfig, on: Boolean) {
        activeSceneId = null
        lamps.filter { it.key in group.lampKeys }.forEach { lampLevels[it.key] = if (on) 100 else 0 }
        saveRestoreSnapshot()
        val members = lamps.filter { it.key in group.lampKeys }
            .sortedWith(compareBy<LampConfig> { it.bus }.thenBy { it.address })
        if (members.isEmpty()) { toast("В группе нет светильников."); return }
        activeGroupOperations.add(group.id)
        refreshHomeIfVisible()
        runNetwork(
            "Группа ${group.name}: ${if (on) "ON" else "OFF"}",
            onComplete = {
                activeGroupOperations.remove(group.id)
                refreshHomeIfVisible()
            }
        ) {
            val commands = members.map { lamp ->
                val commandId = nextTx()
                val statusId = nextTx()
                Triple(
                    lamp,
                    commandId,
                    Triple(
                        Dlc02Protocol.setLamp(commandId, lamp.protocolAddress(), on),
                        Dlc02Protocol.readStatus(statusId, lamp.protocolAddress()),
                        statusId
                    )
                )
            }
            val requests = commands.flatMap { listOf(it.third.first, it.third.second) }
            val exchanges = ModbusTcp(store.host(), store.port()).exchangeSequence(requests)
            val output = mutableListOf<String>()
            val statusUpdates = mutableMapOf<String, Boolean>()
            commands.forEachIndexed { index, command ->
                val lamp = command.first
                val writeResult = exchanges.getOrNull(index * 2)
                val statusResult = exchanges.getOrNull(index * 2 + 1)
                val writeReply = writeResult?.response
                if (writeReply == null) {
                    output.add("${lamp.label}: ОШИБКА записи: ${writeResult?.error ?: "ответ не получен"}")
                } else {
                    val diagnosis = diagnoseFc16Reply(writeReply, command.second)
                    var line = "${lamp.label}: $diagnosis"
                    if (diagnosis.startsWith("ПОДТВЕРЖДЕНО")) {
                        val statusReply = statusResult?.response
                        if (statusReply != null) {
                            try {
                                val status = Dlc02Protocol.parseStatus(statusReply, command.third.third, lamp.protocolAddress())
                                recordLampStatus(lamp, status)
                                statusUpdates[lamp.key] = status.on
                                line += "; статус: ${if (status.on) "ВКЛ" else "ВЫКЛ"}"
                            } catch (e: Exception) {
                                line += "; ошибка чтения статуса: ${e.message}"
                            }
                        } else {
                            line += "; статус не получен: ${statusResult?.error ?: "нет ответа"}"
                        }
                    }
                    line += "\nFC16 REQ: ${command.third.first.toHex()}\nFC16 RESP: ${writeReply.toHex()}"
                    if (statusResult?.response != null) {
                        line += "\nFC23 REQ: ${command.third.second.toHex()}\nFC23 RESP: ${statusResult.response.toHex()}"
                    }
                    output.add(line)
                }
            }
            runOnUiThread {
                statuses.putAll(statusUpdates)
                refreshHomeIfVisible()
            }
            output.joinToString("\n\n")
        }
    }

    private fun recordLampStatus(lamp: LampConfig, status: Dlc02Protocol.Status) {
        val faults = buildList {
            if (status.driverFault) add("неисправность драйвера")
            if (status.lampFault) add("неисправность лампы")
        }.joinToString(", ")
        runOnUiThread {
            statuses[lamp.key] = status.on
            if (faults.isBlank()) lampFaults.remove(lamp.key) else lampFaults[lamp.key] = faults
            refreshHomeIfVisible()
        }
    }

    private fun addLampStatusLabel(parent: LinearLayout, lamp: LampConfig) {
        val actual = statuses[lamp.key]
        val fault = lampFaults[lamp.key]
        val line = when {
            actual == null -> "ФАКТИЧЕСКОЕ СОСТОЯНИЕ: НЕТ ДАННЫХ"
            else -> "ФАКТИЧЕСКОЕ СОСТОЯНИЕ: ${if (actual) "ВКЛ" else "ВЫКЛ"}"
        }
        parent.addView(TextView(this).apply {
            text = if (fault.isNullOrBlank()) line else "$line\nАВАРИЯ: $fault"
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(if (fault.isNullOrBlank()) 0xFF9FA6B2.toInt() else 0xFFFF6B6B.toInt())
            setPadding(0, dp(4), 0, 0)
        })
    }

    private fun refreshLampStatuses() {
        if (lamps.isEmpty()) return
        runNetwork("Чтение состояний светильников") {
            val requests = lamps.map { lamp ->
                val id = nextTx()
                Triple(lamp, id, Dlc02Protocol.readStatus(id, lamp.protocolAddress()))
            }
            val results = ModbusTcp(store.host(), store.port()).exchangeSequence(requests.map { it.third })
            val output = mutableListOf<String>()
            requests.forEachIndexed { index, item ->
                val response = results.getOrNull(index)?.response
                if (response == null) {
                    output.add("${item.first.label}: статус не получен: ${results.getOrNull(index)?.error ?: "нет ответа"}")
                } else {
                    try {
                        val status = Dlc02Protocol.parseStatus(response, item.second, item.first.protocolAddress())
                        recordLampStatus(item.first, status)
                        val faultText = buildList {
                            if (status.driverFault) add("неисправность драйвера")
                            if (status.lampFault) add("неисправность лампы")
                        }.joinToString(", ").ifBlank { "нет" }
                        output.add("${item.first.label}: ${if (status.on) "ВКЛ" else "ВЫКЛ"}; аварии: $faultText")
                    } catch (e: Exception) {
                        output.add("${item.first.label}: ошибка разбора статуса: ${e.message}")
                    }
                }
            }
            output.joinToString("\n")
        }
    }

    private fun refreshHomeIfVisible() {
        when (currentScreen) {
            "home" -> showHome()
            "groups" -> showGroupTable()
            "lamps" -> showLampTable()
            "relays" -> showRelays()
            "scenes" -> showScenes()
        }
    }

    private fun diagnoseFc16Reply(reply: ByteArray, expectedTx: Int, expectedStartAddress: Int = 0xA029): String {
        if (reply.size < 8) return "Слишком короткий ответ Modbus TCP"
        val txId = u16(reply, 0)
        val protocolId = u16(reply, 2)
        val mbapLength = u16(reply, 4)
        val unitId = reply[6].toInt() and 0xFF
        val function = reply[7].toInt() and 0xFF
        if (txId != expectedTx) return "ОШИБКА: Transaction ID ответа $txId, ожидался $expectedTx"
        if (protocolId != 0) return "ОШИБКА: Protocol ID=$protocolId, ожидался 0"
        if (mbapLength != reply.size - 6) return "ОШИБКА: неверная MBAP Length"
        if (unitId != 0xFF) return "ОШИБКА: Unit ID не FF"
        if (function == 0x90) {
            val code = if (reply.size >= 9) reply[8].toInt() and 0xFF else -1
            return "MODBUS EXCEPTION: код ${code.describeModbusException()}"
        }
        if (function != 0x10) return "ОШИБКА: код функции не 0x10"
        if (reply.size != 12 || u16(reply, 8) != expectedStartAddress || u16(reply, 10) != 4) {
            return "ОШИБКА: ответ не подтверждает адрес 0x${expectedStartAddress.toString(16).uppercase()}, количество 4"
        }
        return "ПОДТВЕРЖДЕНО: запись 4 регистров по адресу 0x${expectedStartAddress.toString(16).uppercase()} принята"
    }

    private fun Int.describeModbusException(): String = when (this) {
        1 -> "01 (Illegal Function)"
        2 -> "02 (Illegal Data Address)"
        3 -> "03 (Illegal Data Value)"
        4 -> "04 (Slave Device Failure)"
        5 -> "05 (Acknowledge)"
        6 -> "06 (Slave Device Busy)"
        10 -> "0A (Gateway Path Unavailable)"
        11 -> "0B (Gateway Target Failed to Respond)"
        -1 -> "не удалось прочитать"
        else -> "0x${toString(16).uppercase().padStart(2, '0')}"
    }

    private fun runNetwork(title: String, onComplete: (() -> Unit)? = null, task: () -> String) {
        append("$title: выполняется…")
        worker.execute {
            networkTaskRunning = true
            val result = try { task() } catch (e: Exception) {
                "ОШИБКА: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                networkTaskRunning = false
            }
            runOnUiThread {
                val communicationError = result.contains("ОШИБКА", ignoreCase = true) ||
                    result.contains("MODBUS EXCEPTION", ignoreCase = true) ||
                    result.contains("READ ERROR", ignoreCase = true) ||
                    result.contains("RESPONSE ERROR", ignoreCase = true) ||
                    result.contains("CONTROL ERROR", ignoreCase = true) ||
                    result.contains("WRITE ERROR", ignoreCase = true) ||
                    result.contains("нет ответа", ignoreCase = true) ||
                    result.contains("не подтвержден", ignoreCase = true)
                connectionState = !communicationError
                connectionStatusText?.text = connectionStatusSpannable()
                if (communicationError) scheduleConnectionWatchdog() else stopConnectionWatchdog()
                onComplete?.invoke()
                append(result)
            }
        }
    }

    private fun scheduleConnectionWatchdog() {
        if (watchdogScheduled || isFinishing || isDestroyed) return
        watchdogScheduled = true
        mainHandler.postDelayed(watchdogRunnable, watchdogIntervalMs)
    }

    private fun stopConnectionWatchdog() {
        watchdogScheduled = false
        mainHandler.removeCallbacks(watchdogRunnable)
    }

    private fun runConnectionWatchdog() {
        watchdogScheduled = false
        if (isFinishing || isDestroyed || connectionState == true) return
        if (networkTaskRunning) {
            scheduleConnectionWatchdog()
            return
        }
        worker.execute {
            networkTaskRunning = true
            try {
                val id = nextTx()
                val request = Dlc02Protocol.readRelays(id)
                val reply = ModbusTcp(store.host(), store.port()).exchange(request)
                val state = Dlc02Protocol.parseRelays(reply, id)
                runOnUiThread {
                    state.states.forEachIndexed { index, on -> relayStatuses[index + 1] = on }
                    connectionState = true
                    connectionStatusText?.text = connectionStatusSpannable()
                    refreshHomeIfVisible()
                    append("Watchdog: связь с DCL-02 восстановлена. Статусы реле обновлены.")
                    stopConnectionWatchdog()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    connectionState = false
                    connectionStatusText?.text = connectionStatusSpannable()
                    append("Watchdog: контроллер пока недоступен — \${e.message ?: e.javaClass.simpleName}")
                    scheduleConnectionWatchdog()
                }
            } finally {
                networkTaskRunning = false
            }
        }
    }

    private fun append(message: String) {
        runOnUiThread { log.append("\n\n$message") }
    }

    private fun copyLog() {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("DALI Control journal", log.text))
        toast("Журнал скопирован.")
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    private fun ByteArray.toHex(): String =
        joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }

    private fun u16(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 8) or (bytes[offset + 1].toInt() and 0xFF)
    private fun nextTx(): Int = tx.updateAndGet { if (it >= 65535) 1 else it + 1 }

    @Deprecated("Deprecated in Android API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try {
            when (requestCode) {
                REQUEST_EXPORT_CONFIG -> {
                    val json = store.exportConfig(lamps, groups, relays, scenes)
                    contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                        ?: throw IllegalStateException("Не удалось создать файл.")
                    toast("Конфигурация сохранена.")
                }
                REQUEST_IMPORT_CONFIG -> {
                    val json = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                        ?: throw IllegalStateException("Не удалось открыть файл.")
                    val imported = store.parseConfig(json)
                    store.applyConfig(imported)
                    lamps.clear()
                    lamps.addAll(imported.lamps)
                    groups.clear()
                    groups.addAll(imported.groups)
                    relays.clear()
                    relays.addAll(imported.relays)
                    scenes.clear()
                    scenes.addAll(imported.scenes)
                    statuses.clear()
                    relayStatuses.clear()
                    activeSceneId = null
                    showHome()
                    toast("Конфигурация загружена.")
                }
            }
        } catch (e: Exception) {
            toast("Конфигурация не применена. Проверьте файл.")
        }
    }

    @Deprecated("Deprecated in Android API")
    override fun onBackPressed() {
        when (currentScreen) {
            "connection", "mediaCenterSettings", "projectorSettings" -> showNetworkMenu()
            "network" -> showProtectedServiceMenu()
            "lamps", "groups", "scenes", "relays" -> showServiceMenu()
            "configuration", "journal", "diagnostics" -> showProtectedServiceMenu()
            "serviceSubmenu" -> showServiceMenu()
            "service" -> showHome()
            "mediaCenter", "projector" -> showHome()
            "home" -> super.onBackPressed()
            else -> showHome()
        }
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(topInfoRunnable)
        stopConnectionWatchdog()
        projectorWeb?.apply { stopLoading(); destroy() }
        projectorWeb = null
        worker.shutdownNow()
        super.onDestroy()
    }
}