package ru.dalicontrol

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
            text = "DALI CONTROL  /  DIAGNOSTICS 0.2.3"
            textSize = 21f
            setTextColor(0xFFFFB74D.toInt())
            typeface = Typeface.DEFAULT_BOLD
        }
        root.addView(title)
        val subtitle = TextView(this).apply {
            text = "Mean Well DCL-02 • Modbus TCP • FC16 HEX log"
            textSize = 14f
            setTextColor(0xFFE0E0E0.toInt())
        }
        root.addView(subtitle)
        host = EditText(this).apply {
            setSingleLine(true)
            setText("192.168.100.176")
            hint = "IP контроллера"
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFFAAAAAA.toInt())
        }
        root.addView(host)
        lamps.forEach { lamp ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val name = TextView(this).apply {
                text = lamp.label
                textSize = 18f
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
            row.addView(read)
            row.addView(on)
            row.addView(off)
            root.addView(row)
        }
        log = TextView(this).apply {
            text = "Готово. Проверь IP и подключение к Wi-Fi контроллера."
            textSize = 14f
            setTextColor(0xFFE0E0E0.toInt())
        }
        val copyLog = Button(this).apply {
            text = "КОПИРОВАТЬ ЖУРНАЛ"
            setOnClickListener {
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("DALI Control diagnostic log", log.text))
                Toast.makeText(this@MainActivity, "Журнал скопирован. Вставь его в чат.", Toast.LENGTH_LONG).show()
            }
        }
        root.addView(copyLog, LinearLayout.LayoutParams(-1, -2))

        val scroll = ScrollView(this).apply { addView(log) }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    private fun readLamp(lamp: LampAddress) {
        runNetwork("Чтение ${lamp.label}") {
            val id = nextTx()
            val request = Dlc02Protocol.readStatus(id, lamp)
            val reply = ModbusTcp(host.text.toString().trim()).exchange(request)
            val s = Dlc02Protocol.parseStatus(reply, id, lamp)
            "${lamp.label}: ${if (s.on) "ВКЛ" else "ВЫКЛ"}; авария драйвера=${s.driverFault}; авария лампы=${s.lampFault}"
        }
    }

    private fun setLamp(lamp: LampAddress, on: Boolean) {
        runNetwork("Команда ${lamp.label}") {
            val id = nextTx()
            val request = Dlc02Protocol.setLamp(id, lamp, on)
            val requestHex = request.toHex()
            val reply = try {
                ModbusTcp(host.text.toString().trim()).exchange(request)
            } catch (e: Exception) {
                return@runNetwork buildString {
                    append("FC16 ${lamp.label} ${if (on) "ON" else "OFF"}: ошибка обмена\n")
                    append("TX: $id\nREQ: $requestHex\n")
                    append("ОШИБКА СОЕДИНЕНИЯ: ${e.message ?: e.javaClass.simpleName}")
                }
            }

            val responseHex = reply.toHex()
            val diagnosis = diagnoseFc16Reply(reply, id)
            buildString {
                append("FC16 ${lamp.label} ${if (on) "ON" else "OFF"}: $diagnosis\n")
                append("TX: $id\nREQ (${request.size} байт): $requestHex\n")
                append("RESP (${reply.size} байт): $responseHex")
            }
        }
    }

    private fun diagnoseFc16Reply(reply: ByteArray, expectedTx: Int): String {
        if (reply.size < 8) return "Слишком короткий ответ Modbus TCP"

        val txId = u16(reply, 0)
        val protocolId = u16(reply, 2)
        val mbapLength = u16(reply, 4)
        val unitId = reply[6].toInt() and 0xFF
        val function = reply[7].toInt() and 0xFF

        if (txId != expectedTx) return "ОШИБКА: Transaction ID ответа $txId, ожидался $expectedTx"
        if (protocolId != 0) return "ОШИБКА: Protocol ID=$protocolId, ожидался 0"
        if (mbapLength != reply.size - 6) {
            return "ОШИБКА: MBAP Length=$mbapLength, фактическая длина=${reply.size - 6}"
        }
        if (unitId != 0xFF) return "ОШИБКА: Unit ID=0x${unitId.toString(16).uppercase()}, ожидался FF"

        if (function == 0x90) {
            val exceptionCode = if (reply.size >= 9) reply[8].toInt() and 0xFF else -1
            return "MODBUS EXCEPTION: FC16 отклонена; код ${exceptionCode.describeModbusException()}"
        }
        if (function != 0x10) {
            return "ОШИБКА: код функции ответа 0x${function.toString(16).uppercase()}, ожидался 0x10"
        }
        if (reply.size != 12) return "ОШИБКА: обычный ответ FC16 должен быть 12 байт"
        if ((reply[8].toInt() and 0xFF) != 0xA0 ||
            (reply[9].toInt() and 0xFF) != 0x29 ||
            u16(reply, 10) != 4
        ) {
            return "ОШИБКА: ответ не подтверждает регистры 0xA029, количество 4"
        }
        return "ПОДТВЕРЖДЕНО: контроллер принял запись регистров 0xA029–0xA02C"
    }

    private fun Int.describeModbusException(): String {
        val meaning = when (this) {
            1 -> "01 (Illegal Function — недопустимая функция)"
            2 -> "02 (Illegal Data Address — недопустимый адрес данных)"
            3 -> "03 (Illegal Data Value — недопустимое значение данных)"
            4 -> "04 (Slave Device Failure — внутренняя ошибка устройства)"
            5 -> "05 (Acknowledge — команда принята, обработка продолжается)"
            6 -> "06 (Slave Device Busy — устройство занято)"
            10 -> "0A (Gateway Path Unavailable — путь шлюза недоступен)"
            11 -> "0B (Gateway Target Failed to Respond — целевое устройство не ответило)"
            -1 -> "не удалось прочитать"
            else -> "0x${toString(16).uppercase().padStart(2, '0')} (неизвестный код)"
        }
        return meaning
    }

    private fun u16(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 8) or (bytes[offset + 1].toInt() and 0xFF)

    private fun ByteArray.toHex(): String =
        joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }

    private fun runNetwork(label: String, task: () -> String) {
        append("$label: выполняется…")
        worker.execute {
            val result = try {
                task()
            } catch (e: Exception) {
                "ОШИБКА: ${e.message ?: e.javaClass.simpleName}"
            }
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
