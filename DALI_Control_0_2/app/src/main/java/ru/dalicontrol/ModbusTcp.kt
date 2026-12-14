package ru.dalicontrol

import java.io.EOFException
import java.net.InetSocketAddress
import java.net.Socket

class ModbusTcp(private val host: String, private val port: Int = 502) {
    fun exchange(request: ByteArray): ByteArray {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(host, port), 2500)
            socket.soTimeout = 2500
            val out = socket.getOutputStream()
            out.write(request)
            out.flush()
            val input = socket.getInputStream()
            val header = readExactly(input, 7)
            val length = ((header[4].toInt() and 0xFF) shl 8) or (header[5].toInt() and 0xFF)
            require(length in 2..254) { "Некорректная длина Modbus: $length" }
            val tail = readExactly(input, length - 1)
            return header + tail
        }
    }

    private fun readExactly(input: java.io.InputStream, count: Int): ByteArray {
        val result = ByteArray(count)
        var offset = 0
        while (offset < count) {
            val n = input.read(result, offset, count - offset)
            if (n < 0) throw EOFException("Соединение закрыто до полного ответа")
            offset += n
        }
        return result
    }
}
