package ru.dalileveltester

import java.io.EOFException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket

class ModbusTcp(private val host: String, private val port: Int) {
    fun exchange(request: ByteArray): ByteArray {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(host, port), 2500)
            socket.soTimeout = 2500
            synchronized(this) {
                val wait = lastRequestMs + 100 - System.currentTimeMillis()
                if (lastRequestMs != 0L && wait > 0) Thread.sleep(wait)
                lastRequestMs = System.currentTimeMillis()
            }
            socket.getOutputStream().apply { write(request); flush() }
            val input = socket.getInputStream()
            val header = readExactly(input, 7)
            val length = ((header[4].toInt() and 255) shl 8) or (header[5].toInt() and 255)
            require(length in 2..254) { "Некорректная длина Modbus: $length" }
            return header + readExactly(input, length - 1)
        }
    }

    private fun readExactly(input: InputStream, count: Int): ByteArray {
        val data = ByteArray(count)
        var offset = 0
        while (offset < count) {
            val n = input.read(data, offset, count - offset)
            if (n < 0) throw EOFException("Соединение закрыто до полного ответа")
            offset += n
        }
        return data
    }

    companion object { @Volatile private var lastRequestMs = 0L }
}
