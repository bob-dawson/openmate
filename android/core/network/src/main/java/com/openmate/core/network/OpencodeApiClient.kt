package com.openmate.core.network

import android.util.Log
import com.openmate.core.network.dto.AgentDto
import com.openmate.core.network.dto.BridgeDeleteRequest
import com.openmate.core.network.dto.BridgeDirEntryDto
import com.openmate.core.network.dto.BridgeFileContent
import com.openmate.core.network.dto.BridgeGitStatusEntry
import com.openmate.core.network.dto.LanCandidatesResponse
import com.openmate.core.network.dto.BridgeFileStatDto
import com.openmate.core.network.dto.BridgeMkdirRequest
import com.openmate.core.network.dto.BridgeRenameRequest
import com.openmate.core.network.dto.BridgeRootEntryDto
import com.openmate.core.network.dto.BridgeSearchRequest
import com.openmate.core.network.dto.BridgeSearchResultDto
import com.openmate.core.network.dto.BridgeStatusResponse
import com.openmate.core.network.dto.BridgeUpgradeStatusDto
import com.openmate.core.network.dto.BridgeWriteRequest
import com.openmate.core.network.dto.FileNodeDto
import com.openmate.core.network.dto.HealthDto
import com.openmate.core.network.dto.McpServerEntry
import com.openmate.core.network.dto.MessageHeaderDto
import com.openmate.core.network.dto.OpencodeUpgradeResponse
import com.openmate.core.network.dto.OpencodeUpgradeStatusResponse
import com.openmate.core.network.dto.OpencodeVersionResponse
import com.openmate.core.network.dto.PairConfirmRequest
import com.openmate.core.network.dto.PairConfirmResponse
import com.openmate.core.network.dto.PairRequestResponse
import com.openmate.core.network.dto.LoginConfirmRequest
import com.openmate.core.network.dto.ScanPairConfirmRequest
import com.openmate.core.network.dto.ScanPairConfirmResponse
import com.openmate.core.network.dto.PermissionDto
import com.openmate.core.network.dto.ProviderInfoDto
import com.openmate.core.network.dto.ProviderListDto
import com.openmate.core.network.dto.FormDto
import com.openmate.core.network.dto.SessionDto
import com.openmate.core.network.dto.SessionInboxItemDto
import com.openmate.core.network.dto.PathInfo
import com.openmate.core.network.dto.SessionStatusDto
import com.openmate.core.network.dto.SkillInfoDto
import com.openmate.core.network.dto.V2ModelInfoDto
import com.openmate.core.network.dto.toModelInfoDto
import com.openmate.core.domain.model.ConnectionRoute
import com.openmate.core.domain.model.PromptImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.encodeToString
import kotlinx.serialization.serializer
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.HttpURLConnection
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import okhttp3.HttpUrl.Companion.toHttpUrl

class OpencodeApiClient(
    private val client: OkHttpClient,
    private val downloadClient: OkHttpClient = client,
    private val activeProfileProvider: ActiveProfileProvider = object : ActiveProfileProvider { override fun getActiveProfile() = null; override fun getActiveRoute() = null },
    private val gatewayInterceptor: GatewayInterceptor? = null,
    private val routeEvidenceReporter: RouteEvidenceReporter? = null,
    private val explicitBaseUrl: String? = null,
) {
    /** Convenience constructor for tests/standalone use with a fixed base URL. */
    constructor(client: OkHttpClient, baseUrl: String) : this(client = client, explicitBaseUrl = baseUrl)

    val baseUrl: String
        get() {
            if (!explicitBaseUrl.isNullOrEmpty()) return explicitBaseUrl
            val route = activeProfileProvider.getActiveRoute()
            val profile = activeProfileProvider.getActiveProfile() ?: return ""
            return when (route) {
                is ConnectionRoute.Direct -> "http://${route.address}:${route.port}"
                is ConnectionRoute.Gateway -> GATEWAY_URL
                null -> if (profile.gatewayEnabled && profile.instanceId.isNotBlank()) GATEWAY_URL else "http://${profile.address}:${profile.port}"
            }
        }

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    data class MessageHeadersPage(
        val items: List<MessageHeaderDto>,
        val nextCursor: String?,
    )

    suspend fun listSessions(directory: String?, limit: Int?, start: Long?, parentID: String? = null): List<SessionDto> {
        val params = mutableMapOf<String, String>()
        directory?.let { params["location[directory]"] = it }
        limit?.let { params["limit"] = it.toString() }
        start?.let { params["cursor"] = it.toString() }
        parentID?.let { params["parentID"] = it }
        return getV2List("/api/session", params)
    }

    suspend fun getSession(id: String): SessionDto {
        return getV2Data("/api/session/$id")
    }

    suspend fun createSession(title: String? = null, directory: String? = null): SessionDto {
        val body = mutableMapOf<String, Any>()
        title?.let { body["title"] = it }
        directory?.let { body["location"] = mapOf("directory" to it) }
        val params = mutableMapOf<String, String>()
        directory?.let { params["location[directory]"] = it }
        return postV2Data("/api/session", mapToJson(body), params)
    }

    suspend fun deleteSession(id: String) {
        val params = mutableMapOf<String, String>()
        params["location[directory]"] = "/"
        deleteV2("/api/session/$id", params)
    }

    suspend fun updateSession(id: String, title: String? = null, directory: String? = null) {
        val body = mutableMapOf<String, String>()
        title?.let { body["title"] = it }
        val params = mutableMapOf<String, String>()
        directory?.let { params["location[directory]"] = it }
        patchV2Unit("/api/session/$id", body, params)
    }

    suspend fun getMessageHeaders(sessionID: String, limit: Int, before: String?, directory: String? = null): MessageHeadersPage {
        val params = mutableMapOf<String, String>()
        params["limit"] = limit.toString()
        before?.let { params["cursor"] = it }
        directory?.let { params["location[directory]"] = it }
        val request = requestBuilder("GET", "/api/session/$sessionID/message", params)
            .get()
            .build()
        val response = client.newCall(request).execute()
        val body = response.body?.string() ?: return MessageHeadersPage(emptyList(), null)
        if (!response.isSuccessful) {
            throw ServerUnavailableException("HTTP ${response.code}: $body")
        }
        val root = json.parseToJsonElement(body).jsonObject
        val items: List<MessageHeaderDto> = json.decodeFromString(json.encodeToString(JsonElement.serializer(), root["data"] ?: JsonArray(emptyList())))
        val nextCursor = root["cursor"]?.jsonObject?.get("next")?.jsonPrimitive?.contentOrNull
        return MessageHeadersPage(items, nextCursor)
    }

    data class FileAttachment(val path: String, val filename: String, val mime: String)

    data class SentUserMessage(val id: String, val created: Long, val text: String)

    suspend fun applySessionSelection(
        sessionID: String,
        providerID: String? = null,
        modelID: String? = null,
        variant: String? = null,
        agent: String? = null,
        directory: String? = null,
    ) {
        if (providerID != null && modelID != null) {
            val modelFields = mutableMapOf(
                "id" to JsonPrimitive(modelID),
                "providerID" to JsonPrimitive(providerID),
            )
            if (variant != null) modelFields["variant"] = JsonPrimitive(variant)
            val modelBody = JsonObject(mapOf("model" to JsonObject(modelFields)))
            val modelParams = mutableMapOf<String, String>()
            directory?.let { modelParams["location[directory]"] = it }
            try { postV2Unit("/api/session/$sessionID/model", modelBody, modelParams) } catch (_: Exception) {}
        }
        if (agent != null) {
            val agentParams = mutableMapOf<String, String>()
            directory?.let { agentParams["location[directory]"] = it }
            try { postV2Unit("/api/session/$sessionID/agent", JsonObject(mapOf("agent" to JsonPrimitive(agent))), agentParams) } catch (_: Exception) {}
        }
    }

    suspend fun generateSession(sessionID: String, prompt: String, directory: String? = null): String? {
        val params = mutableMapOf<String, String>()
        directory?.let { params["location[directory]"] = it }
        val data = postV2RawData(
            "/api/session/$sessionID/generate",
            JsonObject(mapOf("prompt" to JsonPrimitive(prompt))),
            params,
        )
        return data["text"]?.jsonPrimitive?.contentOrNull
    }

    suspend fun sendPrompt(
        sessionID: String,
        content: String,
        providerID: String? = null,
        modelID: String? = null,
        agent: String? = null,
        files: List<FileAttachment> = emptyList(),
        images: List<PromptImage> = emptyList(),
        directory: String? = null,
        variant: String? = null,
        delivery: String? = null,
    ): SentUserMessage? {
        applySessionSelection(sessionID, providerID, modelID, variant, agent, directory)
        val extraFields = mutableMapOf<String, Any>()
        if (files.isNotEmpty() || images.isNotEmpty()) {
            val items = mutableListOf<Map<String, Any>>()
            files.forEach { f ->
                items += mapOf("uri" to "file://${f.path}", "name" to f.filename)
            }
            images.forEach { image ->
                val encoded = android.util.Base64.encodeToString(image.bytes, android.util.Base64.NO_WRAP)
                items += mapOf("uri" to "data:${image.mime};base64,$encoded", "name" to image.name)
            }
            extraFields["files"] = items
        }
        val bodyMap = mutableMapOf<String, Any>("text" to content)
        if (!delivery.isNullOrBlank()) bodyMap["delivery"] = delivery
        bodyMap.putAll(extraFields)
        val body = mapToJson(bodyMap)
        val params = mutableMapOf<String, String>()
        directory?.let { params["location[directory]"] = it }
        val data = postV2RawData("/api/session/$sessionID/prompt", body, params)
        val id = data["id"]?.jsonPrimitive?.contentOrNull
        if (id == null) return null
        val created = data["time"]?.jsonObject?.get("created")?.jsonPrimitive?.longOrNull
            ?: System.currentTimeMillis()
        val text = data["payload"]?.jsonObject?.get("text")?.jsonPrimitive?.contentOrNull
            ?: data["text"]?.jsonPrimitive?.contentOrNull
            ?: content
        return SentUserMessage(id = id, created = created, text = text)
    }

    /**
     * Lists items the agent has not received yet, oldest first.
     *
     * The capability header keeps stored media as short `media:` refs so a queued image is not
     * downloaded again on every refresh.
     */
    suspend fun listSessionInbox(sessionID: String, directory: String? = null): List<SessionInboxItemDto> {
        val params = mutableMapOf<String, String>()
        directory?.let { params["location[directory]"] = it }
        return getV2List(
            "/api/session/$sessionID/inbox",
            params,
            mapOf("x-opencode-capabilities" to "experimental-media-uri"),
        )
    }

    suspend fun cancelSessionInboxItem(sessionID: String, inboxID: String, directory: String? = null) {
        val params = mutableMapOf<String, String>()
        directory?.let { params["location[directory]"] = it }
        deleteV2("/api/session/$sessionID/inbox/$inboxID", params)
    }

    suspend fun updateSessionInboxDelivery(
        sessionID: String,
        inboxID: String,
        delivery: String,
        directory: String? = null,
    ) {
        val params = mutableMapOf<String, String>()
        directory?.let { params["location[directory]"] = it }
        patchV2Unit("/api/session/$sessionID/inbox/$inboxID", mapOf("delivery" to delivery), params)
    }

    /** Returns once the agent stops running (immediately when idle). */
    suspend fun waitSession(sessionID: String) {
        postV2Unit(
            "/api/experimental/session/$sessionID/wait",
            emptyMap<String, String>(),
            emptyMap(),
        )
    }

    /** Whether a message has been admitted into `session_message` (used to detect delivery races). */
    suspend fun messageExists(sessionID: String, messageID: String, directory: String? = null): Boolean =
        withContext(Dispatchers.IO) {
            val params = mutableMapOf<String, String>()
            directory?.let { params["location[directory]"] = it }
            val path = "/api/session/$sessionID/message/${java.net.URLEncoder.encode(messageID, "UTF-8")}"
            val request = requestBuilder("GET", path, params).get().build()
            client.newCall(request).execute().use { response -> response.isSuccessful }
        }

    suspend fun abortSession(sessionID: String, directory: String? = null, resume: Boolean = false) {
        val params = mutableMapOf<String, String>()
        directory?.let { params["location[directory]"] = it }
        if (resume) params["resume"] = "true"
        postV2Unit("/api/session/$sessionID/interrupt", emptyMap<String, String>(), params)
    }

    suspend fun backgroundSession(sessionID: String, directory: String? = null) {
        val params = mutableMapOf<String, String>()
        directory?.let { params["location[directory]"] = it }
        postV2Unit("/api/session/$sessionID/background", emptyMap<String, String>(), params)
    }

    suspend fun revertSession(sessionID: String, messageID: String, partID: String? = null, directory: String? = null) {
        val body = mutableMapOf<String, String>()
        body["messageID"] = messageID
        partID?.let { body["partID"] = it }
        val params = mutableMapOf<String, String>()
        directory?.let { params["location[directory]"] = it }
        // Stage only. opencode commits a staged revert automatically when the next prompt is
        // sent, and the user can unrevert in the meantime. Committing here would delete the
        // messages immediately and leave no staged state to show.
        postV2Unit("/api/session/$sessionID/revert/stage", body, params)
    }

    suspend fun unrevertSession(sessionID: String, directory: String? = null) {
        val params = mutableMapOf<String, String>()
        directory?.let { params["location[directory]"] = it }
        deleteV2("/api/session/$sessionID/revert", params)
    }

    suspend fun listPermissions(directory: String? = null): List<PermissionDto> {
        val params = mutableMapOf<String, String>()
        directory?.let { params["location[directory]"] = it }
        return getV2List("/api/permission/request", params)
    }

    suspend fun replyPermission(sessionID: String, requestID: String, decision: String, message: String?, directory: String? = null) {
        val body = mutableMapOf<String, String>()
        body["decision"] = decision
        message?.let { body["message"] = it }
        val params = mutableMapOf<String, String>()
        directory?.let { params["location[directory]"] = it }
        postV2Unit("/api/session/$sessionID/permission/$requestID/reply", body, params)
    }

    suspend fun listForms(sessionID: String, directory: String? = null): List<FormDto> {
        val params = mutableMapOf<String, String>()
        directory?.let { params["location[directory]"] = it }
        return getV2List("/api/session/$sessionID/form", params)
    }

    suspend fun replyForm(sessionID: String, formID: String, answer: JsonObject, directory: String? = null) {
        val body = buildJsonObject { put("answer", answer) }
        val params = mutableMapOf<String, String>()
        directory?.let { params["location[directory]"] = it }
        postV2Unit("/api/session/$sessionID/form/$formID/reply", body, params)
    }

    suspend fun cancelForm(sessionID: String, formID: String, directory: String? = null) {
        val params = mutableMapOf<String, String>()
        directory?.let { params["location[directory]"] = it }
        deleteV2("/api/session/$sessionID/form/$formID", params)
    }

    suspend fun getSessionStatuses(directory: String? = null): Map<String, SessionStatusDto> {
        val params = directory?.let { mapOf("location[directory]" to it) } ?: emptyMap()
        return getV2Data("/api/session/active", params)
    }

    suspend fun getTodos(sessionID: String, directory: String? = null): List<com.openmate.core.domain.model.TodoInfo> {
        val params = mutableMapOf<String, String>()
        directory?.let { params["location[directory]"] = it }
        val url = buildUrl("/api/session/$sessionID/todo", params)
        val request = Request.Builder().url(url).get().build()
        val response = client.newCall(request).execute()
        if (!response.isSuccessful) return emptyList()
        val body = response.body?.string() ?: return emptyList()
        val root = json.parseToJsonElement(body).jsonObject
        return json.decodeFromString(json.encodeToString(JsonElement.serializer(), root["data"] ?: JsonArray(emptyList())))
    }

    suspend fun healthCheck(): HealthDto {
        return getV2Data("/api/info")
    }

    suspend fun getPath(): PathInfo {
        return getV2Data("/api/location")
    }

    suspend fun listFiles(path: String): List<FileNodeDto> {
        return getV2List("/api/fs/list", mapOf("path" to path))
    }

    suspend fun searchFiles(query: String, limit: Int = 20): List<String> {
        return getV2List("/api/fs/find", mapOf("query" to query, "limit" to limit.toString(), "type" to "file"))
    }

    suspend fun getProviders(): ProviderListDto {
        val providers: List<ProviderInfoDto> = getV2List("/api/provider")
        val models: List<V2ModelInfoDto> = try {
            getV2List("/api/model")
        } catch (e: Exception) {
            emptyList()
        }
        val modelsByProvider = models.filter { it.enabled }.groupBy { it.providerID }
        val all = providers.map { p ->
            p.copy(models = modelsByProvider[p.id]?.associate { it.id to it.toModelInfoDto() } ?: emptyMap())
        }
        val connected = providers.map { it.id }
        val default = models.filter { it.enabled }.groupBy { it.providerID }
            .mapValues { (_, list) -> list.firstOrNull()?.id ?: "" }
            .filterValues { it.isNotBlank() }
        return ProviderListDto(all = all, default = default, connected = connected)
    }

    suspend fun getAgents(): List<AgentDto> {
        return getV2List("/api/agent")
    }

    suspend fun getSkills(): List<SkillInfoDto> {
        return getV2List("/api/skill")
    }

    suspend fun getMcpStatus(directory: String? = null): List<McpServerEntry> = withContext(Dispatchers.IO) {
        val params = mutableMapOf<String, String>()
        directory?.let { params["location[directory]"] = it }
        val request = requestBuilder("GET", "/api/mcp", params).get().build()
        val route = currentRoute()
        try {
            val response = client.newCall(request).execute()
            route?.let { routeEvidenceReporter?.reportSuccess(it) }
            val body = response.body?.string() ?: return@withContext emptyList()
            if (!response.isSuccessful) {
                throw ServerUnavailableException("HTTP ${response.code}: $body")
            }
            val root = Json.parseToJsonElement(body).jsonObject
            val dataArr = root["data"] ?: JsonArray(emptyList())
            dataArr.jsonArray.mapNotNull { element ->
                val obj = element.jsonObject
                McpServerEntry(
                    name = obj["name"]?.jsonPrimitive?.content ?: return@mapNotNull null,
                    status = obj["status"]?.jsonPrimitive?.content ?: "unknown",
                    error = obj["error"]?.jsonPrimitive?.content,
                )
            }
        } catch (e: Exception) {
            route?.let { routeEvidenceReporter?.reportNetworkFailure(it, e.message) }
            throw e
        }
    }

    suspend fun connectMcp(name: String, directory: String? = null) {
        val params = mutableMapOf<String, String>()
        directory?.let { params["location[directory]"] = it }
        postV2Unit("/api/experimental/mcp/$name/connect", emptyMap<String, String>(), params)
    }

    suspend fun disconnectMcp(name: String, directory: String? = null) {
        val params = mutableMapOf<String, String>()
        directory?.let { params["location[directory]"] = it }
        postV2Unit("/api/experimental/mcp/$name/disconnect", emptyMap<String, String>(), params)
    }

    suspend fun compactSession(sessionID: String, directory: String? = null) {
        val params = mutableMapOf<String, String>()
        directory?.let { params["location[directory]"] = it }
        postV2Unit("/api/session/$sessionID/compact", JsonObject(emptyMap()), params)
    }

    suspend fun bridgeListRoots(): List<BridgeRootEntryDto> {
        return getList("/api/bridge/fs/roots")
    }

    suspend fun bridgeListDir(path: String): List<BridgeDirEntryDto> {
        return getList("/api/bridge/fs/list", mapOf("path" to path))
    }

    suspend fun bridgeStat(path: String): BridgeFileStatDto {
        return get("/api/bridge/fs/stat", mapOf("path" to path))
    }

    suspend fun bridgeReadFile(path: String): BridgeFileContent {
        val url = buildUrl("/api/bridge/fs/read", mapOf("path" to path))
        val request = Request.Builder().url(url).get().build()
        val response = client.newCall(request).execute()
        if (!response.isSuccessful) {
            throw ServerUnavailableException("HTTP ${response.code}")
        }
        val mime = response.header("content-type", "text/plain") ?: "text/plain"
        if (mime.startsWith("text/") || mime.contains("json") || mime.contains("xml") || mime.contains("yaml") || mime.contains("markdown") || mime.contains("toml")) {
            val body = response.body?.string() ?: ""
            return BridgeFileContent(content = body, mime = mime, isBase64 = false)
        }
        val body = response.body?.string() ?: ""
        if (body.startsWith("{")) {
            try {
                val element = Json.parseToJsonElement(body)
                val obj = element.jsonObject
                val encoding = obj["encoding"]?.jsonPrimitive?.content
                val fileMime = obj["mime"]?.jsonPrimitive?.content ?: "application/octet-stream"
                if (encoding == "base64") {
                    val data = obj["data"]?.jsonPrimitive?.content ?: ""
                    val bytes = android.util.Base64.decode(data, android.util.Base64.DEFAULT)
                    return BridgeFileContent(content = String(bytes, Charsets.UTF_8), mime = fileMime, isBase64 = true)
                }
            } catch (_: Exception) {}
        }
        return BridgeFileContent(content = body, mime = mime, isBase64 = false)
    }

    suspend fun bridgeWriteFile(path: String, content: String, createDirs: Boolean = false) {
        val body = BridgeWriteRequest(path, content, createDirs)
        val jsonStr = json.encodeToString(BridgeWriteRequest.serializer(), body)
        val requestBody = jsonStr.toRequestBody(jsonMediaType)
        val url = buildUrl("/api/bridge/fs/write", emptyMap())
        val request = Request.Builder().url(url).post(requestBody).build()
        val response = client.newCall(request).execute()
        if (!response.isSuccessful) {
            throw ServerUnavailableException("HTTP ${response.code}")
        }
    }

    suspend fun bridgeUploadFile(path: String, bytes: ByteArray, createDirs: Boolean = true) {
        val params = mapOf("path" to path, "createDirs" to createDirs.toString())
        val url = buildUrl("/api/bridge/fs/upload", params)
        val requestBody = bytes.toRequestBody("application/octet-stream".toMediaType())
        val request = Request.Builder().url(url).put(requestBody).build()
        val response = client.newCall(request).execute()
        if (!response.isSuccessful) {
            throw ServerUnavailableException("Upload failed: HTTP ${response.code}")
        }
    }

    suspend fun bridgeMkdir(path: String, recursive: Boolean = true) {
        val body = BridgeMkdirRequest(path, recursive)
        val jsonStr = json.encodeToString(BridgeMkdirRequest.serializer(), body)
        val requestBody = jsonStr.toRequestBody(jsonMediaType)
        val url = buildUrl("/api/bridge/fs/mkdir", emptyMap())
        val request = Request.Builder().url(url).post(requestBody).build()
        val response = client.newCall(request).execute()
        if (!response.isSuccessful) {
            throw ServerUnavailableException("HTTP ${response.code}")
        }
    }

    suspend fun bridgeDelete(path: String, recursive: Boolean = false) {
        val body = BridgeDeleteRequest(path, recursive)
        val jsonStr = json.encodeToString(BridgeDeleteRequest.serializer(), body)
        val requestBody = jsonStr.toRequestBody(jsonMediaType)
        val url = buildUrl("/api/bridge/fs/delete", emptyMap())
        val request = Request.Builder().url(url).post(requestBody).build()
        val response = client.newCall(request).execute()
        if (!response.isSuccessful) {
            throw ServerUnavailableException("Delete failed: HTTP ${response.code}")
        }
    }

    suspend fun bridgeRename(source: String, destination: String) {
        val body = BridgeRenameRequest(source, destination)
        val jsonStr = json.encodeToString(BridgeRenameRequest.serializer(), body)
        val requestBody = jsonStr.toRequestBody(jsonMediaType)
        val url = buildUrl("/api/bridge/fs/rename", emptyMap())
        val request = Request.Builder().url(url).post(requestBody).build()
        val response = client.newCall(request).execute()
        if (!response.isSuccessful) {
            throw ServerUnavailableException("Rename failed: HTTP ${response.code}")
        }
    }

    suspend fun bridgeSearch(path: String, query: String, searchType: String = "filename", maxResults: Int = 50, glob: String? = null): List<BridgeSearchResultDto> {
        val body = BridgeSearchRequest(path, query, searchType, maxResults, glob)
        val jsonStr = json.encodeToString(BridgeSearchRequest.serializer(), body)
        val requestBody = jsonStr.toRequestBody(jsonMediaType)
        val url = buildUrl("/api/bridge/fs/search", emptyMap())
        val request = Request.Builder().url(url).post(requestBody).build()
        val response = client.newCall(request).execute()
        val responseBody = response.body?.string() ?: return emptyList()
        if (!response.isSuccessful) {
            throw ServerUnavailableException("HTTP ${response.code}: $responseBody")
        }
        return json.decodeFromString(responseBody)
    }

    suspend fun bridgeGitStatus(path: String): List<BridgeGitStatusEntry> {
        return getList("/api/bridge/git/status", mapOf("path" to path))
    }

    suspend fun bridgeGitDiff(file: String): String {
        val url = buildUrl("/api/bridge/git/diff", mapOf("file" to file))
        val request = Request.Builder().url(url).get().build()
        val response = client.newCall(request).execute()
        if (!response.isSuccessful) {
            throw ServerUnavailableException("HTTP ${response.code}")
        }
        return response.body?.string() ?: ""
    }

    suspend fun bridgeStatus(): BridgeStatusResponse {
        return get("/api/bridge/status")
    }

    suspend fun bridgeLanCandidates(): LanCandidatesResponse {
        return get("/api/bridge/network/lan")
    }

    suspend fun bridgePairRequest(): PairRequestResponse {
        return post("/api/bridge/pair/request", JsonObject(emptyMap()))
    }

    suspend fun bridgePairConfirm(pin: String): PairConfirmResponse = withContext(Dispatchers.IO) {
        val body = PairConfirmRequest(pin)
        val jsonStr = json.encodeToString(PairConfirmRequest.serializer(), body)
        val requestBody = jsonStr.toRequestBody(jsonMediaType)
        val url = buildUrl("/api/bridge/pair/confirm", emptyMap())
        val request = Request.Builder().url(url).post(requestBody).build()
        val response = client.newCall(request).execute()
        val responseBody = response.body?.string() ?: throw ServerUnavailableException("Empty response")
        if (!response.isSuccessful) {
            throw ServerUnavailableException("HTTP ${response.code}: $responseBody")
        }
        json.decodeFromString(responseBody)
    }

    suspend fun bridgeScanPairConfirm(scanToken: String, deviceName: String, clientDeviceId: String): ScanPairConfirmResponse = withContext(Dispatchers.IO) {
        val body = ScanPairConfirmRequest(scanToken, deviceName, clientDeviceId)
        val jsonStr = json.encodeToString(ScanPairConfirmRequest.serializer(), body)
        val requestBody = jsonStr.toRequestBody(jsonMediaType)
        val url = buildUrl("/api/bridge/pair/scan-confirm", emptyMap())
        val request = Request.Builder().url(url).post(requestBody).build()
        val response = client.newCall(request).execute()
        val responseBody = response.body?.string() ?: throw ServerUnavailableException("Empty response")
        if (!response.isSuccessful) {
            throw ServerUnavailableException("HTTP ${response.code}: $responseBody")
        }
        json.decodeFromString(responseBody)
    }

    suspend fun bridgeScanPairConfirmViaGateway(
        gatewayUrl: String,
        instanceId: String,
        scanToken: String,
        deviceName: String,
        clientDeviceId: String,
    ): ScanPairConfirmResponse = withContext(Dispatchers.IO) {
        val body = ScanPairConfirmRequest(scanToken, deviceName, clientDeviceId)
        val jsonStr = json.encodeToString(ScanPairConfirmRequest.serializer(), body)
        val requestBody = jsonStr.toRequestBody(jsonMediaType)
        val url = "$gatewayUrl/api/bridge/pair/scan-confirm"
        val request = Request.Builder()
            .url(url)
            .header("X-Instance-Id", instanceId)
            .post(requestBody)
            .build()
        val response = client.newCall(request).execute()
        val responseBody = response.body?.string() ?: throw ServerUnavailableException("Empty response")
        if (!response.isSuccessful) {
            throw ServerUnavailableException("HTTP ${response.code}: $responseBody")
        }
        json.decodeFromString(responseBody)
    }

    suspend fun bridgeLoginConfirm(
        baseUrl: String,
        authToken: String,
        sessionId: String,
    ) = withContext(Dispatchers.IO) {
        val body = LoginConfirmRequest(sessionId)
        val jsonStr = json.encodeToString(LoginConfirmRequest.serializer(), body)
        val requestBody = jsonStr.toRequestBody(jsonMediaType)
        val url = "$baseUrl/api/bridge/login/confirm"
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $authToken")
            .post(requestBody)
            .build()
        val response = client.newCall(request).execute()
        val responseBody = response.body?.string() ?: throw ServerUnavailableException("Empty response")
        if (!response.isSuccessful) {
            throw ServerUnavailableException("HTTP ${response.code}: $responseBody")
        }
    }

    suspend fun bridgeLoginConfirmViaGateway(
        gatewayUrl: String,
        instanceId: String,
        authToken: String,
        sessionId: String,
    ) = withContext(Dispatchers.IO) {
        val body = LoginConfirmRequest(sessionId)
        val jsonStr = json.encodeToString(LoginConfirmRequest.serializer(), body)
        val requestBody = jsonStr.toRequestBody(jsonMediaType)
        val url = "$gatewayUrl/api/bridge/login/confirm"
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $authToken")
            .header("X-Instance-Id", instanceId)
            .post(requestBody)
            .build()
        val response = client.newCall(request).execute()
        val responseBody = response.body?.string() ?: throw ServerUnavailableException("Empty response")
        if (!response.isSuccessful) {
            throw ServerUnavailableException("HTTP ${response.code}: $responseBody")
        }
    }

    suspend fun isGatewayBridgeOnline(gatewayUrl: String, instanceId: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url("$gatewayUrl/api/gateway/status?instance_id=$instanceId")
                .get()
                .build()
            val response = OkHttpClient().newCall(request).execute()
            response.isSuccessful
        } catch (_: Exception) {
            false
        }
    }

    suspend fun bridgeOpencodeVersion(): OpencodeVersionResponse {
        return get("/api/bridge/opencode/latest-version")
    }

    suspend fun bridgeOpencodeUpgrade(): OpencodeUpgradeResponse {
        return post("/api/bridge/opencode/upgrade", JsonObject(emptyMap()))
    }

    suspend fun bridgeOpencodeUpgradeStatus(): OpencodeUpgradeStatusResponse {
        return get("/api/bridge/opencode/upgrade-status")
    }

    suspend fun bridgeOpencodeRestart() {
        postUnit("/api/bridge/opencode/restart", JsonObject(emptyMap()))
    }

    suspend fun bridgeUpgradeDownload(): JsonObject {
        return post("/api/bridge/upgrade/download", JsonObject(emptyMap()))
    }

    suspend fun bridgeUpgradeStatus(): BridgeUpgradeStatusDto {
        return get("/api/bridge/upgrade/status")
    }

    suspend fun bridgeUpgradeApply(): JsonObject {
        return post("/api/bridge/upgrade/apply", JsonObject(emptyMap()))
    }

    suspend fun bridgeDownloadFile(
        path: String,
        destFile: java.io.File,
        onProgress: ((downloaded: Long, total: Long) -> Unit)? = null,
    ) {
        val url = buildUrl("/api/bridge/fs/download", mapOf("path" to path))
        val request = Request.Builder().url(url).get().build()
        val response = downloadClient.newCall(request).execute()
        if (!response.isSuccessful) {
            throw ServerUnavailableException("HTTP ${response.code}")
        }
        val body = response.body ?: throw ServerUnavailableException("Empty response body")
        val contentLength = body.contentLength()
        destFile.parentFile?.mkdirs()
        body.byteStream().buffered().use { input ->
            destFile.outputStream().buffered(64 * 1024).use { output ->
                val buffer = ByteArray(64 * 1024)
                var downloaded = 0L
                var lastProgressTime = System.currentTimeMillis()
                while (true) {
                    val read = input.read(buffer)
                    if (read == -1) break
                    output.write(buffer, 0, read)
                    downloaded += read
                    val now = System.currentTimeMillis()
                    if (onProgress != null && now - lastProgressTime >= 1000) {
                        onProgress.invoke(downloaded, if (contentLength > 0) contentLength else downloaded)
                        lastProgressTime = now
                    }
                }
                output.flush()
                onProgress?.invoke(downloaded, if (contentLength > 0) contentLength else downloaded)
            }
        }
    }

    private suspend inline fun <reified T> get(path: String, params: Map<String, String> = emptyMap()): T = withContext(Dispatchers.IO) {
        val request = requestBuilder("GET", path, params).get().build()
        val route = currentRoute()
        try {
            val response = client.newCall(request).execute()
            route?.let { routeEvidenceReporter?.reportSuccess(it) }
            handleResponse(response)
        } catch (e: Exception) {
            route?.let { routeEvidenceReporter?.reportNetworkFailure(it, e.message) }
            throw e
        }
    }

    private suspend inline fun <reified T> getList(path: String, params: Map<String, String> = emptyMap()): List<T> = withContext(Dispatchers.IO) {
        val request = requestBuilder("GET", path, params).get().build()
        val route = currentRoute()
        try {
            val response = client.newCall(request).execute()
            route?.let { routeEvidenceReporter?.reportSuccess(it) }
            val body = response.body?.string() ?: return@withContext emptyList()
            if (!response.isSuccessful) {
                throw ServerUnavailableException("HTTP ${response.code}: $body")
            }
            json.decodeFromString(body)
        } catch (e: Exception) {
            route?.let { routeEvidenceReporter?.reportNetworkFailure(it, e.message) }
            throw e
        }
    }

    private suspend inline fun <reified T> post(path: String, body: Any, params: Map<String, String> = emptyMap()): T = withContext(Dispatchers.IO) {
        val jsonStr = when (body) {
            is JsonElement -> json.encodeToString(JsonElement.serializer(), body)
            else -> json.encodeToString(JsonElement.serializer(), mapToJson(body as Map<*, *>))
        }
        val requestBody = jsonStr.toRequestBody(jsonMediaType)
        val request = requestBuilder("POST", path, params)
            .post(requestBody)
            .build()
        val route = currentRoute()
        try {
            val response = client.newCall(request).execute()
            route?.let { routeEvidenceReporter?.reportSuccess(it) }
            handleResponse(response)
        } catch (e: Exception) {
            route?.let { routeEvidenceReporter?.reportNetworkFailure(it, e.message) }
            throw e
        }
    }

    private suspend fun postUnit(path: String, body: Any, params: Map<String, String> = emptyMap()) = withContext(Dispatchers.IO) {
        val jsonStr = when (body) {
            is JsonElement -> json.encodeToString(JsonElement.serializer(), body)
            is Map<*, *> -> json.encodeToString(JsonElement.serializer(), mapToJson(body))
            else -> json.encodeToString(JsonElement.serializer(), JsonPrimitive(body.toString()))
        }
        val requestBody = jsonStr.toRequestBody(jsonMediaType)
        val request = requestBuilder("POST", path, params)
            .post(requestBody)
            .build()
        runCatching { Log.d("OpencodeApiClient", "POST ${request.url} body=$jsonStr") }
        val route = currentRoute()
        try {
            val response = client.newCall(request).execute()
            route?.let { routeEvidenceReporter?.reportSuccess(it) }
            if (!response.isSuccessful) {
                val respBody = response.body?.string()?.take(500) ?: ""
                runCatching { Log.e("OpencodeApiClient", "POST ${request.url} failed: HTTP ${response.code} body=$respBody") }
                throw ServerUnavailableException("HTTP ${response.code}: $respBody")
            }
        } catch (e: Exception) {
            route?.let { routeEvidenceReporter?.reportNetworkFailure(it, e.message) }
            throw e
        }
    }

    private suspend inline fun <reified T> getV2Data(path: String, params: Map<String, String> = emptyMap()): T = withContext(Dispatchers.IO) {
        val request = requestBuilder("GET", path, params).get().build()
        val response = client.newCall(request).execute()
        val body = response.body?.string() ?: throw ServerUnavailableException("Empty response")
        if (!response.isSuccessful) throw ServerUnavailableException("HTTP ${response.code}: $body")
        val root = json.parseToJsonElement(body).jsonObject
        val dataElement = root["data"] ?: throw ServerUnavailableException("Missing data field")
        json.decodeFromString(json.encodeToString(JsonElement.serializer(), dataElement))
    }

    private suspend inline fun <reified T> getV2List(
        path: String,
        params: Map<String, String> = emptyMap(),
        headers: Map<String, String> = emptyMap(),
    ): List<T> = withContext(Dispatchers.IO) {
        val builder = requestBuilder("GET", path, params)
        headers.forEach { (name, value) -> builder.addHeader(name, value) }
        val request = builder.get().build()
        val response = client.newCall(request).execute()
        val body = response.body?.string() ?: return@withContext emptyList()
        if (!response.isSuccessful) throw ServerUnavailableException("HTTP ${response.code}: $body")
        val root = json.parseToJsonElement(body).jsonObject
        val dataElement = root["data"] ?: return@withContext emptyList()
        json.decodeFromString(json.encodeToString(JsonElement.serializer(), dataElement))
    }

    private suspend inline fun <reified T> postV2Data(path: String, body: Any, params: Map<String, String> = emptyMap()): T = withContext(Dispatchers.IO) {
        val jsonStr = when (body) {
            is JsonElement -> json.encodeToString(JsonElement.serializer(), body)
            else -> json.encodeToString(JsonElement.serializer(), mapToJson(body as Map<*, *>))
        }
        val requestBody = jsonStr.toRequestBody(jsonMediaType)
        val request = requestBuilder("POST", path, params).post(requestBody).build()
        val response = client.newCall(request).execute()
        val respBody = response.body?.string() ?: throw ServerUnavailableException("Empty response")
        if (!response.isSuccessful) throw ServerUnavailableException("HTTP ${response.code}: $respBody")
        val root = json.parseToJsonElement(respBody).jsonObject
        val dataElement = root["data"] ?: throw ServerUnavailableException("Missing data field")
        json.decodeFromString(json.encodeToString(JsonElement.serializer(), dataElement))
    }

    private suspend fun postV2RawData(path: String, body: Any, params: Map<String, String> = emptyMap()): JsonObject = withContext(Dispatchers.IO) {
        val jsonStr = when (body) {
            is JsonElement -> json.encodeToString(JsonElement.serializer(), body)
            is Map<*, *> -> json.encodeToString(JsonElement.serializer(), mapToJson(body))
            else -> json.encodeToString(JsonElement.serializer(), JsonPrimitive(body.toString()))
        }
        val requestBody = jsonStr.toRequestBody(jsonMediaType)
        val request = requestBuilder("POST", path, params).post(requestBody).build()
        val response = client.newCall(request).execute()
        val respBody = response.body?.string() ?: ""
        if (!response.isSuccessful) {
            throw ServerUnavailableException("HTTP ${response.code}: ${respBody.take(500)}")
        }
        respBody.takeIf { it.isNotBlank() }?.let {
            runCatching { json.parseToJsonElement(it).jsonObject["data"]?.jsonObject }.getOrNull()
        } ?: JsonObject(emptyMap())
    }

    private suspend fun postV2Unit(path: String, body: Any, params: Map<String, String> = emptyMap()) = withContext(Dispatchers.IO) {
        val jsonStr = when (body) {
            is JsonElement -> json.encodeToString(JsonElement.serializer(), body)
            is Map<*, *> -> json.encodeToString(JsonElement.serializer(), mapToJson(body))
            else -> json.encodeToString(JsonElement.serializer(), JsonPrimitive(body.toString()))
        }
        val requestBody = jsonStr.toRequestBody(jsonMediaType)
        val request = requestBuilder("POST", path, params).post(requestBody).build()
        val response = client.newCall(request).execute()
        if (!response.isSuccessful) {
            val respBody = response.body?.string()?.take(500) ?: ""
            throw ServerUnavailableException("HTTP ${response.code}: $respBody")
        }
    }

    private suspend fun patchV2Unit(path: String, body: Any, params: Map<String, String> = emptyMap()) = withContext(Dispatchers.IO) {
        val jsonStr = when (body) {
            is JsonElement -> json.encodeToString(JsonElement.serializer(), body)
            is Map<*, *> -> json.encodeToString(JsonElement.serializer(), mapToJson(body))
            else -> json.encodeToString(JsonElement.serializer(), JsonPrimitive(body.toString()))
        }
        val requestBody = jsonStr.toRequestBody(jsonMediaType)
        val request = requestBuilder("PATCH", path, params).patch(requestBody).build()
        val response = client.newCall(request).execute()
        if (!response.isSuccessful) {
            val respBody = response.body?.string()?.take(500) ?: ""
            throw ServerUnavailableException("HTTP ${response.code}: $respBody")
        }
    }

    private suspend fun deleteV2(path: String, params: Map<String, String> = emptyMap()) = withContext(Dispatchers.IO) {
        val request = requestBuilder("DELETE", path, params).delete().build()
        val response = client.newCall(request).execute()
        if (!response.isSuccessful) {
            val respBody = response.body?.string()?.take(500) ?: ""
            throw ServerUnavailableException("HTTP ${response.code}: $respBody")
        }
    }

    private fun mapToJson(map: Map<*, *>): JsonObject {
        return JsonObject(map.mapKeys { it.key.toString() }.mapValues { (_, v) ->
            when (v) {
                is JsonElement -> v
                is String -> JsonPrimitive(v)
                is Number -> JsonPrimitive(v)
                is Boolean -> JsonPrimitive(v)
                is Map<*, *> -> mapToJson(v)
                is List<*> -> JsonArray(v.map { item ->
                    when (item) {
                        is JsonElement -> item
                        is Map<*, *> -> mapToJson(item)
                        is List<*> -> listToJson(item)
                        is String -> JsonPrimitive(item)
                        else -> JsonPrimitive(item.toString())
                    }
                })
                else -> JsonPrimitive(v.toString())
            }
        })
    }

    private fun listToJson(list: List<*>): JsonArray {
        return JsonArray(list.map { item ->
            when (item) {
                is JsonElement -> item
                is Map<*, *> -> mapToJson(item)
                is List<*> -> listToJson(item)
                is String -> JsonPrimitive(item)
                else -> JsonPrimitive(item.toString())
            }
        })
    }

    private suspend fun delete(path: String) = withContext(Dispatchers.IO) {
        val request = Request.Builder().url("$baseUrl$path").delete().build()
        val route = currentRoute()
        try {
            val response = client.newCall(request).execute()
            route?.let { routeEvidenceReporter?.reportSuccess(it) }
            if (!response.isSuccessful && response.code != HttpURLConnection.HTTP_NO_CONTENT) {
                throw ServerUnavailableException("HTTP ${response.code}")
            }
        } catch (e: Exception) {
            route?.let { routeEvidenceReporter?.reportNetworkFailure(it, e.message) }
            throw e
        }
    }

    private suspend fun patch(path: String, body: Any) = withContext(Dispatchers.IO) {
        val jsonStr = when (body) {
            is JsonElement -> json.encodeToString(JsonElement.serializer(), body)
            is Map<*, *> -> json.encodeToString(JsonElement.serializer(), mapToJson(body as Map<*, *>))
            else -> json.encodeToString(JsonElement.serializer(), JsonPrimitive(body.toString()))
        }
        val requestBody = jsonStr.toRequestBody(jsonMediaType)
        val request = Request.Builder().url("$baseUrl$path").patch(requestBody).build()
        val route = currentRoute()
        try {
            val response = client.newCall(request).execute()
            route?.let { routeEvidenceReporter?.reportSuccess(it) }
            if (!response.isSuccessful && response.code != HttpURLConnection.HTTP_NO_CONTENT) {
                throw ServerUnavailableException("HTTP ${response.code}")
            }
        } catch (e: Exception) {
            route?.let { routeEvidenceReporter?.reportNetworkFailure(it, e.message) }
            throw e
        }
    }

    private fun currentRoute(): ConnectionRoute? {
        return activeProfileProvider.getActiveRoute()
    }

    private suspend inline fun <reified T> handleResponse(response: okhttp3.Response): T = withContext(Dispatchers.IO) {
        val body = response.body?.string() ?: throw ServerUnavailableException("Empty response")
        if (!response.isSuccessful) {
            when (response.code) {
                401 -> throw AuthException("Unauthorized: $body")
                404 -> throw NotFoundException("Not found: $body")
                else -> throw ServerUnavailableException("HTTP ${response.code}: $body")
            }
        }
        json.decodeFromString(body)
    }

    private fun requestBuilder(method: String, path: String, params: Map<String, String> = emptyMap()): Request.Builder {
        val isReadOnly = method == "GET" || method == "HEAD"
        val directory = params["directory"]
        val queryParams = if (isReadOnly) params else params - "directory"
        return Request.Builder()
            .url(buildUrl(path, queryParams))
            .apply {
                if (!isReadOnly && directory != null) {
                    header("x-opencode-directory", encodeDirectory(directory))
                }
            }
    }

    private fun encodeDirectory(directory: String): String {
        return URLEncoder.encode(directory, StandardCharsets.UTF_8.toString())
            .replace("+", "%20")
    }

    private fun buildUrl(path: String, params: Map<String, String>): String {
        val builder = "$baseUrl$path".toHttpUrl().newBuilder()
        params.forEach { (key, value) ->
            builder.addQueryParameter(key, value)
        }
        return builder.build().toString()
    }

    fun peek(request: Request): okhttp3.Response {
        return client.newCall(request).execute()
    }

    private companion object {
        const val GATEWAY_URL = "https://gateway.clawmate.net"
    }
}
