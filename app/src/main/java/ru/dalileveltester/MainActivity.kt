package ru.dalileveltester

import android.app.Activity
import android.os.Bundle
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.widget.*
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.log10
import kotlin.math.roundToInt

class MainActivity : Activity() {
    private var host = "192.168.0.166"
    private val port = 502
    private val unitId = 0xFF
    private var lampBus = 2
    private var lampAddress = 3
    private lateinit var busSpinner: Spinner
    private lateinit var addressSpinner: Spinner
    private lateinit var lampLabel: TextView
    private val tx = AtomicInteger(1)
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var connectionLabel: TextView
    private val transport = ReliableTcp { msg ->
        runOnUiThread { if (::connectionLabel.isInitialized) connectionLabel.text = "TCP $host:$port • $msg" }
        append(msg)
    }
    private lateinit var levelLabel: TextView
    private lateinit var statusLabel: TextView
    private lateinit var logView: TextView
    private lateinit var seek: SeekBar
    private lateinit var testLabel: TextView
    private lateinit var nextButton: Button
    private val steps = listOf(0,1,10,25,50,75,99,100,-1,-2,-1,25,-1,50,-1,75,-1,100,25,-1,-2,50,-1,-2,75,-1,-2,100,-1,-2)
    private var step = -1
    private var busy = false
    private fun stepName(v: Int) = if (v == -1) "ВЫКЛ" else if (v == -2) "ВКЛ" else "Уровень $v%"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val initialPrefs = getPreferences(Context.MODE_PRIVATE)
        if (!initialPrefs.getBoolean("defaultsB3v1", false)) {
            initialPrefs.edit().putString("host", host).putInt("lampBus", lampBus).putInt("lampAddress", lampAddress).putBoolean("defaultsB3v1", true).apply()
        }
        host = initialPrefs.getString("host", host) ?: host
        window.statusBarColor = 0xFF20252B.toInt()
        window.navigationBarColor = 0xFF20252B.toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setBackgroundColor(0xFFF1F2F3.toInt())
        }
        val title = TextView(this).apply {
            text = "DALI LEVEL TESTER"
            textSize = 20f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF20252B.toInt())
        }
        root.addView(title)
        root.addView(text("Mean Well DCL-02  •  Modbus TCP", 14f))
        lampLabel = text("Светильник: ${lampName()}  |  Шина B, адрес 3", 18f, true)
        root.addView(lampLabel)
        val prefs = getPreferences(Context.MODE_PRIVATE)
        lampBus = prefs.getInt("lampBus", 1).coerceIn(1, 2)
        lampAddress = prefs.getInt("lampAddress", 1).coerceIn(0, 63)
        val targetRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        busSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, listOf("Шина A", "Шина B"))
            setSelection(lampBus - 1)
        }
        addressSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, (0..63).map { "Адрес $it" })
            setSelection(lampAddress)
        }
        targetRow.addView(busSpinner, LinearLayout.LayoutParams(0, dp(42), 1f))
        targetRow.addView(addressSpinner, LinearLayout.LayoutParams(0, dp(42), 1f))
        root.addView(targetRow)
        root.addView(actionButton("ПРИМЕНИТЬ СВЕТИЛЬНИК", false) {
            if (step in steps.indices || busy) {
                busSpinner.setSelection(lampBus - 1)
                addressSpinner.setSelection(lampAddress)
                Toast.makeText(this, "Завершите тест перед сменой светильника", Toast.LENGTH_SHORT).show()
            } else {
                lampBus = busSpinner.selectedItemPosition + 1
                lampAddress = addressSpinner.selectedItemPosition
                prefs.edit().putInt("lampBus", lampBus).putInt("lampAddress", lampAddress).apply()
                lampLabel.text = "Светильник: ${lampName()}  |  Шина ${if (lampBus == 1) "A" else "B"}, адрес $lampAddress"
                statusLabel.text = "Состояние: не прочитано"
                append("Выбран светильник: ${lampName()}")
            }
        })
        lampLabel.text = "Светильник: ${lampName()}  |  Шина ${if (lampBus == 1) "A" else "B"}, адрес $lampAddress"
        val hostField = EditText(this).apply {
            setText(host)
            hint = "IP-адрес контроллера"
            inputType = android.text.InputType.TYPE_CLASS_PHONE
            isSingleLine = true
        }
        root.addView(text("Контроллер • порт $port • Unit ID: 255", 14f))
        root.addView(hostField)
        root.addView(actionButton("ПРИМЕНИТЬ IP", false) {
            val value = hostField.text.toString().trim()
            if (busy || step in steps.indices) {
                Toast.makeText(this, "Завершите тест перед сменой IP", Toast.LENGTH_SHORT).show()
            } else if (!isIpv4(value)) {
                Toast.makeText(this, "Введите корректный IPv4", Toast.LENGTH_SHORT).show()
            } else {
                host = value
                worker.execute { transport.close() }
                connectionLabel.text = "TCP $host:$port • отключён"
                getPreferences(Context.MODE_PRIVATE).edit().putString("host", value).apply()
                statusLabel.text = "Состояние: не прочитано"
                append("Контроллер: $value:$port")
                Toast.makeText(this, "IP сохранён", Toast.LENGTH_SHORT).show()
            }
        })

        statusLabel = text("Состояние: не прочитано", 18f, true)
        statusLabel.setPadding(0, dp(4), 0, dp(4))
        root.addView(statusLabel)
        connectionLabel = text("TCP $host:$port • отключён", 14f)
        root.addView(connectionLabel)

        levelLabel = text("Уровень: 50%  •  DALI byte: ${daliLevel(50)}", 20f, true)
        levelLabel.setPadding(0, dp(4), 0, dp(2))
        root.addView(levelLabel)

        seek = SeekBar(this).apply {
            max = 100
            progress = 50
        }
        root.addView(seek)
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) {
                levelLabel.text = "Уровень: $value%  •  DALI byte: ${daliLevel(value)}"
            }
            override fun onStartTrackingTouch(bar: SeekBar?) {}
            override fun onStopTrackingTouch(bar: SeekBar?) {}
        })

        testLabel = text("Тест не запущен", 16f, true)
        root.addView(testLabel)
        root.addView(actionButton("НАЧАТЬ ТЕСТ", false) {
            if (!busy) {
                step = 0
                logView.text = ""
                append("=== НОВЫЙ ТЕСТ ${lampName()} | IP: $host:$port | Unit ID: $unitId | 30 шагов ===")
                refreshTest()
            }
        })
        nextButton = actionButton("СЛЕДУЮЩИЙ ШАГ", true) { executeStep() }
        root.addView(nextButton)
        refreshTest()
        root.addView(actionButton("ОТПРАВИТЬ УРОВЕНЬ", true) { if (step !in steps.indices) sendLevel(seek.progress) else testNotice() })
        val onOff = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        onOff.addView(actionButton("ВЫКЛ (команда)", false) { if (step !in steps.indices) sendOnOff(false) else testNotice() },
            LinearLayout.LayoutParams(0, dp(42), 1f))
        onOff.addView(actionButton("ВКЛ (команда)", false) { if (step !in steps.indices) sendOnOff(true) else testNotice() },
            LinearLayout.LayoutParams(0, dp(42), 1f))
        root.addView(onOff)
        root.addView(actionButton("ПРОЧИТАТЬ СОСТОЯНИЕ", false) { if (step !in steps.indices) readStatus() else testNotice() })
        root.addView(text("Журнал обмена Modbus TCP", 16f, true).apply { setPadding(0, dp(4), 0, dp(2)) })
        root.addView(actionButton("КОПИРОВАТЬ ЖУРНАЛ", false) {
            copyLog(logView.text.toString())
        })

        logView = android.widget.EditText(this).apply {
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            isSingleLine = false
            setHorizontallyScrolling(false)
            gravity = android.view.Gravity.TOP
            isVerticalScrollBarEnabled = true
            isNestedScrollingEnabled = true
            showSoftInputOnFocus = false
            isCursorVisible = false
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setTextColor(0xFF20252B.toInt())
            setPadding(dp(6), dp(6), dp(6), dp(6))
            setBackgroundColor(0xFFFFFFFF.toInt())
            setText("Готов к тестированию. Команда уровня использует FC16, feature=2.\n")
        }
        logView.setOnLongClickListener {
            copyLog(logView.text.toString())
            true
        }
        logView.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_MOVE ->
                    view.parent?.requestDisallowInterceptTouchEvent(true)
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL ->
                    view.parent?.requestDisallowInterceptTouchEvent(false)
            }
            false
        }
        root.addView(logView, LinearLayout.LayoutParams(-1, dp(180)))
        val outer = ScrollView(this).apply {
            isFillViewport = true
            addView(root, android.view.ViewGroup.LayoutParams(-1, -2))
        }
        setContentView(outer)
    }

    private class ReliableTcp(private val report: (String) -> Unit) {
        private var socket: java.net.Socket? = null
        private var target = ""
        private var last = 0L
        fun close() {
            try { socket?.close() } catch (_: Exception) {}
            socket = null
            target = ""
        }
        fun exchange(host: String, port: Int, request: ByteArray): ByteArray {
            var failure: Exception? = null
            for (attempt in 1..3) {
                try {
                    val key = "$host:$port"
                    if (target != key || socket?.isConnected != true || socket?.isClosed != false) {
                        close()
                        report("подключение $key • попытка $attempt/3")
                        val fresh = java.net.Socket()
                        try {
                            fresh.connect(java.net.InetSocketAddress(host, port), 5000)
                            fresh.soTimeout = 5000
                            socket = fresh
                            target = key
                        } catch (e: Exception) {
                            try { fresh.close() } catch (_: Exception) {}
                            throw e
                        }
                        report("подключён $key")
                    }
                    val wait = 250 - (android.os.SystemClock.elapsedRealtime() - last)
                    if (last != 0L && wait > 0) Thread.sleep(wait)
                    val start = android.os.SystemClock.elapsedRealtime()
                    val current = socket ?: throw java.io.IOException("Нет TCP")
                    current.getOutputStream().apply { write(request); flush() }
                    last = android.os.SystemClock.elapsedRealtime()
                    val input = current.getInputStream()
                    val header = readExactly(input, 7)
                    val length = ((header[4].toInt() and 255) shl 8) or (header[5].toInt() and 255)
                    if (length !in 2..254) throw java.io.IOException("Некорректная длина Modbus: $length")
                    val result = header + readExactly(input, length - 1)
                    if (!result.copyOfRange(0, 2).contentEquals(request.copyOfRange(0, 2)) ||
                        result[6] != request[6] || (result[7] != request[7] && (result[7].toInt() and 255) != ((request[7].toInt() and 255) or 128))) {
                        throw java.io.IOException("Ответ Modbus не соответствует запросу")
                    }
                    report("FC${request[7].toInt() and 255}: ответ за ${android.os.SystemClock.elapsedRealtime() - start} мс")
                    return result
                } catch (e: java.io.IOException) {
                    failure = e
                    close()
                    report("отключён: ${e.message} • попытка $attempt/3")
                    if (attempt < 3) Thread.sleep(1000)
                }
            }
            throw failure ?: java.io.IOException("Ошибка TCP")
        }
        private fun readExactly(input: java.io.InputStream, count: Int): ByteArray {
            val data = ByteArray(count)
            var offset = 0
            while (offset < count) {
                val n = input.read(data, offset, count - offset)
                if (n < 0) throw java.io.EOFException("Соединение закрыто")
                offset += n
            }
            return data
        }
    }

    override fun onDestroy() {
        worker.execute { transport.close() }
        worker.shutdown()
        super.onDestroy()
    }

    private fun sendLevel(percent: Int, done: (Boolean) -> Unit = {}) = runTask("Уровень $percent%", done) { host ->
        val value = daliLevel(percent)
        val id = nextTx()
        val request = writeRequest(id, feature = 2, value = value)
        val response = transport.exchange(host, port, request)
        val accepted = verifyWrite(response, id)
        append("\nУРОВЕНЬ $percent% → DALI byte=$value\nTX: ${request.hex()}\nRX: ${response.hex()}\n$accepted")
        if (!accepted) throw java.io.IOException("Запись не подтверждена")
        Thread.sleep(500)
        readStatusInWorker(host)
    }

    private fun sendOnOff(on: Boolean, done: (Boolean) -> Unit = {}) = runTask(if (on) "Команда ВКЛ" else "Команда ВЫКЛ", done) { host ->
        val id = nextTx()
        val request = writeRequest(id, feature = 1, value = if (on) 1 else 0)
        val response = transport.exchange(host, port, request)
        val accepted = verifyWrite(response, id)
        append("\nКОМАНДА ${if (on) "ВКЛ" else "ВЫКЛ"}\nTX: ${request.hex()}\nRX: ${response.hex()}\n$accepted")
        if (!accepted) throw java.io.IOException("Запись не подтверждена")
        Thread.sleep(500)
        readStatusInWorker(host)
    }

    private fun readStatus() = runTask("Чтение состояния") { host -> readStatusInWorker(host) }

    private fun readStatusInWorker(host: String) {
        val id = nextTx()
        val request = statusRequest(id)
        val response = transport.exchange(host, port, request)
        val status = parseStatus(response, id)
        runOnUiThread { statusLabel.text = "Состояние ${lampName()}: ${if (status) "ВКЛ" else "ВЫКЛ"}" }
        append("\nЧТЕНИЕ СОСТОЯНИЯ FC23\nTX: ${request.hex()}\nRX: ${response.hex()}\nРезультат: ${if (status) "ВКЛ" else "ВЫКЛ"}")
    }

    private fun writeRequest(id: Int, feature: Int, value: Int): ByteArray {
        val b = ByteArray(21)
        b[0] = (id ushr 8).toByte(); b[1] = id.toByte()
        b[4] = 0; b[5] = 15; b[6] = unitId.toByte()
        b[7] = 0x10; b[8] = 0xA0.toByte(); b[9] = 0x29
        b[10] = 0; b[11] = 4; b[12] = 8
        b[13] = lampBus.toByte(); b[14] = lampAddress.toByte()
        b[15] = feature.toByte(); b[16] = value.toByte()
        return b
    }

    private fun statusRequest(id: Int): ByteArray {
        val b = ByteArray(21)
        b[0] = (id ushr 8).toByte(); b[1] = id.toByte()
        b[4] = 0; b[5] = 15; b[6] = unitId.toByte()
        b[7] = 0x17
        b[8] = 0x7D; b[9] = 0x01; b[10] = 0; b[11] = 4
        b[12] = 0xA4.toByte(); b[13] = 0x11; b[14] = 0; b[15] = 2
        b[16] = 4; b[17] = 1; b[18] = lampBus.toByte()
        b[19] = lampAddress.toByte(); b[20] = 2
        return b
    }

    private fun verifyWrite(reply: ByteArray, expectedTx: Int): Boolean {
        require(reply.size == 12) { "Ответ FC16: ожидалось 12 байт, получено ${reply.size}" }
        require(u16(reply, 0) == expectedTx) { "FC16: Transaction ID не совпадает" }
        require(u16(reply, 2) == 0 && u16(reply, 4) == 6) { "FC16: неверный MBAP заголовок" }
        require((reply[6].toInt() and 0xFF) == unitId) { "FC16: неверный Unit ID" }
        val fn = reply[7].toInt() and 0xFF
        if (fn == 0x90) throw IllegalStateException("Modbus exception code ${reply.getOrNull(8)?.toInt()?.and(0xFF)}")
        require(fn == 0x10) { "FC16: неверный код функции 0x${fn.toString(16)}" }
        require(u16(reply, 8) == 0xA029 && u16(reply, 10) == 4) { "FC16: контроллер подтвердил другие регистры" }
        return true
    }

    private fun parseStatus(reply: ByteArray, expectedTx: Int): Boolean {
        require(reply.size == 17) { "FC23: ожидалось 17 байт, получено ${reply.size}" }
        require(u16(reply, 0) == expectedTx) { "FC23: Transaction ID не совпадает" }
        require((reply[6].toInt() and 0xFF) == unitId) { "FC23: неверный Unit ID" }
        require((reply[7].toInt() and 0xFF) == 0x17) { "FC23: неверный код функции" }
        require((reply[12].toInt() and 0xFF) == 1) { "FC23: контроллер вернул ошибку" }
        require((reply[10].toInt() and 0xFF) == lampBus && (reply[11].toInt() and 0xFF) == lampAddress) {
            "FC23: ответ не от ${lampName()}"
        }
        return ((reply[13].toInt() and 0xFF) and 0x04) != 0
    }

    private fun daliLevel(percent: Int): Int {
        require(percent in 0..100)
        if (percent == 0) return 0
        if (percent == 100) return 254
        return (1.0 + ((log10(percent / 100.0) + 3.0) * 253.0 / 3.0))
            .roundToInt().coerceIn(1, 254)
    }

    private fun testNotice() {
        Toast.makeText(this, "Используйте следующий шаг теста", Toast.LENGTH_SHORT).show()
    }

    private fun refreshTest() {
        val active = step in steps.indices
        testLabel.text = if (active) "Шаг %02d/30 • %s".format(step + 1, stepName(steps[step])) else if (step == steps.size) "Тест завершён: 30/30" else "Тест не запущен"
        nextButton.isEnabled = active && !busy
        nextButton.text = if (active) "ШАГ %02d • %s".format(step + 1, stepName(steps[step])) else "СЛЕДУЮЩИЙ ШАГ"
    }

    private fun executeStep() {
        if (busy || step !in steps.indices) return
        val current = step
        val value = steps[current]
        append("\\n=== ШАГ %02d/30: %s ===".format(current + 1, stepName(value)))
        val done: (Boolean) -> Unit = { ok ->
            busy = false
            if (ok) {
                append("ШАГ %02d: завершён".format(current + 1))
                step++
                if (step == steps.size) append("=== ТЕСТ ЗАВЕРШЁН: 30/30 ===")
            } else append("ШАГ %02d: ошибка, повторите этот шаг".format(current + 1))
            refreshTest()
        }
        if (value >= 0) sendLevel(value, done) else sendOnOff(value == -2, done)
        refreshTest()
    }

    private fun runTask(name: String, done: (Boolean) -> Unit = {}, task: (String) -> Unit) {
        if (busy) return
        busy = true
        val target = host
        append("\n\n$name: выполняется…")
        worker.execute {
            var ok = false
            try { task(target); ok = true } catch (e: Exception) {
                append("\nОШИБКА: ${e.message ?: e.javaClass.simpleName}")
            }
            runOnUiThread { busy = false; done(ok) }
        }
    }

    private fun lampName() = "${if (lampBus == 1) "A" else "B"}$lampAddress"

    private fun isIpv4(value: String): Boolean {
        val parts = value.split('.')
        return parts.size == 4 && parts.all {
            it.isNotEmpty() && it.all { c -> c in '0'..'9' } &&
                (it.length == 1 || it[0] != '0') && (it.toIntOrNull() ?: -1) in 0..255
        }
    }

    private fun copyLog(value: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("DALI Tester", value))
        Toast.makeText(this, "Журнал скопирован", Toast.LENGTH_SHORT).show()
    }

    private fun append(message: String) {
        runOnUiThread {
            val stamp = java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.ROOT).format(java.util.Date())
            logView.append("[$stamp] $message\n")
        }
    }

    private fun actionButton(caption: String, primary: Boolean, action: () -> Unit): Button =
        Button(this).apply {
            text = caption
            isAllCaps = false
            textSize = 13f
            setTextColor(if (primary) 0xFFFFFFFF.toInt() else 0xFF20252B.toInt())
            setBackgroundColor(if (primary) 0xFFB7791F.toInt() else 0xFFE0E3E6.toInt())
            setOnClickListener { action() }
            layoutParams = LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(2); bottomMargin = dp(2) }
        }

    private fun text(value: String, size: Float, bold: Boolean = false) = TextView(this).apply {
        text = value; textSize = size; setTextColor(0xFF20252B.toInt())
        if (bold) typeface = Typeface.DEFAULT_BOLD
        setPadding(0, dp(2), 0, dp(2))
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()
    private fun nextTx() = tx.getAndUpdate { if (it >= 65535) 1 else it + 1 }
    private fun u16(b: ByteArray, i: Int) = ((b[i].toInt() and 255) shl 8) or (b[i+1].toInt() and 255)
    private fun ByteArray.hex() = joinToString(" ") { "%02X".format(it.toInt() and 255) }

}
