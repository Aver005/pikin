package ru.kiviuly.pikin.pc

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject

/** Комп, с которым связан телефон. [cert] — отпечаток его сертификата, верим только ему. */
data class Computer(
    val id: String,
    val name: String,
    val addresses: List<String>,
    val cert: String,
    val token: String,
    /** Есть, если на компе настроен свой сервер. */
    val relay: RelayAccess? = null,
)

/** То, что записано в QR-коде на экране компа. */
data class Invite(val id: String, val name: String, val addresses: List<String>, val cert: String, val code: String) {
    companion object {
        fun parse(uri: Uri): Invite? {
            if (uri.scheme != "pikin" || uri.host != "pair" || uri.getQueryParameter("v") != "1") return null
            fun part(key: String) = uri.getQueryParameter(key)?.takeIf(String::isNotBlank)
            return Invite(
                id = part("id") ?: return null,
                name = part("name") ?: return null,
                addresses = part("at")?.split(',') ?: return null,
                cert = part("cert") ?: return null,
                code = part("code") ?: return null,
            )
        }
    }
}

data class Paired(val all: List<Computer> = emptyList(), val chosenId: String? = null) {
    val chosen get() = all.firstOrNull { it.id == chosenId } ?: all.firstOrNull()
}

/** Список компов и последний выбранный. Лежит в закрытом хранилище приложения. */
class Computers(context: Context) {
    private val prefs = context.getSharedPreferences("pikin-computers", Context.MODE_PRIVATE)
    private val paired = MutableStateFlow(read())
    val state = paired.asStateFlow()

    fun add(computer: Computer) = change { Paired(it.all.filter { old -> old.id != computer.id } + computer, computer.id) }

    fun setRelay(id: String, relay: RelayAccess?) = change { now -> now.copy(all = now.all.map { if (it.id == id) it.copy(relay = relay) else it }) }

    fun choose(id: String) = change { it.copy(chosenId = id) }

    /** Комп рассказал о себе заново: роутер мог выдать ему другой адрес. */
    fun refresh(id: String, name: String, addresses: List<String>) = change { now ->
        now.copy(all = now.all.map { if (it.id == id) it.copy(name = name, addresses = addresses) else it })
    }

    private fun change(edit: (Paired) -> Paired) {
        val before = paired.value
        paired.update(edit)
        if (paired.value != before) prefs.edit().putString(KEY, write(paired.value)).apply()
    }

    private fun read(): Paired {
        val json = JSONObject(prefs.getString(KEY, null) ?: return Paired())
        val all = json.getJSONArray("all").objects().map {
            Computer(it.getString("id"), it.getString("name"), it.getJSONArray("at").strings(), it.getString("cert"), it.getString("token"), it.optJSONObject("relay")?.let(RelayAccess::of))
        }
        return Paired(all, json.optString("chosen").ifEmpty { null })
    }

    private fun write(paired: Paired) = JSONObject()
        .put("chosen", paired.chosenId)
        .put("all", JSONArray(paired.all.map {
            JSONObject().put("id", it.id).put("name", it.name).put("at", JSONArray(it.addresses)).put("cert", it.cert).put("token", it.token).put("relay", it.relay?.toJson())
        }))
        .toString()

    private companion object { const val KEY = "computers" }
}

fun JSONArray.objects() = (0 until length()).map(::getJSONObject)
fun JSONArray.strings() = (0 until length()).map(::getString)
