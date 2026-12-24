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
    private var host = "192.168.100.176"
    private val port = 502
    private val unitId = 0xFF
    private val lampBus = 1
    private val lampAddress = 1
    private val tx = AtomicInteger(1)
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var levelLabel: TextView
    private lateinit var statusLabel: TextView
    private lateinit var logView: TextView
    private lateinit var seek: SeekBar

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        host = getPreferences(Context.MODE_PRIVATE).getString("host", host) ?: host
        window.statusBarColor = 0xFF20252B.toInt()
        window.navigationBarColor = 0xFF20252B.toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 18, 20, 12)
            setBackgroundColor(0xFFF1F2F3.toInt())
        }
        val title = TextView(this).apply {
            text = "DALI LEVEL TESTER"
            textSize = 23f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF20252B.toInt())
        }
        root.addView(title)
        root.addView(text("Mean Well DCL-02  •  Modbus TCP", 14f))
        root.addView(text("Светильник: A1  |  Шина A, адрес 1", 18f, true))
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
            if (!isIpv4(value)) {
                Toast.makeText(this, "Введите корректный IPv4", Toast.LENGTH_SHORT).show()
            } else {
                host = value
                getPreferences(Context.MODE_PRIVATE).edit().putString("host", value).apply()
                statusLabel.text = "Состояние: не прочитано"
                append("Контроллер: $value:$port")
                Toast.makeText(this, "IP сохранён", Toast.LENGTH_SHORT).show()
            }
        })

        statusLabel = text("Состояние: не прочитано", 18f, true)
        statusLabel.setPadding(0, 18, 0, 10)
        root.addView(statusLabel)

        levelLabel = text("Уровень: 50%  •  DALI byte: ${daliLevel(50)}", 20f, true)
        levelLabel.setPadding(0, 16, 0, 4)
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

        root.addView(actionButton("ОТПРАВИТЬ УРОВЕНЬ", true) { sendLevel(seek.progress) })
        val onOff = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        onOff.addView(actionButton("ВЫКЛ (команда)", false) { sendOnOff(false) },
            LinearLayout.LayoutParams(0, dp(54), 1f))
        onOff.addView(actionButton("ВКЛ (команда)", false) { sendOnOff(true) },
            LinearLayout.LayoutParams(0, dp(54), 1f))
        root.addView(onOff)
        root.addView(actionButton("ПРОЧИТАТЬ СОСТОЯНИЕ", false) { readStatus() })
        root.addView(text("Журнал обмена Modbus TCP", 16f, true).apply { setPadding(0, 18, 0, 8) })
        root.addView(actionButton("КОПИРОВАТЬ ЖУРНАЛ", false) {
            copyLog(logView.text.toString())
        })

        logView = TextView(this).apply {
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setTextColor(0xFF20252B.toInt())
            setPadding(10, 10, 10, 10)
            setBackgroundColor(0xFFFFFFFF.toInt())
            text = "Готов к тестированию. Команда уровня использует FC16, feature=2.\n"
        }
        logView.setOnLongClickListener {
            copyLog(logView.text.toString())
            true
        }
        val scroll = ScrollView(this).apply { addView(logView) }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    private fun sendLevel(percent: Int) = runTask("Уровень $percent%") { host ->
        val value = daliLevel(percent)
        val id = nextTx()
        val request = writeRequest(id, feature = 2, value = value)
        val response = ModbusTcp(host, port).exchange(request)
        val accepted = verifyWrite(response, id)
        append("\nУРОВЕНЬ $percent% → DALI byte=$value\nTX: ${request.hex()}\nRX: ${response.hex()}\n$accepted")
        if (accepted) readStatusInWorker(host)
    }

    private fun sendOnOff(on: Boolean) = runTask(if (on) "Команда ВКЛ" else "Команда ВЫКЛ") { host ->
        val id = nextTx()
        val request = writeRequest(id, feature = 1, value = if (on) 1 else 0)
        val response = ModbusTcp(host, port).exchange(request)
        val accepted = verifyWrite(response, id)
        append("\nКОМАНДА ${if (on) "ВКЛ" else "ВЫКЛ"}\nTX: ${request.hex()}\nRX: ${response.hex()}\n$accepted")
        if (accepted) readStatusInWorker()
    }

    private fun readStatus() = runTask("Чтение состояния") { host -> readStatusInWorker(host) }

    private fun readStatusInWorker(host: String) {
        val id = nextTx()
        val request = statusRequest(id)
        val response = ModbusTcp(host, port).exchange(request)
        val status = parseStatus(response, id)
        runOnUiThread { statusLabel.text = "Состояние A1: ${if (status) "ВКЛ" else "ВЫКЛ"}" }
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
            "FC23: ответ не от A1"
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

    private fun runTask(name: String, task: (String) -> Unit) {
        val target = host
        append("\n\n$name: выполняется…")
        worker.execute {
            try { task(target) } catch (e: Exception) {
                append("\nОШИБКА: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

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
            logView.append(message)
            logView.append("\n")
        }
    }

    private fun actionButton(caption: String, primary: Boolean, action: () -> Unit): Button =
        Button(this).apply {
            text = caption
            isAllCaps = false
            textSize = 14f
            setTextColor(if (primary) 0xFFFFFFFF.toInt() else 0xFF20252B.toInt())
            setBackgroundColor(if (primary) 0xFFB7791F.toInt() else 0xFFE0E3E6.toInt())
            setOnClickListener { action() }
            layoutParams = LinearLayout.LayoutParams(-1, dp(54)).apply { topMargin = dp(5); bottomMargin = dp(5) }
        }

    private fun text(value: String, size: Float, bold: Boolean = false) = TextView(this).apply {
        text = value; textSize = size; setTextColor(0xFF20252B.toInt())
        if (bold) typeface = Typeface.DEFAULT_BOLD
        setPadding(0, dp(5), 0, dp(5))
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()
    private fun nextTx() = tx.getAndUpdate { if (it >= 65535) 1 else it + 1 }
    private fun u16(b: ByteArray, i: Int) = ((b[i].toInt() and 255) shl 8) or (b[i+1].toInt() and 255)
    private fun ByteArray.hex() = joinToString(" ") { "%02X".format(it.toInt() and 255) }

    override fun onDestroy() { worker.shutdownNow(); super.onDestroy() }
}
