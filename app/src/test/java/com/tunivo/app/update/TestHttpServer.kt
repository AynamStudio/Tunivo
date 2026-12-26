package com.tunivo.app.update

import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/** Minimal HTTP/1.1 server for tests (the JDK's own server is not on the Android unit-test classpath). */
class TestHttpServer {
    class Request(val path: String, val headers: Map<String, String>, val method: String = "GET")
    class Response(val status: Int, val body: ByteArray = ByteArray(0), val headers: Map<String, String> = emptyMap(), val sendOnly: Int = -1)

    private val socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    private val handlers = CopyOnWriteArrayList<Pair<String, (Request) -> Response>>()
    val port: Int get() = socket.localPort
    val requests = CopyOnWriteArrayList<Request>()

    fun handle(prefix: String, handler: (Request) -> Response) { handlers.add(0, prefix to handler) }

    fun start() {
        thread(isDaemon = true, name = "test-http-server") {
            while (!socket.isClosed) {
                val client = try { socket.accept() } catch (_: Exception) { return@thread }
                thread(isDaemon = true) { serve(client) }
            }
        }
    }

    fun stop() = runCatching { socket.close() }

    private fun serve(client: Socket) = client.use { c ->
        runCatching {
            val reader = BufferedReader(InputStreamReader(c.getInputStream(), Charsets.ISO_8859_1))
            val line = reader.readLine() ?: return@runCatching
            val path = line.split(' ').getOrElse(1) { "/" }
            val headers = mutableMapOf<String, String>()
            while (true) {
                val h = reader.readLine() ?: break
                if (h.isEmpty()) break
                val i = h.indexOf(':')
                if (i > 0) headers[h.substring(0, i).trim().lowercase()] = h.substring(i + 1).trim()
            }
            val request = Request(path, headers, line.substringBefore(' '))
            requests += request
            val response = handlers.firstOrNull { path.startsWith(it.first) }?.second?.invoke(request) ?: Response(404)
            val out = c.getOutputStream()
            val head = StringBuilder("HTTP/1.1 ${response.status} X\r\nContent-Length: ${response.body.size}\r\nConnection: close\r\n")
            response.headers.forEach { (k, v) -> head.append("$k: $v\r\n") }
            head.append("\r\n")
            out.write(head.toString().toByteArray(Charsets.ISO_8859_1))
            val n = if (response.sendOnly in 0 until response.body.size) response.sendOnly else response.body.size
            out.write(response.body, 0, n)
            out.flush()
        }
    }
}
