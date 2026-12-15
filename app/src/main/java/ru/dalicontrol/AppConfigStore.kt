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
