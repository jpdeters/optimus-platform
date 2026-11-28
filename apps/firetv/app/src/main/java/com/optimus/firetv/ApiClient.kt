package com.optimus.firetv

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URLEncoder
import java.net.URL

data class OptimusProvider(val id: String, val name: String, val logoUrl: String? = null)
data class OptimusTitle(
    val id: String,
    val name: String,
    val type: String,
    val year: Int,
    val synopsis: String,
    val rating: String?,
    val posterUrl: String?,
    val backdropUrl: String?,
    val providerNames: List<String>
)
data class DevicePairing(val deviceCode: String, val userCode: String, val verificationUrl: String)
data class AccountProfile(val providers: List<String>, val watchlist: List<String>)

object OptimusApi {
    private const val BASE_URL = "https://optimus-api.jpdeters1.workers.dev"

    suspend fun providers(): List<OptimusProvider> {
        val json = request("GET", "/api/providers")
        return json.optJSONArray("items").toProviderList()
    }

    suspend fun catalog(query: String, providerIds: List<String>): List<OptimusTitle> {
        if (providerIds.isEmpty()) return emptyList()
        val providers = URLEncoder.encode(providerIds.joinToString(","), "UTF-8")
        val search = if (query.isBlank()) "" else "&q=" + URLEncoder.encode(query.trim(), "UTF-8")
        val json = request("GET", "/api/catalog?providers=$providers$search")
        return json.optJSONArray("items").toTitleList()
    }

    suspend fun title(id: String): OptimusTitle {
        require(Regex("^(movie|tv):[0-9]+$").matches(id)) { "Invalid saved title ID." }
        return request("GET", "/api/catalog/$id").toTitle()
    }

    suspend fun beginPairing(): DevicePairing {
        val json = request("POST", "/api/device/pair", body = JSONObject())
        return DevicePairing(
            deviceCode = json.getString("deviceCode"),
            userCode = json.getString("userCode"),
            verificationUrl = json.optString("verificationUrl", "https://optimus-bud.pages.dev")
        )
    }

    suspend fun pollPairing(deviceCode: String): String? {
        val json = request("POST", "/api/device/pair/token", body = JSONObject().put("deviceCode", deviceCode), allowPending = true)
        return if (json.optString("status") == "approved") json.optString("token").takeIf { it.isNotBlank() } else null
    }

    suspend fun profile(token: String): AccountProfile {
        val json = request("GET", "/api/profile", token = token)
        val profile = json.optJSONObject("profile") ?: JSONObject()
        return AccountProfile(
            providers = profile.optJSONArray("providers").toStringList(),
            watchlist = profile.optJSONArray("watchlist").toStringList()
        )
    }

    suspend fun saveProfile(token: String, providers: List<String>, watchlist: List<String>) {
        val body = JSONObject()
            .put("providers", JSONArray(providers))
            .put("watchlist", JSONArray(watchlist))
        request("PUT", "/api/profile", token = token, body = body)
    }

    private suspend fun request(
        method: String,
        path: String,
        token: String? = null,
        body: JSONObject? = null,
        allowPending: Boolean = false
    ): JSONObject = withContext(Dispatchers.IO) {
        val connection = (URL(BASE_URL + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15_000
            readTimeout = 25_000
            setRequestProperty("Accept", "application/json")
            if (token != null) setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        try {
            if (body != null) connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (allowPending && status == 202) return@withContext JSONObject(response)
            if (status !in 200..299) {
                val message = runCatching { JSONObject(response).optString("error") }.getOrNull()
                throw IOException(message?.takeIf { it.isNotBlank() } ?: "OPTIMUS request failed ($status)")
            }
            JSONObject(response)
        } finally {
            connection.disconnect()
        }
    }

    private fun JSONArray?.toProviderList(): List<OptimusProvider> {
        if (this == null) return emptyList()
        return (0 until length()).mapNotNull { index ->
            optJSONObject(index)?.let { OptimusProvider(it.optString("id"), it.optString("name"), it.optString("logoUrl").takeIf(String::isNotBlank)) }
        }
    }

    private fun JSONArray?.toTitleList(): List<OptimusTitle> {
        if (this == null) return emptyList()
        return (0 until length()).mapNotNull { index -> optJSONObject(index)?.toTitle() }
    }

    private fun JSONObject.toTitle(): OptimusTitle {
        val offers = optJSONArray("offers")
        val names = mutableListOf<String>()
        if (offers != null) {
            for (i in 0 until offers.length()) {
                offers.optJSONObject(i)?.optString("providerId")?.takeIf { it.isNotBlank() }?.let(names::add)
            }
        }
        fun imageUrl(value: String?): String? = value?.takeIf { it.isNotBlank() }?.let {
            if (it.startsWith("http")) it else "https://image.tmdb.org/t/p/w500$it"
        }
        return OptimusTitle(
            id = optString("id"),
            name = optString("name", "Untitled"),
            type = optString("type", "movie"),
            year = optInt("year"),
            synopsis = optString("synopsis"),
            rating = optString("rating").takeIf { it.isNotBlank() && it != "null" },
            posterUrl = imageUrl(optString("imageUrl").takeIf { it.isNotBlank() }),
            backdropUrl = imageUrl(optString("backdropUrl").takeIf { it.isNotBlank() }),
            providerNames = names
        )
    }

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        return (0 until length()).mapNotNull { optString(it).takeIf(String::isNotBlank) }
    }
}
