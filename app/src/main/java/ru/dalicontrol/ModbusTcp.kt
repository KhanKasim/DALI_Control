package ru.dalicontrol

import java.io.EOFException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket

data class ModbusExchangeResult(
    val response: ByteArray? = null,
    val error: String? = null
)

class ModbusTcp(private val host: String, private val port: Int = 502) {
    // Execute dependent Modbus requests over one TCP connection.
    // The callback receives a synchronous request/response function; each response
    // is fully consumed before the next request is sent.
    fun <T> withSession(block: ((ByteArray) -> ByteArray) -> T): T {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
            socket.soTimeout = READ_TIMEOUT_MS
            val output = socket.getOutputStream()
            val input = socket.getInputStream()
            val exchange: (ByteArray) -> ByteArray = { request ->
                waitForRequestSlot(MIN_REQUEST_INTERVAL_MS)
                output.write(request)
                output.flush()
                readResponse(input)
            }
            return block(exchange)
        }
    }

    fun exchange(
        request: ByteArray,
        minRequestIntervalMs: Long = MIN_REQUEST_INTERVAL_MS,
        readTimeoutMs: Int = READ_TIMEOUT_MS
    ): ByteArray {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
            socket.soTimeout = readTimeoutMs
            waitForRequestSlot(minRequestIntervalMs)
            val output = socket.getOutputStream()
            output.write(request)
            output.flush()
            return readResponse(socket.getInputStream())
        }
    }

    // One TCP session, strictly sequential requests, no Modbus pipelining.
    fun exchangeSequence(
        requests: List<ByteArray>,
        minRequestIntervalMs: Long = MIN_REQUEST_INTERVAL_MS,
        readTimeoutMs: Int = READ_TIMEOUT_MS
    ): List<ModbusExchangeResult> {
        if (requests.isEmpty()) return emptyList()
        val results = ArrayList<ModbusExchangeResult>(requests.size)
        Socket().use { socket ->
            try {
                socket.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
                socket.soTimeout = readTimeoutMs
            } catch (e: Exception) {
                val message = e.message ?: e.javaClass.simpleName
                repeat(requests.size) { results.add(ModbusExchangeResult(error = "Подключение: $message")) }
                return results
            }
            val output = socket.getOutputStream()
            val input = socket.getInputStream()
            for (index in requests.indices) {
                try {
                    waitForRequestSlot(minRequestIntervalMs)
                    output.write(requests[index])
                    output.flush()
                    results.add(ModbusExchangeResult(response = readResponse(input)))
                } catch (e: Exception) {
                    val message = e.message ?: e.javaClass.simpleName
                    results.add(ModbusExchangeResult(error = message))
                    for (remaining in index + 1 until requests.size) {
                        results.add(ModbusExchangeResult(error = "Не отправлено: соединение прервано после предыдущей ошибки"))
                    }
                    break
                }
            }
        }
        return results
    }

    private fun readResponse(input: InputStream): ByteArray {
        val header = readExactly(input, 7)
        val length = ((header[4].toInt() and 0xFF) shl 8) or (header[5].toInt() and 0xFF)
        require(length in 2..254) { "Некорректная длина Modbus: $length" }
        return header + readExactly(input, length - 1)
    }

    private fun readExactly(input: InputStream, count: Int): ByteArray {
        val result = ByteArray(count)
        var offset = 0
        while (offset < count) {
            val n = input.read(result, offset, count - offset)
            if (n < 0) throw EOFException("Соединение закрыто до полного ответа")
            offset += n
        }
        return result
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 2500
        private const val READ_TIMEOUT_MS = 2500
        private const val MIN_REQUEST_INTERVAL_MS = 100L
        @Volatile private var lastRequestNanos: Long = 0L

        @Synchronized
        private fun waitForRequestSlot(minIntervalMs: Long = MIN_REQUEST_INTERVAL_MS) {
            val intervalNanos = minIntervalMs * 1_000_000L
            val waitNanos = lastRequestNanos + intervalNanos - System.nanoTime()
            if (lastRequestNanos != 0L && waitNanos > 0L) {
                Thread.sleep(waitNanos / 1_000_000L, (waitNanos % 1_000_000L).toInt())
            }
            lastRequestNanos = System.nanoTime()
        }
    }
}
