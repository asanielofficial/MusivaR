package com.varispeed.player.together

import android.content.Context
import android.net.wifi.WifiManager
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlin.concurrent.thread

/** A way to get sealed messages to the other phones. Callbacks arrive on background threads. */
interface Link {
    fun send(data: ByteArray)
    fun close()
}

private const val MAX_FRAME = 512 * 1024
private const val DISCOVERY_PORT = 47811
private const val ASK = "MVLT?"
private const val ANSWER = "MVLT!"

/** Free public MQTT brokers (TLS). The index is part of the room code, so only add to the end. */
val RELAYS = listOf("broker.emqx.io" to 8883, "broker.hivemq.com" to 8883)

/** The internet route. Reconnects by itself until closed. */
class RelayLink(
    private val relay: Int,
    private val subscribeTo: String,
    private val publishTo: String,
    private val onMessage: (ByteArray) -> Unit,
    private val onState: (Boolean) -> Unit,
) : Link {
    @Volatile private var closed = false
    @Volatile private var socket: SSLSocket? = null
    @Volatile private var ready = false
    private val writer = Executors.newSingleThreadExecutor()

    init {
        thread(name = "lt-relay", isDaemon = true) { run() }
        thread(name = "lt-relay-ping", isDaemon = true) {
            while (!closed) {
                Thread.sleep(20_000)
                if (ready) write(Mqtt.ping())
            }
        }
    }

    private fun run() {
        var wait = 1000L
        while (!closed) {
            try {
                val (host, port) = RELAYS[relay.coerceIn(0, RELAYS.size - 1)]
                val raw = Socket()
                raw.connect(InetSocketAddress(host, port), 8000)
                val s = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(raw, host, port, true) as SSLSocket
                // Without this Java checks the certificate chain but not that it belongs to this host.
                s.sslParameters = s.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
                s.soTimeout = 60_000
                s.startHandshake()
                socket = s
                val id = "mv" + java.util.UUID.randomUUID().toString().replace("-", "").take(20)
                s.outputStream.write(Mqtt.connect(id, 30))
                s.outputStream.flush()
                val input = s.inputStream
                val (ack, body) = readPacket(input)
                if (ack shr 4 != 2 || body.size < 2 || body[1].toInt() != 0) error("relay refused")
                s.outputStream.write(Mqtt.subscribe(subscribeTo))
                s.outputStream.flush()
                ready = true
                wait = 1000L
                onState(true)
                while (!closed) {
                    val (first, data) = readPacket(input)
                    if (first shr 4 == 3) Mqtt.payloadOf(data)?.let(onMessage)
                }
            } catch (e: Exception) {
                // Lost or never connected: try again a little later.
            }
            val was = ready
            ready = false
            runCatching { socket?.close() }
            if (closed) break
            if (was) onState(false)
            Thread.sleep(wait)
            wait = (wait * 2).coerceAtMost(15_000)
        }
    }

    private fun readPacket(input: InputStream): Pair<Int, ByteArray> {
        fun byte(): Int = input.read().also { if (it < 0) error("closed") }
        val first = byte()
        var length = 0
        var shift = 0
        while (true) {
            val b = byte()
            length += (b and 0x7f) shl shift
            if (b and 0x80 == 0) break
            shift += 7
            if (shift > 21) error("bad length")
        }
        if (length > MAX_FRAME) error("too big")
        val body = ByteArray(length)
        DataInputStream(input).readFully(body)
        return first to body
    }

    private fun write(packet: ByteArray) {
        writer.execute {
            runCatching { socket?.outputStream?.apply { write(packet); flush() } }
                .onFailure { runCatching { socket?.close() } }
        }
    }

    override fun send(data: ByteArray) {
        if (ready) write(Mqtt.publish(publishTo, data))
    }

    override fun close() {
        closed = true
        ready = false
        writer.execute { runCatching { socket?.close() } }
        writer.shutdown()
    }
}

/** One TCP connection carrying length-prefixed messages. */
private class Framed(val socket: Socket, onMessage: (ByteArray) -> Unit, onClosed: (Framed) -> Unit) {
    private val writer = Executors.newSingleThreadExecutor()
    private val out = DataOutputStream(socket.getOutputStream())

    init {
        thread(name = "lt-lan", isDaemon = true) {
            try {
                val input = DataInputStream(socket.getInputStream())
                while (true) {
                    val n = input.readInt()
                    if (n <= 0 || n > MAX_FRAME) break
                    val b = ByteArray(n)
                    input.readFully(b)
                    onMessage(b)
                }
            } catch (e: Exception) {
                // connection gone
            }
            close()
            onClosed(this)
        }
    }

    fun send(data: ByteArray) {
        if (writer.isShutdown) return
        runCatching {
            writer.execute { runCatching { out.writeInt(data.size); out.write(data); out.flush() }.onFailure { runCatching { socket.close() } } }
        }
    }

    fun close() {
        runCatching { socket.close() }
        writer.shutdown()
    }
}

/** The host's side of the Wi-Fi route: answers "who has this room?" broadcasts and accepts listeners. */
class LanHost(context: Context, private val topic: String, private val onMessage: (ByteArray) -> Unit) : Link {
    private val server = ServerSocket(0)
    private var udp: DatagramSocket? = null
    private val clients = CopyOnWriteArrayList<Framed>()
    private val lock = runCatching {
        (context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
            .createMulticastLock("musivar-lt").apply { setReferenceCounted(false); acquire() }
    }.getOrNull()

    init {
        thread(name = "lt-accept", isDaemon = true) {
            while (!server.isClosed) {
                val s = runCatching { server.accept() }.getOrNull() ?: continue
                if (clients.size >= 16) { runCatching { s.close() }; continue }
                s.tcpNoDelay = true
                clients.add(Framed(s, onMessage) { clients.remove(it) })
            }
        }
        thread(name = "lt-discover", isDaemon = true) {
            val d = runCatching {
                DatagramSocket(null).apply { reuseAddress = true; bind(InetSocketAddress(DISCOVERY_PORT)) }
            }.getOrNull() ?: return@thread
            udp = d
            val buf = ByteArray(128)
            while (!d.isClosed) {
                runCatching {
                    val p = DatagramPacket(buf, buf.size)
                    d.receive(p)
                    if (String(p.data, 0, p.length) == ASK + topic) {
                        val reply = (ANSWER + topic + ":" + server.localPort).toByteArray()
                        d.send(DatagramPacket(reply, reply.size, p.socketAddress))
                    }
                }
            }
        }
    }

    override fun send(data: ByteArray) { clients.forEach { it.send(data) } }

    override fun close() {
        runCatching { server.close() }
        runCatching { udp?.close() }
        clients.forEach { it.close() }
        clients.clear()
        runCatching { lock?.release() }
    }
}

/** A listener's side of the Wi-Fi route. */
class LanGuest private constructor(socket: Socket, onMessage: (ByteArray) -> Unit, onClosed: () -> Unit) : Link {
    private val link = Framed(socket, onMessage) { onClosed() }
    override fun send(data: ByteArray) = link.send(data)
    override fun close() = link.close()

    companion object {
        /** Blocking: looks for the room on this network for about two seconds. Null when it is not here. */
        fun find(topic: String, onMessage: (ByteArray) -> Unit, onClosed: () -> Unit): LanGuest? = runCatching {
            DatagramSocket().use { d ->
                d.broadcast = true
                d.soTimeout = 500
                val ask = (ASK + topic).toByteArray()
                val targets = mutableListOf(InetAddress.getByName("255.255.255.255"))
                runCatching {
                    NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
                        .forEach { n -> n.interfaceAddresses.mapNotNull { it.broadcast }.forEach { targets.add(it) } }
                }
                val buf = ByteArray(128)
                repeat(4) {
                    targets.forEach { a -> runCatching { d.send(DatagramPacket(ask, ask.size, a, DISCOVERY_PORT)) } }
                    val p = DatagramPacket(buf, buf.size)
                    val got = runCatching { d.receive(p) }.isSuccess
                    val text = if (got) String(p.data, 0, p.length) else ""
                    if (text.startsWith("$ANSWER$topic:")) {
                        val s = Socket()
                        s.connect(InetSocketAddress(p.address, text.substringAfterLast(':').toInt()), 2000)
                        s.tcpNoDelay = true
                        return@runCatching LanGuest(s, onMessage, onClosed)
                    }
                }
                null
            }
        }.getOrNull()
    }
}
