package ru.dalicontrol

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class LampConfig(
    val bus: Int,
    val address: Int,
    val showOnHome: Boolean = false,
    val groupIds: Set<String> = emptySet()
) {
    val label: String get() = "${if (bus == 1) "A" else "B"}$address"
    val key: String get() = "$bus:$address"
    fun protocolAddress() = LampAddress(bus, address, label)
}

data class GroupConfig(
    val id: String,
    val name: String,
    val showOnHome: Boolean = false,
    val lampKeys: Set<String> = emptySet()
)


data class ImportedAppConfig(val host: String, val port: Int, val lamps: List<LampConfig>, val groups: List<GroupConfig>)

class AppConfigStore(context: Context) {
    private val prefs = context.getSharedPreferences("dali_control_config", Context.MODE_PRIVATE)

    fun loadLamps(): MutableList<LampConfig> {
        val raw = prefs.getString("lamps", null) ?: return mutableListOf(
            LampConfig(1, 0), LampConfig(1, 1),
            LampConfig(2, 0), LampConfig(2, 1)
        )
        return try {
            val array = JSONArray(raw)
            MutableList(array.length()) { i ->
                val item = array.getJSONObject(i)
                LampConfig(
                    item.getInt("bus"),
                    item.getInt("address"),
                    item.optBoolean("showOnHome", false),
                    item.optJSONArray("groupIds").toStringSet()
                )
            }
        } catch (_: Exception) {
            mutableListOf(LampConfig(1, 0), LampConfig(1, 1), LampConfig(2, 0), LampConfig(2, 1))
        }
    }

    fun loadGroups(): MutableList<GroupConfig> {
        val raw = prefs.getString("groups", null) ?: return mutableListOf()
        return try {
            val array = JSONArray(raw)
            MutableList(array.length()) { i ->
                val item = array.getJSONObject(i)
                GroupConfig(
                    item.getString("id"),
                    item.getString("name"),
                    item.optBoolean("showOnHome", false),
                    item.optJSONArray("lampKeys").toStringSet()
                )
            }
        } catch (_: Exception) {
            mutableListOf()
        }
    }

    fun save(lamps: List<LampConfig>, groups: List<GroupConfig>) {
        val lampArray = JSONArray()
        lamps.forEach { lamp ->
            lampArray.put(JSONObject().apply {
                put("bus", lamp.bus)
                put("address", lamp.address)
                put("showOnHome", lamp.showOnHome)
                put("groupIds", lamp.groupIds.toJsonArray())
            })
        }
        val groupArray = JSONArray()
        groups.forEach { group ->
            groupArray.put(JSONObject().apply {
                put("id", group.id)
                put("name", group.name)
                put("showOnHome", group.showOnHome)
                put("lampKeys", group.lampKeys.toJsonArray())
            })
        }
        prefs.edit()
            .putString("lamps", lampArray.toString())
            .putString("groups", groupArray.toString())
            .apply()
    }


    fun exportConfig(lamps: List<LampConfig>, groups: List<GroupConfig>): String {
        val root = JSONObject()
        root.put("format", "DALI-Control-configuration")
        root.put("schemaVersion", 1)
        root.put("connection", JSONObject().apply {
            put("host", host())
            put("port", port())
            put("unitId", 255)
        })
        val lampArray = JSONArray()
        lamps.forEach { lamp ->
            lampArray.put(JSONObject().apply {
                put("bus", lamp.bus)
                put("address", lamp.address)
                put("showOnHome", lamp.showOnHome)
            })
        }
        root.put("lamps", lampArray)
        val groupArray = JSONArray()
        groups.forEach { group ->
            groupArray.put(JSONObject().apply {
                put("id", group.id)
                put("name", group.name)
                put("showOnHome", group.showOnHome)
                put("lampKeys", group.lampKeys.toJsonArray())
            })
        }
        root.put("groups", groupArray)
        return root.toString(2)
    }

    fun parseConfig(raw: String): ImportedAppConfig {
        val root = JSONObject(raw)
        require(root.getString("format") == "DALI-Control-configuration") { "Это не файл конфигурации DALI Control." }
        require(root.getInt("schemaVersion") == 1) { "Версия файла конфигурации не поддерживается." }
        val connection = root.getJSONObject("connection")
        val host = connection.getString("host").trim()
        val port = connection.getInt("port")
        require(host.isNotBlank()) { "В файле не указан адрес контроллера." }
        require(port in 1..65535) { "В файле указан неверный TCP-порт." }
        require(connection.optInt("unitId", 255) == 255) { "Unit ID файла не соответствует DCL-02 (255)." }

        val lampArray = root.getJSONArray("lamps")
        val importedLamps = mutableListOf<LampConfig>()
        val lampKeys = mutableSetOf<String>()
        for (i in 0 until lampArray.length()) {
            val item = lampArray.getJSONObject(i)
            val bus = item.getInt("bus")
            val address = item.getInt("address")
            require(bus == 1 || bus == 2) { "Неверная шина у светильника №${i + 1}." }
            require(address in 0..63) { "Неверный адрес светильника №${i + 1}." }
            val lamp = LampConfig(bus, address, item.optBoolean("showOnHome", false))
            require(lampKeys.add(lamp.key)) { "Повторяется адрес ${lamp.label}." }
            importedLamps.add(lamp)
        }

        val groupArray = root.getJSONArray("groups")
        val importedGroups = mutableListOf<GroupConfig>()
        val groupIds = mutableSetOf<String>()
        val groupNames = mutableSetOf<String>()
        for (i in 0 until groupArray.length()) {
            val item = groupArray.getJSONObject(i)
            val id = item.getString("id").trim()
            val name = item.getString("name").trim()
            require(id.isNotBlank() && groupIds.add(id)) { "Пустой или повторяющийся ID группы." }
            require(name.isNotBlank() && groupNames.add(name.lowercase())) { "Пустое или повторяющееся название группы." }
            val keys = item.getJSONArray("lampKeys").toStringSet()
            require(keys.all { it in lampKeys }) { "В группе указан отсутствующий светильник." }
            importedGroups.add(GroupConfig(id, name, item.optBoolean("showOnHome", false), keys))
        }
        val normalizedLamps = importedLamps.map { lamp ->
            lamp.copy(groupIds = importedGroups.filter { lamp.key in it.lampKeys }.map { it.id }.toSet())
        }
        return ImportedAppConfig(host, port, normalizedLamps, importedGroups)
    }

    fun applyConfig(config: ImportedAppConfig) {
        save(config.lamps, config.groups)
        saveConnection(config.host, config.port)
    }

    fun host(): String = prefs.getString("host", "192.168.100.176") ?: "192.168.100.176"
    fun port(): Int = prefs.getInt("port", 502)
    fun saveConnection(host: String, port: Int) {
        prefs.edit().putString("host", host).putInt("port", port).apply()
    }

    private fun JSONArray?.toStringSet(): Set<String> {
        if (this == null) return emptySet()
        return buildSet { for (i in 0 until length()) add(optString(i)) }
    }

    private fun Set<String>.toJsonArray(): JSONArray = JSONArray().also { array ->
        sorted().forEach { array.put(it) }
    }
}
