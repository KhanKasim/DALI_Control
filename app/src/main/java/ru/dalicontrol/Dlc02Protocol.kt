package ru.dalicontrol

import kotlin.math.log10
import kotlin.math.roundToInt

data class LampAddress(val bus: Int, val address: Int, val label: String)

object Dlc02Protocol {
    // FC23: Read/Write Multiple Registers; bus=1 for A, bus=2 for B.
    // The FC23 status payload order remains [serial, bus, address, selector].
    fun readStatus(tx: Int, lamp: LampAddress): ByteArray {
        val b = ByteArray(21)
        b[0] = (tx ushr 8).toByte(); b[1] = tx.toByte()
        b[2] = 0; b[3] = 0; b[4] = 0; b[5] = 15; b[6] = 0xFF.toByte()
        b[7] = 0x17
        b[8] = 0x7D; b[9] = 0x01; b[10] = 0; b[11] = 4
        b[12] = 0xA4.toByte(); b[13] = 0x11; b[14] = 0; b[15] = 2
        b[16] = 4; b[17] = 1; b[18] = lamp.bus.toByte()
        b[19] = lamp.address.toByte(); b[20] = 2
        return b
    }

    // FC16: Write Multiple Registers. Per Mean Well DCL-02 register map,
    // payload order is [bus ID, device address, feature selection, value, 0, 0, 0, 0].
    // Bus ID: 1=DALI A, 2=DALI B. Feature selection 1=ON/OFF.
    fun setLamp(tx: Int, lamp: LampAddress, on: Boolean): ByteArray {
        val b = ByteArray(21)
        b[0] = (tx ushr 8).toByte(); b[1] = tx.toByte()
        b[2] = 0; b[3] = 0; b[4] = 0; b[5] = 15; b[6] = 0xFF.toByte()
        b[7] = 0x10; b[8] = 0xA0.toByte(); b[9] = 0x29
        b[10] = 0; b[11] = 4; b[12] = 8
        b[13] = lamp.bus.toByte()
        b[14] = lamp.address.toByte()
        b[15] = 1 // Feature selection: ON/OFF
        b[16] = if (on) 1 else 0
        // Remaining four data bytes are zero.
        return b
    }

    // Feature 2: brightness value 0..254 in the FC16 control block.
    fun setBrightness(tx: Int, lamp: LampAddress, percent: Int): ByteArray {
        require(percent in 1..99)
        // Convert user percentage to the standard logarithmic DALI arc-power level.
        // DALI levels 1..254 represent approximately 0.1%..100% light output.
        val value = (1.0 + ((log10(percent / 100.0) + 3.0) * 253.0 / 3.0))
            .roundToInt().coerceIn(1, 254)
        val b = ByteArray(21)
        b[0] = (tx ushr 8).toByte(); b[1] = tx.toByte()
        b[2] = 0; b[3] = 0; b[4] = 0; b[5] = 15; b[6] = 0xFF.toByte()
        b[7] = 0x10; b[8] = 0xA0.toByte(); b[9] = 0x29
        b[10] = 0; b[11] = 4; b[12] = 8
        b[13] = lamp.bus.toByte(); b[14] = lamp.address.toByte()
        b[15] = 2; b[16] = value.toByte()
        return b
    }

    // Relay control: FC16 to holding registers 43001..43004 (0xA7F9).
    // Each relay occupies the first byte of its register; the second byte is reserved.
    fun setRelays(tx: Int, states: List<Boolean>): ByteArray {
        require(states.size == 4)
        val b = ByteArray(21)
        b[0] = (tx ushr 8).toByte(); b[1] = tx.toByte()
        b[2] = 0; b[3] = 0; b[4] = 0; b[5] = 15; b[6] = 0xFF.toByte()
        b[7] = 0x10; b[8] = 0xA7.toByte(); b[9] = 0xF9.toByte()
        b[10] = 0; b[11] = 4; b[12] = 8
        for (i in 0..3) {
            b[13 + i * 2] = if (states[i]) 1 else 0
            b[14 + i * 2] = 0
        }
        return b
    }

    // FC03: read input registers 33001..33004 (0x80E9).
    fun readRelays(tx: Int): ByteArray {
        val b = ByteArray(12)
        b[0] = (tx ushr 8).toByte(); b[1] = tx.toByte()
        b[2] = 0; b[3] = 0; b[4] = 0; b[5] = 6; b[6] = 0xFF.toByte()
        b[7] = 0x03; b[8] = 0x80.toByte(); b[9] = 0xE9.toByte()
        b[10] = 0; b[11] = 4
        return b
    }

    data class RelayStatus(val states: List<Boolean>)

    fun parseRelays(reply: ByteArray, expectedTx: Int): RelayStatus {
        require(reply.size == 17) { "Ожидалось 17 байт ответа реле, получено ${reply.size}" }
        val actualTx = ((reply[0].toInt() and 0xFF) shl 8) or (reply[1].toInt() and 0xFF)
        require(actualTx == expectedTx) { "Не совпадает Transaction ID ответа реле" }
        require((reply[6].toInt() and 0xFF) == 0xFF) { "Неверный Unit ID ответа реле" }
        require((reply[7].toInt() and 0xFF) == 0x03) { "Неожиданный код функции при чтении реле" }
        require((reply[8].toInt() and 0xFF) == 8) { "Неверная длина данных реле" }
        return RelayStatus((0..3).map { (reply[9 + it * 2].toInt() and 0xFF) == 1 })
    }

    data class Status(val on: Boolean, val driverFault: Boolean, val lampFault: Boolean)

    fun parseStatus(reply: ByteArray, expectedTx: Int, lamp: LampAddress): Status {
        require(reply.size == 17) { "Ожидалось 17 байт, получено ${reply.size}" }
        val tx = ((reply[0].toInt() and 0xFF) shl 8) or (reply[1].toInt() and 0xFF)
        require(tx == expectedTx) { "Не совпадает Transaction ID" }
        require((reply[6].toInt() and 0xFF) == 0xFF) { "Неверный Unit ID" }
        require((reply[7].toInt() and 0xFF) == 0x17) { "Неожиданный код функции" }
        require((reply[12].toInt() and 0xFF) == 1) { "DCL-02 вернул ошибку команды" }
        require((reply[10].toInt() and 0xFF) == lamp.bus) { "Ответ от другой шины" }
        require((reply[11].toInt() and 0xFF) == lamp.address) { "Ответ от другого адреса" }
        val bits = reply[13].toInt() and 0xFF
        return Status(
            on = (bits and 0x04) != 0,
            driverFault = (bits and 0x01) != 0,
            lampFault = (bits and 0x02) != 0
        )
    }
}
