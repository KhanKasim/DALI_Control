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

data class RelayConfig(
    val index: Int,
    val name: String,
    val showOnHome: Boolean = false
)

data class SceneConfig(
    val id: String,
    val name: String,
    // Group ID -> level: 0=OFF, 25/50/75=brightness presets, 100=ON.
    val groupLevels: Map<String, Int> = emptyMap(),
    // Missing relay index means this scene does not control that relay.
    val relayStates: Map<Int, Boolean> = emptyMap(),
    val showOnHome: Boolean = false
)

data class ImportedAppConfig(
    val host: String,
    val port: Int,
    val lamps: List<LampConfig>,
    val groups: List<GroupConfig>,
    val relays: List<RelayConfig> = (1..4).map { RelayConfig(it, "K$it") },
    val scenes: List<SceneConfig> = emptyList(),
    val projectorHost: String = "192.168.0.3",
    val projectorPort: Int = 80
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

    fun loadRelays(): MutableList<RelayConfig> {
        val raw = prefs.getString("relays", null) ?: return (1..4).map { RelayConfig(it, "K$it") }.toMutableList()
        return try {
            val array = JSONArray(raw)
            MutableList(array.length()) { i ->
                val item = array.getJSONObject(i)
                RelayConfig(item.getInt("index"), item.getString("name"), item.optBoolean("showOnHome", false))
            }.also { list ->
                for (index in 1..4) if (list.none { it.index == index }) list.add(RelayConfig(index, "K$index"))
            }.sortedBy { it.index }.toMutableList()
        } catch (_: Exception) {
            (1..4).map { RelayConfig(it, "K$it") }.toMutableList()
        }
    }

    fun loadScenes(): MutableList<SceneConfig> {
        val raw = prefs.getString("scenes", null) ?: return mutableListOf()
        return try {
            val array = JSONArray(raw)
            MutableList(array.length()) { i ->
                val item = array.getJSONObject(i)
                val levelsJson = item.optJSONObject("groupLevels") ?: JSONObject()
                val levels = mutableMapOf<String, Int>()
                val keys = levelsJson.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val level = levelsJson.optInt(key, 0)
                    if (level in listOf(0, 25, 50, 75, 100)) levels[key] = level
                }
                val relayStatesJson = item.optJSONObject("relayStates") ?: JSONObject()
                val relayStates = mutableMapOf<Int, Boolean>()
                val relayKeys = relayStatesJson.keys()
                while (relayKeys.hasNext()) {
                    val key = relayKeys.next()
                    val index = key.toIntOrNull() ?: continue
                    if (index in 1..4) relayStates[index] = relayStatesJson.optBoolean(key, false)
                }
                SceneConfig(item.getString("id"), item.getString("name"), levels, relayStates, item.optBoolean("showOnHome", false))
            }
        } catch (_: Exception) {
            mutableListOf()
        }
    }

    fun save(
        lamps: List<LampConfig>,
        groups: List<GroupConfig>,
        relays: List<RelayConfig> = loadRelays(),
        scenes: List<SceneConfig> = loadScenes()
    ) {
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
        val relayArray = JSONArray()
        relays.sortedBy { it.index }.forEach { relay ->
            relayArray.put(JSONObject().apply {
                put("index", relay.index)
                put("name", relay.name)
                put("showOnHome", relay.showOnHome)
            })
        }
        val sceneArray = JSONArray()
        scenes.forEach { scene ->
            sceneArray.put(JSONObject().apply {
                put("id", scene.id)
                put("name", scene.name)
                put("showOnHome", scene.showOnHome)
                put("groupLevels", JSONObject().apply {
                    scene.groupLevels.forEach { (groupId, level) -> put(groupId, level) }
                })
                put("relayStates", JSONObject().apply {
                    scene.relayStates.forEach { (index, on) -> put(index.toString(), on) }
                })
            })
        }
        prefs.edit()
            .putString("lamps", lampArray.toString())
            .putString("groups", groupArray.toString())
            .putString("relays", relayArray.toString())
            .putString("scenes", sceneArray.toString())
            .apply()
    }


    fun exportConfig(
        lamps: List<LampConfig>,
        groups: List<GroupConfig>,
        relays: List<RelayConfig> = loadRelays(),
        scenes: List<SceneConfig> = loadScenes()
    ): String {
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
        root.put("projector", JSONObject().put("host", projectorHost()).put("port", projectorPort()))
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
        val relayArray = JSONArray()
        relays.sortedBy { it.index }.forEach { relay ->
            relayArray.put(JSONObject().apply {
                put("index", relay.index)
                put("name", relay.name)
                put("showOnHome", relay.showOnHome)
            })
        }
        root.put("relays", relayArray)
        val sceneArray = JSONArray()
        scenes.forEach { scene ->
            sceneArray.put(JSONObject().apply {
                put("id", scene.id)
                put("name", scene.name)
                put("showOnHome", scene.showOnHome)
                put("groupLevels", JSONObject().apply {
                    scene.groupLevels.forEach { (groupId, level) -> put(groupId, level) }
                })
                put("relayStates", JSONObject().apply {
                    scene.relayStates.forEach { (index, on) -> put(index.toString(), on) }
                })
            })
        }
        root.put("scenes", sceneArray)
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
        val importedRelays = mutableListOf<RelayConfig>()
        val relayArray = root.optJSONArray("relays")
        if (relayArray != null) {
            for (i in 0 until relayArray.length()) {
                val item = relayArray.getJSONObject(i)
                val index = item.getInt("index")
                require(index in 1..4) { "Неверный номер реле." }
                val name = item.getString("name").trim()
                require(name.isNotBlank()) { "Пустое название реле." }
                importedRelays.add(RelayConfig(index, name, item.optBoolean("showOnHome", false)))
            }
        }
        val normalizedRelays = (1..4).map { index ->
            importedRelays.firstOrNull { it.index == index } ?: RelayConfig(index, "K$index")
        }

        val importedScenes = mutableListOf<SceneConfig>()
        val sceneArray = root.optJSONArray("scenes")
        if (sceneArray != null) {
            val sceneIds = mutableSetOf<String>()
            for (i in 0 until sceneArray.length()) {
                val item = sceneArray.getJSONObject(i)
                val id = item.getString("id").trim()
                val name = item.getString("name").trim()
                require(id.isNotBlank() && sceneIds.add(id)) { "Пустой или повторяющийся ID сцены." }
                require(name.isNotBlank()) { "Пустое название сцены." }
                val levelsJson = item.optJSONObject("groupLevels") ?: JSONObject()
                val levels = mutableMapOf<String, Int>()
                val keys = levelsJson.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val level = levelsJson.getInt(key)
                    require(key in importedGroups.map { it.id } && level in listOf(0, 25, 50, 75, 100)) {
                        "Некорректная настройка группы в сцене $name."
                    }
                    levels[key] = level
                }
                val relayStatesJson = item.optJSONObject("relayStates") ?: JSONObject()
                val relayStates = mutableMapOf<Int, Boolean>()
                val relayKeys = relayStatesJson.keys()
                while (relayKeys.hasNext()) {
                    val key = relayKeys.next()
                    val index = key.toIntOrNull()
                    require(index != null && index in 1..4) { "Некорректный номер реле в сцене $name." }
                    relayStates[index] = relayStatesJson.getBoolean(key)
                }
                importedScenes.add(SceneConfig(id, name, levels, relayStates, item.optBoolean("showOnHome", false)))
            }
        }
        val projector = root.optJSONObject("projector")
        val ph = projector?.optString("host", "192.168.0.3")?.trim() ?: "192.168.0.3"
        val pp = projector?.optInt("port", 80) ?: 80
        require(validProjectorHost(ph) && pp in 1..65535) { "Некорректный адрес проектора." }
        return ImportedAppConfig(host, port, normalizedLamps, importedGroups, normalizedRelays, importedScenes, ph, pp)
    }

    fun applyConfig(config: ImportedAppConfig) {
        save(config.lamps, config.groups, config.relays, config.scenes)
        saveConnection(config.host, config.port)
        saveProjector(config.projectorHost, config.projectorPort)
    }

    fun projectorHost(): String = prefs.getString("projectorHost", "192.168.0.3") ?: "192.168.0.3"
    fun projectorPort(): Int = prefs.getInt("projectorPort", 80)
    fun validProjectorHost(host: String): Boolean {
        val parts = host.split(".")
        return parts.size == 4 && parts.all { it.toIntOrNull()?.let { n -> n in 0..255 } == true }
    }
    fun saveProjector(host: String, port: Int) {
        require(validProjectorHost(host) && port in 1..65535)
        prefs.edit().putString("projectorHost", host).putInt("projectorPort", port).apply()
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
