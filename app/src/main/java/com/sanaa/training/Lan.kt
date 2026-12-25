package com.sanaa.training

import android.content.Context
import android.net.wifi.WifiManager
import java.net.*
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import kotlin.concurrent.thread
import kotlin.random.Random

// كل جهاز يبث حالته وطلقاته عبر UDP، دون خادم
class Lan(context: Context) {
    val id = Random.nextInt(1, Int.MAX_VALUE).toString()
    val inbox = ConcurrentLinkedQueue<List<String>>()
    private val port = 47777
    private val lock = (context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
        .createMulticastLock("sanaa")
    private var socket: DatagramSocket? = null
    private val sender = Executors.newSingleThreadExecutor()
    private var addresses = listOf<InetAddress>()
    val on get() = socket != null

    fun start() {
        if (on) return
        try {
            val s = DatagramSocket(null).apply {
                reuseAddress = true
                broadcast = true
                bind(InetSocketAddress(port))
            }
            socket = s
            lock.acquire()
            addresses = NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.interfaceAddresses }.mapNotNull { it.broadcast }
                .ifEmpty { listOf(InetAddress.getByName("255.255.255.255")) }
            thread {
                val buffer = ByteArray(256)
                while (!s.isClosed) try {
                    val packet = DatagramPacket(buffer, buffer.size)
                    s.receive(packet)
                    val m = String(packet.data, 0, packet.length).split(" ")
                    if (m.size > 2 && m[0] == "SBR1" && m[2] != id && inbox.size < 500) inbox.add(m)
                } catch (e: Exception) { }
            }
        } catch (e: Exception) { stop() }
    }

    fun send(type: String, vararg values: Any) {
        val s = socket ?: return
        val data = "SBR1 $type $id ${values.joinToString(" ")}".toByteArray()
        sender.execute {
            addresses.forEach { try { s.send(DatagramPacket(data, data.size, it, port)) } catch (e: Exception) { } }
        }
    }

    fun stop() {
        socket?.close()
        socket = null
        if (lock.isHeld) lock.release()
        inbox.clear()
    }
}
