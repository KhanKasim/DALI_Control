package ru.dalicontrol

import android.app.Activity
import android.os.Bundle
import android.graphics.Typeface
import android.view.Gravity
import android.widget.*
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class MainActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val tx = AtomicInteger(1)
    private lateinit var host: EditText
    private lateinit var log: TextView
    private val lamps = listOf(
        LampAddress(1, 0, "A0"), LampAddress(1, 1, "A1"),
        LampAddress(2, 0, "B0"), LampAddress(2, 1, "B1")
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 24, 20, 16)
            setBackgroundColor(0xFF20252B.toInt())
        }
        val title = TextView(this).apply {
            text = "DALI CONTROL  /  TEST 0.2.0"
            textSize = 21f; setTextColor(0xFFFFB74D.toInt())
            typeface = Typeface.DEFAULT_BOLD
        }
        root.addView(title)
        val subtitle = TextView(this).apply {
            text = "Mean Well DCL-02 • Modbus TCP"
            textSize = 14f; setTextColor(0xFFE0E0E0.toInt())
        }
        root.addView(subtitle)
        host = EditText(this).apply {
            setSingleLine(true); setText("192.168.100.176")
            hint = "IP контроллера"; setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFFAAAAAA.toInt())
        }
        root.addView(host)
        lamps.forEach { lamp ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val name = TextView(this).apply {
                text = lamp.label; textSize = 18f
                setTextColor(0xFFFFFFFF.toInt())
                typeface = Typeface.DEFAULT_BOLD
            }
            row.addView(name, LinearLayout.LayoutParams(0, -2, 1f))
            val read = Button(this).apply {
                text = "СТАТУС"
                setOnClickListener { readLamp(lamp) }
            }
            val on = Button(this).apply {
                text = "ON"
                setOnClickListener { setLamp(lamp, true) }
            }
            val off = Button(this).apply {
                text = "OFF"
                setOnClickListener { setLamp(lamp, false) }
            }
            row.addView(read); row.addView(on); row.addView(off)
            root.addView(row)
        }
        log = TextView(this).apply {
            text = "Готово. Проверь IP и подключение к Wi-Fi контроллера."
            textSize = 14f; setTextColor(0xFFE0E0E0.toInt())
        }
        val scroll = ScrollView(this).apply { addView(log) }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    private fun readLamp(lamp: LampAddress) {
        runNetwork("Чтение ${lamp.label}") {
            val id = nextTx()
            val reply = ModbusTcp(host.text.toString().trim()).exchange(Dlc02Protocol.readStatus(id, lamp))
            val s = Dlc02Protocol.parseStatus(reply, id, lamp)
            "${lamp.label}: ${if (s.on) "ВКЛ" else "ВЫКЛ"}; авария драйвера=${s.driverFault}; авария лампы=${s.lampFault}"
        }
    }

    private fun setLamp(lamp: LampAddress, on: Boolean) {
        runNetwork("Команда ${lamp.label}") {
            val id = nextTx()
            val reply = ModbusTcp(host.text.toString().trim()).exchange(Dlc02Protocol.setLamp(id, lamp, on))
            require(reply.size == 12) { "Ответ FC16: ожидалось 12 байт, получено ${reply.size}" }
            require((reply[0].toInt() and 0xFF) == (id ushr 8) &&
                    (reply[1].toInt() and 0xFF) == (id and 0xFF)) { "Не совпадает Transaction ID ответа FC16" }
            require((reply[7].toInt() and 0xFF) == 0x10) { "Неверный код функции в ответе FC16" }
            require((reply[8].toInt() and 0xFF) == 0xA0 &&
                    (reply[9].toInt() and 0xFF) == 0x29 &&
                    (reply[10].toInt() and 0xFF) == 0 &&
                    (reply[11].toInt() and 0xFF) == 4) { "Ответ FC16 не подтверждает нужный диапазон регистров" }
            "Команда ${if (on) "ON" else "OFF"} для ${lamp.label} принята. Нажми СТАТУС для проверки."
        }
    }

    private fun runNetwork(label: String, task: () -> String) {
        append("$label: выполняется…")
        worker.execute {
            val result = try { task() } catch (e: Exception) { "ОШИБКА: ${e.message ?: e.javaClass.simpleName}" }
            runOnUiThread { append(result) }
        }
    }

    private fun append(message: String) {
        log.append("\n\n$message")
    }

    private fun nextTx(): Int = tx.updateAndGet { if (it >= 65535) 1 else it + 1 }

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }
}
