package com.omvapp.android

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class ServerType(val label: String) {
    OMV("OMV"),
    OPENWRT("OpenWrt");

    companion object {
        fun fromName(name: String?): ServerType =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: OMV
    }
}

data class Account(
    val id: String,
    val username: String,
    /** CryptoManager 加密后的密码（AAD = 账户 id），从不以明文存储。 */
    val encPassword: String,
)

data class Server(
    val id: String,
    val name: String,
    val url: String,
    val trustSelfSigned: Boolean,
    val accounts: List<Account>,
    /** 服务器类型：OMV 或 OpenWrt，默认 OMV 以兼容旧配置。 */
    val type: ServerType = ServerType.OMV,
    /** 远程唤醒（WoL）MAC 地址，仅 OMV 使用，可为空。 */
    val wolMac: String = "",
    /** 远程唤醒（WoL）子网掩码，仅 OMV 使用，可为空。 */
    val wolSubnetMask: String = "",
) {
    /** 只有 OMV 且 MAC 地址与子网掩码都已配置时，才激活远程唤醒功能。 */
    val isWolEnabled: Boolean
        get() = type == ServerType.OMV && wolMac.isNotBlank() && wolSubnetMask.isNotBlank()

    private val parsedUri: Uri by lazy(LazyThreadSafetyMode.PUBLICATION) { Uri.parse(url) }

    /** 用于显示的名称：未设置名称时使用主机名。 */
    val displayName: String by lazy(LazyThreadSafetyMode.PUBLICATION) {
        name.ifBlank { parsedUri.host ?: url }
    }

    /** scheme://host[:port]（已规范化：scheme/host 小写，剔除默认端口 80/443），用于 WebView origin 白名单。 */
    val origin: String by lazy(LazyThreadSafetyMode.PUBLICATION) {
        ServerRepository.originOf(parsedUri)
    }

    val host: String? get() = parsedUri.host?.lowercase()
}

/** 服务器与账户的本地存储（SharedPreferences + JSON，带内存缓存）。密码字段已加密。 */
class ServerRepository private constructor(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences("servers", Context.MODE_PRIVATE)
    @Volatile
    private var cachedServers: List<Server>? = null

    companion object {
        @Volatile private var instance: ServerRepository? = null
        fun get(context: Context): ServerRepository =
            instance ?: synchronized(this) { instance ?: ServerRepository(context).also { instance = it } }

        fun newId(): String = UUID.randomUUID().toString()

        /** 返回规范化的 origin（scheme/host 小写，剔除 http:80 / https:443 默认端口）。 */
        fun originOf(u: Uri): String {
            val scheme = u.scheme?.lowercase().orEmpty()
            val host = u.host?.lowercase().orEmpty()
            val port = u.port
            val includePort = port != -1 && !((scheme == "http" && port == 80) || (scheme == "https" && port == 443))
            val portPart = if (includePort) ":$port" else ""
            val hostPart = if (host.contains(':') && !host.startsWith("[")) "[$host]" else host
            return "$scheme://$hostPart$portPart"
        }

        /** 规范化用户输入的地址：补全 scheme、统一小写 scheme/host、剔除默认端口、去掉 query/fragment 与末尾斜杠。 */
        fun normalizeUrl(input: String): String? {
            var s = input.trim()
            if (s.isEmpty()) return null
            if (!s.contains("://")) s = "http://$s"
            s = s.substringBefore('#').substringBefore('?').trimEnd('/')
            val u = Uri.parse(s)
            val scheme = u.scheme?.lowercase() ?: return null
            val host = u.host?.lowercase()
            if (scheme !in listOf("http", "https") || host.isNullOrBlank()) return null
            val port = u.port
            val includePort = port != -1 && !((scheme == "http" && port == 80) || (scheme == "https" && port == 443))
            val portPart = if (includePort) ":$port" else ""
            val hostPart = if (host.contains(':') && !host.startsWith("[")) "[$host]" else host
            val path = u.encodedPath.orEmpty().trimEnd('/')
            return "$scheme://$hostPart$portPart$path"
        }
    }

    fun servers(): List<Server> {
        cachedServers?.let { return it }
        val raw = prefs.getString("servers", null)
        val parsed = if (raw == null) {
            emptyList()
        } else {
            try {
                val arr = JSONArray(raw)
                val out = ArrayList<Server>(arr.length())
                for (i in 0 until arr.length()) {
                    try {
                        out.add(parseServer(arr.getJSONObject(i)))
                    } catch (_: Exception) {
                        // M8: 单条记录损坏时跳过该条，保留其余正常服务器
                    }
                }
                out
            } catch (e: Exception) {
                emptyList()
            }
        }
        cachedServers = parsed
        return parsed
    }

    fun server(id: String?): Server? = servers().firstOrNull { it.id == id }

    fun saveServer(server: Server) {
        val list = servers().toMutableList()
        val idx = list.indexOfFirst { it.id == server.id }
        if (idx >= 0) list[idx] = server else list.add(server)
        write(list)
        // 当前选择若失效则修正
        val cur = current()
        if (cur == null) {
            server.accounts.firstOrNull()?.let { setCurrent(server.id, it.id) }
        } else if (cur.first.id == server.id && server.accounts.none { it.id == cur.second.id }) {
            server.accounts.firstOrNull()?.let { setCurrent(server.id, it.id) }
        }
    }

    fun deleteServer(id: String) {
        write(servers().filterNot { it.id == id })
        if (prefs.getString("current_server", null) == id) {
            val first = servers().firstOrNull { it.accounts.isNotEmpty() }
            if (first != null) setCurrent(first.id, first.accounts.first().id)
            else prefs.edit().remove("current_server").remove("current_account").apply()
        }
    }

    fun setCurrent(serverId: String, accountId: String) {
        prefs.edit().putString("current_server", serverId).putString("current_account", accountId).apply()
    }

    /** 当前选中的服务器与账户；若未选中则回退到第一个可用项。 */
    fun current(): Pair<Server, Account>? {
        val list = servers()
        val sid = prefs.getString("current_server", null)
        val aid = prefs.getString("current_account", null)
        val s = list.firstOrNull { it.id == sid }
        val a = s?.accounts?.firstOrNull { it.id == aid }
        if (s != null && a != null) return s to a
        val fs = list.firstOrNull { it.accounts.isNotEmpty() } ?: return null
        return fs to fs.accounts.first()
    }

    private fun write(list: List<Server>) {
        cachedServers = list.toList()
        val arr = JSONArray()
        list.forEach { arr.put(toJson(it)) }
        prefs.edit().putString("servers", arr.toString()).apply()
    }

    private fun parseServer(o: JSONObject): Server {
        val accArr = o.optJSONArray("accounts") ?: JSONArray()
        val accounts = ArrayList<Account>(accArr.length())
        for (i in 0 until accArr.length()) {
            try {
                val a = accArr.getJSONObject(i)
                accounts.add(Account(a.getString("id"), a.getString("username"), a.getString("encPassword")))
            } catch (_: Exception) {
                // M8: 跳过损坏的单条账户记录
            }
        }
        val rawUrl = o.getString("url")
        return Server(
            id = o.getString("id"),
            name = o.optString("name", ""),
            url = normalizeUrl(rawUrl) ?: rawUrl,
            trustSelfSigned = o.optBoolean("trustSelfSigned", false),
            accounts = accounts,
            type = ServerType.fromName(o.optString("type", ServerType.OMV.name)),
            wolMac = o.optString("wolMac", ""),
            wolSubnetMask = o.optString("wolSubnetMask", ""),
        )
    }

    private fun toJson(s: Server): JSONObject = JSONObject().apply {
        put("id", s.id)
        put("name", s.name)
        put("url", s.url)
        put("trustSelfSigned", s.trustSelfSigned)
        put("type", s.type.name)
        put("wolMac", s.wolMac)
        put("wolSubnetMask", s.wolSubnetMask)
        put("accounts", JSONArray().apply {
            s.accounts.forEach { a ->
                put(JSONObject().apply {
                    put("id", a.id)
                    put("username", a.username)
                    put("encPassword", a.encPassword)
                })
            }
        })
    }
}
