package com.omvapp.android

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.MulticastSocket

/**
 * Wake-on-LAN（远程唤醒）工具类。
 * 根据服务器 IP 与子网掩码计算定向广播地址，发送标准 102 字节魔术唤醒包。
 */
object WolSender {

    private val MAC_REGEX = Regex("^([0-9A-Fa-f]{2}[:-]){5}[0-9A-Fa-f]{2}$")
    private val IPV4_REGEX = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$")

    fun isValidMac(mac: String): Boolean = MAC_REGEX.matches(mac.trim())

    fun parseMacBytes(mac: String): ByteArray {
        val clean = mac.trim()
        require(isValidMac(clean)) { "Invalid MAC address" }
        val parts = clean.split(":", "-")
        return ByteArray(6) { i -> parts[i].toInt(16).toByte() }
    }

    /** 校验是否为合法的 IPv4 子网掩码（高位连续 1，低位连续 0，且不全为 0 或全为 1）。 */
    fun isValidSubnetMask(mask: String): Boolean {
        val v = parseIpv4ToInt(mask.trim()) ?: return false
        if (v == 0 || v == -1) return false
        val inv = v.inv()
        return (inv and (inv + 1)) == 0
    }

    private fun parseIpv4ToInt(ip: String): Int? {
        val m = IPV4_REGEX.matchEntire(ip) ?: return null
        var res = 0
        for (i in 1..4) {
            val octet = m.groupValues[i].toIntOrNull() ?: return null
            if (octet !in 0..255) return null
            res = (res shl 8) or octet
        }
        return res
    }

    private fun intToIpv4Bytes(v: Int): ByteArray = byteArrayOf(
        ((v ushr 24) and 0xFF).toByte(),
        ((v ushr 16) and 0xFF).toByte(),
        ((v ushr 8) and 0xFF).toByte(),
        (v and 0xFF).toByte()
    )

    /** 根据服务器主机名/IP 与子网掩码计算广播地址。 */
    fun computeBroadcastAddress(host: String, subnetMask: String): InetAddress {
        val maskInt = parseIpv4ToInt(subnetMask.trim())
            ?: throw IllegalArgumentException("Invalid subnet mask: $subnetMask")
        val ipInt = parseIpv4ToInt(host.trim()) ?: run {
            val addrs = InetAddress.getAllByName(host.trim())
            val ipv4 = addrs.firstOrNull { it is Inet4Address } as? Inet4Address
                ?: throw IllegalArgumentException("Cannot resolve IPv4 address for $host")
            val b = ipv4.address
            ((b[0].toInt() and 0xFF) shl 24) or
                ((b[1].toInt() and 0xFF) shl 16) or
                ((b[2].toInt() and 0xFF) shl 8) or
                (b[3].toInt() and 0xFF)
        }
        val broadcastInt = (ipInt and maskInt) or maskInt.inv()
        return InetAddress.getByAddress(intToIpv4Bytes(broadcastInt))
    }

    /** 构造标准 102 字节 WoL 魔术包：6 字节 0xFF + 16 次重复的 6 字节 MAC 地址。 */
    fun buildMagicPacket(mac: String): ByteArray {
        val macBytes = parseMacBytes(mac)
        val packet = ByteArray(6 + 16 * 6)
        for (i in 0 until 6) packet[i] = 0xFF.toByte()
        for (i in 0 until 16) {
            System.arraycopy(macBytes, 0, packet, 6 + i * 6, 6)
        }
        return packet
    }

    /**
     * 向广播地址发送指定数量的魔术唤醒包。
     * 默认：5 个包，端口 9，TTL 64，间隔 1ms。
     */
    fun sendMagicPackets(
        host: String,
        mac: String,
        subnetMask: String,
        count: Int = 5,
        port: Int = 9,
        ttl: Int = 64,
        intervalMs: Long = 1L,
    ): String {
        val broadcastAddr = computeBroadcastAddress(host, subnetMask)
        val payload = buildMagicPacket(mac)
        val packet = DatagramPacket(payload, payload.size, broadcastAddr, port)

        val socket: DatagramSocket = try {
            MulticastSocket().apply {
                broadcast = true
                timeToLive = ttl
            }
        } catch (_: Exception) {
            DatagramSocket().apply { broadcast = true }
        }

        socket.use { s ->
            for (i in 0 until count) {
                s.send(packet)
                if (i < count - 1 && intervalMs > 0) {
                    Thread.sleep(intervalMs)
                }
            }
        }
        return broadcastAddr.hostAddress ?: broadcastAddr.toString()
    }
}
