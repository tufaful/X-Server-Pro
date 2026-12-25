package com.example.server

import android.content.Context
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.GZIPOutputStream

data class AccessLogEntry(
    val id: Long,
    val timestamp: Long,
    val clientIp: String,
    val method: String,
    val path: String,
    val statusCode: Int,
    val durationMs: Long
)

private data class CachedStaticAsset(
    val rawBytes: ByteArray,
    val gzipBytes: ByteArray?,
    val mimeType: String,
    val etag: String
)

private data class LoginAttemptState(
    var failedAttempts: Int = 0,
    var lockedUntilMs: Long = 0L
)

class UploadSizeLimitExceededException(val maxBytes: Long) :
    Exception("File exceeds maximum upload size limit of ${maxBytes / (1024 * 1024)} MB")

class HttpServerEngine(
    private val context: Context,
    private val port: Int = 8080,
    private val customRootDir: File? = null,
    private val onLogEntry: ((AccessLogEntry) -> Unit)? = null,
    private val onActivity: (() -> Unit)? = null,
    private val onTransferStateChanged: ((activeDelta: Int) -> Unit)? = null,
    private val onBytesTransferred: ((sentDelta: Long, receivedDelta: Long) -> Unit)? = null,
    private val onActiveClientsChanged: ((activeCount: Int) -> Unit)? = null,
    private val onClipboardChanged: ((String) -> Unit)? = null,
    initialClipboardText: String = "",
    initialLanguage: String = "en"
) {
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private val isRunning = AtomicBoolean(false)
    private val workerCounter = AtomicInteger(1)

    // Bounded worker pool with core thread timeout to conserve memory when idle
    private val threadPool: ThreadPoolExecutor = ThreadPoolExecutor(
        4,
        24,
        60L,
        TimeUnit.SECONDS,
        LinkedBlockingQueue(128),
        ThreadFactory { runnable ->
            Thread(runnable, "XServer-Worker-${workerCounter.getAndIncrement()}").apply {
                isDaemon = true
            }
        },
        ThreadPoolExecutor.CallerRunsPolicy()
    ).apply {
        allowCoreThreadTimeOut(true)
    }

    private val logIdGenerator = AtomicLong(1)
    private val staticAssetCache = ConcurrentHashMap<String, CachedStaticAsset>()
    private val secureRandom = SecureRandom()
    private val validSessions = ConcurrentHashMap<String, Long>()
    private val loginAttempts = ConcurrentHashMap<String, LoginAttemptState>()
    private val recentClients = ConcurrentHashMap<String, Long>()
    val fileManager = FileManagerEngine(context, customRootDir)

    @Volatile var requirePin: Boolean = false
    @Volatile var pinCode: String = ""
    @Volatile var readOnlyMode: Boolean = false
    @Volatile var uploadOnlyMode: Boolean = false
    @Volatile var maxUploadBytes: Long = 0L // 0 = Unlimited
    @Volatile var idleTimeoutMinutes: Int = 0
    @Volatile var appLanguage: String = initialLanguage
    @Volatile var sharedClipboardText: String = initialClipboardText

    var showHiddenFiles: Boolean
        get() = fileManager.showHiddenFiles
        set(value) {
            fileManager.showHiddenFiles = value
        }

    fun clearAllSessions() {
        validSessions.clear()
    }

    fun getActiveClientCount(): Int {
        pruneRecentClients()
        return recentClients.size
    }

    fun start() {
        if (isRunning.get()) return
        try {
            serverSocket = ServerSocket().apply {
                reuseAddress = true
                receiveBufferSize = SOCKET_BUFFER_SIZE
                bind(InetSocketAddress(port), 64)
            }
            isRunning.set(true)

            acceptThread = Thread({
                while (isRunning.get()) {
                    try {
                        val client = serverSocket?.accept() ?: break
                        if (!threadPool.isShutdown) {
                            threadPool.execute {
                                handleClientConnection(client)
                            }
                        } else {
                            try { client.close() } catch (_: Exception) {}
                        }
                    } catch (_: Exception) {
                        if (!isRunning.get()) break
                    }
                }
            }, "XServer-Accept-$port").apply {
                isDaemon = true
                start()
            }
        } catch (e: Exception) {
            isRunning.set(false)
            throw e
        }
    }

    fun stop() {
        isRunning.set(false)
        try {
            serverSocket?.close()
        } catch (_: Exception) {}
        serverSocket = null
        try {
            acceptThread?.interrupt()
        } catch (_: Exception) {}
        acceptThread = null
        try {
            threadPool.shutdownNow()
        } catch (_: Exception) {}
        staticAssetCache.clear()
        validSessions.clear()
        loginAttempts.clear()
        recentClients.clear()
        onActiveClientsChanged?.invoke(0)
        fileManager.clearThumbnailCache()
    }

    fun isServerRunning(): Boolean = isRunning.get()

    private fun handleClientConnection(socket: Socket) {
        val startTime = System.currentTimeMillis()
        var statusCode = 200
        var requestMethod = "GET"
        var requestPath = "/"
        val clientIp = socket.inetAddress?.hostAddress ?: "unknown"

        onActivity?.invoke()
        onTransferStateChanged?.invoke(1)
        recordClientActivity(clientIp)

        try {
            socket.soTimeout = 45000
            socket.tcpNoDelay = true
            try {
                socket.sendBufferSize = SOCKET_BUFFER_SIZE
                socket.receiveBufferSize = SOCKET_BUFFER_SIZE
            } catch (_: Exception) {}

            val input = BufferedInputStream(socket.getInputStream(), STREAM_BUFFER_SIZE)
            val output = BufferedOutputStream(socket.getOutputStream(), STREAM_BUFFER_SIZE)

            // Read request line and headers
            val headerLines = readHeaderLines(input)
            if (headerLines.isEmpty()) {
                return
            }

            val requestLine = headerLines[0]
            val reqParts = requestLine.split(" ")
            if (reqParts.size < 2) {
                statusCode = sendError(output, 400, "Bad Request")
                return
            }

            requestMethod = reqParts[0].uppercase(Locale.ROOT)
            val rawUri = reqParts[1]

            val headers = HashMap<String, String>(headerLines.size)
            for (i in 1 until headerLines.size) {
                val line = headerLines[i]
                val colonIdx = line.indexOf(':')
                if (colonIdx > 0) {
                    val key = line.substring(0, colonIdx).trim().lowercase(Locale.ROOT)
                    val value = line.substring(colonIdx + 1).trim()
                    headers[key] = value
                }
            }

            // Parse URL and Query parameters
            val questionIdx = rawUri.indexOf('?')
            requestPath = if (questionIdx >= 0) rawUri.substring(0, questionIdx) else rawUri
            val queryString = if (questionIdx >= 0) rawUri.substring(questionIdx + 1) else ""
            val queryParams = parseQueryParams(queryString)

            // Handle CORS Preflight
            if (requestMethod == "OPTIONS") {
                sendCorsPreflight(output)
                statusCode = 204
                return
            }

            val acceptEncoding = headers["accept-encoding"]
            val sessionToken = extractCookieValue(headers["cookie"], SESSION_COOKIE_NAME)

            // Handle auth status endpoint for all states
            if (requestPath == "/api/auth/status") {
                val currentRequirePin = requirePin
                val currentPinCode = pinCode
                val pinAuthorized = isRequestAuthorized(headers, sessionToken, currentRequirePin, currentPinCode)

                val status = JSONObject()
                status.put("requirePin", currentRequirePin)
                status.put("authenticated", pinAuthorized)
                status.put("readOnlyMode", readOnlyMode)
                status.put("uploadOnlyMode", uploadOnlyMode)
                status.put("language", appLanguage)
                sendJsonResponse(output, 200, status.toString(), acceptEncoding)
                statusCode = 200
                return
            }

            // Handle PIN login endpoint with brute-force lockout protection & HttpOnly session cookie
            if (requestPath == "/api/auth/login" && requestMethod == "POST") {
                val currentRequirePin = requirePin
                val currentPinCode = pinCode
                val now = System.currentTimeMillis()
                val attemptState = loginAttempts.computeIfAbsent(clientIp) { LoginAttemptState() }

                synchronized(attemptState) {
                    if (attemptState.lockedUntilMs > now) {
                        val retryAfterSec = ((attemptState.lockedUntilMs - now + 999L) / 1000L).coerceAtLeast(1L)
                        val res = JSONObject()
                        res.put("success", false)
                        res.put("locked", true)
                        res.put("retryAfterSeconds", retryAfterSec)
                        res.put("error", "Too many failed attempts. Try again in ${retryAfterSec}s.")
                        sendJsonResponse(
                            output = output,
                            statusCode = 429,
                            json = res.toString(),
                            acceptEncoding = acceptEncoding,
                            extraHeaders = listOf("Retry-After: $retryAfterSec")
                        )
                        statusCode = 429
                        return
                    }
                }

                val body = readBodyString(input, headers)
                val json = try { JSONObject(body) } catch (_: Exception) { JSONObject() }
                val inputPin = json.optString("pin", "")
                val success = !currentRequirePin || currentPinCode.isEmpty() || constantTimeEquals(inputPin, currentPinCode)

                if (success) {
                    loginAttempts.remove(clientIp)
                    val newToken = createSessionToken()
                    val cookieHeader = "Set-Cookie: $SESSION_COOKIE_NAME=$newToken; Path=/; HttpOnly; SameSite=Strict; Max-Age=$SESSION_MAX_AGE_SECONDS"
                    val res = JSONObject()
                    res.put("success", true)
                    res.put("requirePin", currentRequirePin)
                    res.put("uploadOnlyMode", uploadOnlyMode)
                    res.put("readOnlyMode", readOnlyMode)
                    res.put("language", appLanguage)
                    sendJsonResponse(
                        output = output,
                        statusCode = 200,
                        json = res.toString(),
                        acceptEncoding = acceptEncoding,
                        extraHeaders = listOf(cookieHeader)
                    )
                    statusCode = 200
                } else {
                    var lockedNow = false
                    var retryAfterSec = 0L
                    synchronized(attemptState) {
                        attemptState.failedAttempts++
                        if (attemptState.failedAttempts >= MAX_LOGIN_ATTEMPTS) {
                            attemptState.lockedUntilMs = now + LOCKOUT_DURATION_MS
                            attemptState.failedAttempts = 0
                            lockedNow = true
                            retryAfterSec = LOCKOUT_DURATION_MS / 1000L
                        }
                    }
                    val res = JSONObject()
                    res.put("success", false)
                    res.put("requirePin", currentRequirePin)
                    if (lockedNow) {
                        res.put("locked", true)
                        res.put("retryAfterSeconds", retryAfterSec)
                        res.put("error", "Too many failed attempts. Locked for ${retryAfterSec}s.")
                        sendJsonResponse(
                            output = output,
                            statusCode = 429,
                            json = res.toString(),
                            acceptEncoding = acceptEncoding,
                            extraHeaders = listOf("Retry-After: $retryAfterSec")
                        )
                        statusCode = 429
                    } else {
                        val remaining = (MAX_LOGIN_ATTEMPTS - attemptState.failedAttempts).coerceAtLeast(1)
                        res.put("remainingAttempts", remaining)
                        res.put("error", "Invalid PIN code.")
                        sendJsonResponse(output, 401, res.toString(), acceptEncoding)
                        statusCode = 401
                    }
                }
                return
            }

            // Handle logout endpoint (revokes session token & clears HttpOnly cookie)
            if (requestPath == "/api/auth/logout" && requestMethod == "POST") {
                if (!sessionToken.isNullOrEmpty()) {
                    validSessions.remove(sessionToken)
                }
                val clearCookie = "Set-Cookie: $SESSION_COOKIE_NAME=; Path=/; HttpOnly; SameSite=Strict; Max-Age=0"
                val res = JSONObject().put("success", true)
                sendJsonResponse(
                    output = output,
                    statusCode = 200,
                    json = res.toString(),
                    acceptEncoding = acceptEncoding,
                    extraHeaders = listOf(clearCookie)
                )
                statusCode = 200
                return
            }

            // Check authentication if PIN protection is active (cookie, Bearer, X-Access-PIN, or Basic Auth)
            val currentRequirePin = requirePin
            val currentPinCode = pinCode
            if (currentRequirePin && currentPinCode.isNotEmpty() && !isPublicStaticAsset(requestPath)) {
                val pinAuthorized = isRequestAuthorized(headers, sessionToken, currentRequirePin, currentPinCode)
                if (!pinAuthorized) {
                    statusCode = sendUnauthorized(output, "Authentication Required: Valid PIN session needed")
                    return
                }
            }

            // Route request
            statusCode = routeRequest(requestMethod, requestPath, queryParams, headers, input, output)

        } catch (_: Exception) {
            statusCode = 500
        } finally {
            onTransferStateChanged?.invoke(-1)
            onActivity?.invoke()
            val duration = System.currentTimeMillis() - startTime
            onLogEntry?.invoke(
                AccessLogEntry(
                    id = logIdGenerator.getAndIncrement(),
                    timestamp = startTime,
                    clientIp = clientIp,
                    method = requestMethod,
                    path = requestPath,
                    statusCode = statusCode,
                    durationMs = duration
                )
            )
            try {
                socket.close()
            } catch (_: Exception) {}
        }
    }

    private fun isPublicStaticAsset(path: String): Boolean {
        return path == "/" || path == "/index.html" || path.startsWith("/static/") ||
            path.endsWith(".css") || path.endsWith(".js") ||
            path.endsWith(".png") || path.endsWith(".svg") || path.endsWith(".ico")
    }

    private fun isRequestAuthorized(
        headers: Map<String, String>,
        sessionToken: String?,
        currentRequirePin: Boolean,
        currentPinCode: String
    ): Boolean {
        if (!currentRequirePin || currentPinCode.isEmpty()) return true
        if (!sessionToken.isNullOrEmpty() && isValidSessionToken(sessionToken)) return true
        val authHeader = headers["authorization"] ?: ""
        val xPin = headers["x-access-pin"] ?: headers["x-pin"] ?: ""
        if (xPin.isNotEmpty() && constantTimeEquals(xPin, currentPinCode)) return true
        if (authHeader.isNotEmpty()) {
            if (authHeader.startsWith("Bearer ", ignoreCase = true)) {
                val bearer = authHeader.substring(7).trim()
                if (constantTimeEquals(bearer, currentPinCode) || isValidSessionToken(bearer)) return true
            } else if (checkBasicAuth(authHeader, currentPinCode)) {
                return true
            }
        }
        return false
    }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        val ab = a.toByteArray(StandardCharsets.UTF_8)
        val bb = b.toByteArray(StandardCharsets.UTF_8)
        if (ab.size != bb.size) return false
        var diff = 0
        for (i in ab.indices) {
            diff = diff or (ab[i].toInt() xor bb[i].toInt())
        }
        return diff == 0
    }

    private fun createSessionToken(): String {
        val bytes = ByteArray(24)
        secureRandom.nextBytes(bytes)
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            sb.append(String.format(Locale.ROOT, "%02x", b))
        }
        val token = sb.toString()
        validSessions[token] = System.currentTimeMillis() + SESSION_MAX_AGE_MS
        // Opportunistically prune expired tokens
        if (validSessions.size > 64) {
            val now = System.currentTimeMillis()
            validSessions.entries.removeIf { it.value < now }
        }
        return token
    }

    private fun isValidSessionToken(token: String): Boolean {
        val expiry = validSessions[token] ?: return false
        val now = System.currentTimeMillis()
        if (expiry < now) {
            validSessions.remove(token)
            return false
        }
        validSessions[token] = now + SESSION_MAX_AGE_MS
        return true
    }

    private fun extractCookieValue(cookieHeader: String?, name: String): String? {
        if (cookieHeader.isNullOrEmpty()) return null
        val parts = cookieHeader.split(";")
        for (part in parts) {
            val idx = part.indexOf('=')
            if (idx > 0) {
                val key = part.substring(0, idx).trim()
                if (key == name) {
                    return part.substring(idx + 1).trim()
                }
            }
        }
        return null
    }

    private fun recordClientActivity(ip: String) {
        if (ip.isBlank() || ip == "unknown") return
        recentClients[ip] = System.currentTimeMillis()
        pruneRecentClients()
        onActiveClientsChanged?.invoke(recentClients.size)
    }

    private fun pruneRecentClients() {
        val cutoff = System.currentTimeMillis() - ACTIVE_CLIENT_WINDOW_MS
        recentClients.entries.removeIf { it.value < cutoff }
    }

    private fun checkBasicAuth(header: String, expectedPin: String): Boolean {
        if (!header.startsWith("Basic ", ignoreCase = true)) return false
        return try {
            val base64 = header.substring(6).trim()
            val decoded = String(android.util.Base64.decode(base64, android.util.Base64.DEFAULT), StandardCharsets.UTF_8)
            val parts = decoded.split(":", limit = 2)
            if (parts.size == 2) {
                constantTimeEquals(parts[1], expectedPin) || constantTimeEquals(parts[0], expectedPin)
            } else {
                constantTimeEquals(decoded, expectedPin)
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun routeRequest(
        method: String,
        path: String,
        queryParams: Map<String, String>,
        headers: Map<String, String>,
        input: InputStream,
        output: OutputStream
    ): Int {
        val acceptEncoding = headers["accept-encoding"]

        // Static Asset Serving (cached + ETag + GZIP)
        if (path == "/" || path == "/index.html" || path.startsWith("/static/") ||
            path.endsWith(".html") || path.endsWith(".css") || path.endsWith(".js") ||
            path.endsWith(".png") || path.endsWith(".svg") || path.endsWith(".ico")
        ) {
            return serveStaticAsset(path, headers, output)
        }

        // REST API Endpoints
        when {
            path == "/api/system/info" -> {
                val info = JSONObject()
                info.put("deviceModel", "${Build.MANUFACTURER} ${Build.MODEL}")
                info.put("androidVersion", "Android ${Build.VERSION.RELEASE}")
                info.put("sdkInt", Build.VERSION.SDK_INT)
                info.put("port", port)
                info.put("readOnlyMode", readOnlyMode)
                info.put("uploadOnlyMode", uploadOnlyMode)
                info.put("showHiddenFiles", showHiddenFiles)
                info.put("requirePin", requirePin)
                info.put("maxUploadBytes", maxUploadBytes)
                info.put("maxUploadSizeMb", if (maxUploadBytes <= 0L) 0 else (maxUploadBytes / (1024L * 1024L)))
                info.put("idleTimeoutMinutes", idleTimeoutMinutes)
                info.put("language", appLanguage)

                if (!uploadOnlyMode) {
                    info.put("rootPath", fileManager.rootDir.absolutePath)
                    info.put("storage", fileManager.getStorageStats().toJson())

                    val addresses = NetworkUtils.getActiveNetworkAddresses(context, port)
                    val ifacesArray = JSONArray()
                    addresses.forEach { addr ->
                        val obj = JSONObject()
                        obj.put("name", addr.displayName)
                        obj.put("ip", addr.ipAddress)
                        obj.put("url", addr.url)
                        ifacesArray.put(obj)
                    }
                    info.put("interfaces", ifacesArray)
                }

                sendJsonResponse(output, 200, info.toString(), acceptEncoding)
                return 200
            }

            // Shared Clipboard / Quick Text Drop
            path == "/api/clipboard" && method == "GET" -> {
                if (uploadOnlyMode) return sendError(output, 403, "Browsing is disabled in Upload-Only mode")
                val json = JSONObject().put("text", sharedClipboardText)
                sendJsonResponse(output, 200, json.toString(), acceptEncoding)
                return 200
            }

            path == "/api/clipboard" && method == "POST" -> {
                if (readOnlyMode) return sendError(output, 403, "Server is in Read-Only mode")
                val body = readBodyString(input, headers)
                val json = try { JSONObject(body) } catch (_: Exception) { JSONObject() }
                val text = json.optString("text", "").take(MAX_CLIPBOARD_LENGTH)
                sharedClipboardText = text
                onClipboardChanged?.invoke(text)
                val res = JSONObject().put("success", true).put("text", text)
                sendJsonResponse(output, 200, res.toString(), acceptEncoding)
                return 200
            }

            // List files - Supports /api/files and /api/fs/list (with GZIP compression)
            (path == "/api/files" || path == "/api/fs/list") && method == "GET" -> {
                if (uploadOnlyMode) return sendError(output, 403, "File browsing is disabled in Upload-Only mode")
                val rawPath = queryParams["path"]
                val targetPath = if (rawPath.isNullOrBlank() || rawPath == "null" || rawPath == "undefined") "/" else rawPath
                try {
                    val files = fileManager.listFiles(targetPath)
                    val json = JSONObject()
                    val array = JSONArray()
                    files.forEach { array.put(it.toJson()) }
                    json.put("path", targetPath)
                    json.put("files", array)
                    json.put("count", files.size)
                    json.put("readOnlyMode", readOnlyMode)
                    sendJsonResponse(output, 200, json.toString(), acceptEncoding)
                    return 200
                } catch (e: Exception) {
                    val errJson = JSONObject()
                    errJson.put("error", e.message ?: "Failed to list directory")
                    errJson.put("path", targetPath)
                    errJson.put("files", JSONArray())
                    sendJsonResponse(output, 500, errJson.toString(), acceptEncoding)
                    return 500
                }
            }

            // Fast Cached Thumbnail Generator with ETag / 304 support
            (path == "/api/thumbnail" || path == "/api/fs/thumbnail") && method == "GET" -> {
                if (uploadOnlyMode) return sendError(output, 403, "Disabled in Upload-Only mode")
                val filePath = queryParams["path"] ?: return sendError(output, 400, "Missing path parameter")
                val maxDim = (queryParams["size"]?.toIntOrNull() ?: 320).coerceIn(64, 720)

                val expectedEtag = fileManager.getThumbnailEtag(filePath, maxDim)
                val ifNoneMatch = headers["if-none-match"]?.trim()
                if (expectedEtag != null && ifNoneMatch == expectedEtag) {
                    sendNotModified(output, expectedEtag)
                    return 304
                }

                val result = fileManager.getThumbnail(filePath, maxDim)
                if (result != null && result.bytes.isNotEmpty()) {
                    val header = "HTTP/1.1 200 OK\r\n" +
                            "Content-Type: image/jpeg\r\n" +
                            "Content-Length: ${result.bytes.size}\r\n" +
                            "ETag: ${result.etag}\r\n" +
                            "Cache-Control: public, max-age=86400\r\n" +
                            "Access-Control-Allow-Origin: *\r\n" +
                            "Connection: close\r\n\r\n"
                    output.write(header.toByteArray(StandardCharsets.UTF_8))
                    output.write(result.bytes)
                    output.flush()
                    onBytesTransferred?.invoke(result.bytes.size.toLong(), 0L)
                    return 200
                } else {
                    return sendError(output, 404, "Thumbnail not available")
                }
            }

            // File Download with Range 206 support - Supports /api/download and /api/fs/download
            (path == "/api/download" || path == "/api/fs/download") && (method == "GET" || method == "HEAD") -> {
                if (uploadOnlyMode) return sendError(output, 403, "Downloads are disabled in Upload-Only mode")
                val filePath = queryParams["path"] ?: return sendError(output, 400, "Missing path parameter")
                val file = fileManager.resolveFile(filePath)
                if (!file.exists() || file.isDirectory) {
                    return sendError(output, 404, "File Not Found")
                }
                return serveFileDownload(file, headers, output, method == "HEAD")
            }

            // Zip compression stream - Supports /api/zip and /api/fs/zip
            (path == "/api/zip" || path == "/api/fs/zip") && method == "GET" -> {
                if (uploadOnlyMode) return sendError(output, 403, "Downloads are disabled in Upload-Only mode")
                val pathsParam = queryParams["paths"] ?: queryParams["path"] ?: return sendError(output, 400, "Missing paths")
                val pathsList = pathsParam.split(",").filter { it.isNotBlank() }
                if (pathsList.isEmpty()) {
                    return sendError(output, 400, "Empty paths list")
                }
                return serveZipStream(pathsList, output)
            }

            // Read text file (with GZIP compression)
            (path == "/api/read-text" || path == "/api/fs/read-text") && method == "GET" -> {
                if (uploadOnlyMode) return sendError(output, 403, "Reading files is disabled in Upload-Only mode")
                val filePath = queryParams["path"] ?: return sendError(output, 400, "Missing path")
                val text = fileManager.readTextFile(filePath)
                sendTextResponse(output, 200, text, "text/plain; charset=utf-8", acceptEncoding)
                return 200
            }

            // Save text file
            (path == "/api/save-text" || path == "/api/fs/save-text") && method == "POST" -> {
                if (readOnlyMode || uploadOnlyMode) return sendError(output, 403, "Editing files is disabled")
                val body = readBodyString(input, headers)
                val json = JSONObject(body)
                val targetPath = json.optString("path")
                val content = json.optString("content")
                val success = fileManager.saveTextFile(targetPath, content)
                val res = JSONObject()
                res.put("success", success)
                sendJsonResponse(output, if (success) 200 else 500, res.toString(), acceptEncoding)
                return if (success) 200 else 500
            }

            // Create directory
            (path == "/api/mkdir" || path == "/api/fs/mkdir") && method == "POST" -> {
                if (readOnlyMode || uploadOnlyMode) return sendError(output, 403, "Creating folders is disabled")
                val body = readBodyString(input, headers)
                val json = JSONObject(body)
                val parentDir = json.optString("parentDir", json.optString("path", "/"))
                val name = json.optString("name", "")
                val success = fileManager.createDirectory(parentDir, name)
                val res = JSONObject()
                res.put("success", success)
                sendJsonResponse(output, if (success) 200 else 400, res.toString(), acceptEncoding)
                return if (success) 200 else 400
            }

            // Delete item(s) - Supports DELETE /api/delete, DELETE /api/files, POST /api/delete, POST /api/fs/delete
            ((path == "/api/delete" || path == "/api/fs/delete" || path == "/api/files") && (method == "DELETE" || method == "POST" || method == "GET")) -> {
                if (readOnlyMode || uploadOnlyMode) return sendError(output, 403, "Deleting files is disabled")
                val singlePathParam = queryParams["path"]
                val list = mutableListOf<String>()
                if (!singlePathParam.isNullOrBlank()) {
                    list.add(singlePathParam)
                } else {
                    val body = readBodyString(input, headers)
                    if (body.isNotEmpty()) {
                        val json = try { JSONObject(body) } catch (_: Exception) { JSONObject() }
                        val pathsArray = json.optJSONArray("paths")
                        if (pathsArray != null) {
                            for (i in 0 until pathsArray.length()) {
                                list.add(pathsArray.getString(i))
                            }
                        } else if (json.has("path")) {
                            list.add(json.getString("path"))
                        }
                    }
                }
                val count = fileManager.deleteItems(list)
                val res = JSONObject()
                res.put("success", count > 0)
                res.put("deletedCount", count)
                sendJsonResponse(output, 200, res.toString(), acceptEncoding)
                return 200
            }

            // Rename single item
            (path == "/api/rename-item" || path == "/api/fs/rename-item") && method == "POST" -> {
                if (readOnlyMode || uploadOnlyMode) return sendError(output, 403, "Renaming is disabled")
                val body = readBodyString(input, headers)
                val json = JSONObject(body)
                val itemPath = json.optString("path")
                val newName = json.optString("newName")
                val success = fileManager.renameItem(itemPath, newName)
                val res = JSONObject()
                res.put("success", success)
                sendJsonResponse(output, if (success) 200 else 400, res.toString(), acceptEncoding)
                return if (success) 200 else 400
            }

            // Move multiple items
            (path == "/api/rename" || path == "/api/fs/rename" || path == "/api/move" || path == "/api/fs/move") && method == "POST" -> {
                if (readOnlyMode || uploadOnlyMode) return sendError(output, 403, "Moving files is disabled")
                val body = readBodyString(input, headers)
                val json = JSONObject(body)
                val sourcesArray = json.optJSONArray("sources") ?: JSONArray()
                val destDir = json.optString("destinationDir", "/")
                val list = mutableListOf<String>()
                for (i in 0 until sourcesArray.length()) {
                    list.add(sourcesArray.getString(i))
                }
                val count = fileManager.moveItems(list, destDir)
                val res = JSONObject()
                res.put("movedCount", count)
                sendJsonResponse(output, 200, res.toString(), acceptEncoding)
                return 200
            }

            // Copy multiple items
            (path == "/api/copy" || path == "/api/fs/copy") && method == "POST" -> {
                if (readOnlyMode || uploadOnlyMode) return sendError(output, 403, "Copying files is disabled")
                val body = readBodyString(input, headers)
                val json = JSONObject(body)
                val sourcesArray = json.optJSONArray("sources") ?: JSONArray()
                val destDir = json.optString("destinationDir", "/")
                val list = mutableListOf<String>()
                for (i in 0 until sourcesArray.length()) {
                    list.add(sourcesArray.getString(i))
                }
                val count = fileManager.copyItems(list, destDir)
                val res = JSONObject()
                res.put("copiedCount", count)
                sendJsonResponse(output, 200, res.toString(), acceptEncoding)
                return 200
            }

            // File Upload - Supports POST /api/upload and POST /api/fs/upload
            (path == "/api/upload" || path == "/api/fs/upload") && method == "POST" -> {
                if (readOnlyMode) return sendError(output, 403, "Server is in Read-Only mode")
                val targetDir = if (uploadOnlyMode) "/" else (queryParams["destinationDir"] ?: queryParams["path"] ?: "/")
                return handleMultipartUpload(input, headers, output, targetDir)
            }

            else -> {
                return sendError(output, 404, "Endpoint Not Found")
            }
        }
    }

    private fun serveStaticAsset(
        requestPath: String,
        headers: Map<String, String>,
        output: OutputStream
    ): Int {
        val cleanPath = when {
            requestPath == "/" || requestPath.isEmpty() -> "web/index.html"
            requestPath.startsWith("/") -> "web" + requestPath
            else -> "web/$requestPath"
        }

        val cached = staticAssetCache[cleanPath] ?: run {
            try {
                val rawBytes = context.assets.open(cleanPath).use { it.readBytes() }
                val mime = when {
                    cleanPath.endsWith(".html") -> "text/html; charset=utf-8"
                    cleanPath.endsWith(".css") -> "text/css; charset=utf-8"
                    cleanPath.endsWith(".js") -> "application/javascript; charset=utf-8"
                    cleanPath.endsWith(".png") -> "image/png"
                    cleanPath.endsWith(".svg") -> "image/svg+xml"
                    cleanPath.endsWith(".ico") -> "image/x-icon"
                    else -> "application/octet-stream"
                }
                val isCompressible = cleanPath.endsWith(".html") || cleanPath.endsWith(".css") ||
                    cleanPath.endsWith(".js") || cleanPath.endsWith(".svg")
                val gzipBytes = if (isCompressible && rawBytes.size >= 512) gzipCompress(rawBytes) else null
                val etag = "\"asset-${rawBytes.contentHashCode().toUInt().toString(16)}-${rawBytes.size}\""
                val entry = CachedStaticAsset(rawBytes, gzipBytes, mime, etag)
                staticAssetCache[cleanPath] = entry
                entry
            } catch (_: Exception) {
                if (!cleanPath.contains(".")) {
                    return serveStaticAsset("/index.html", headers, output)
                }
                return sendError(output, 404, "Asset Not Found: $cleanPath")
            }
        }

        val ifNoneMatch = headers["if-none-match"]?.trim()
        if (ifNoneMatch == cached.etag) {
            sendNotModified(output, cached.etag)
            return 304
        }

        val acceptsGzip = headers["accept-encoding"]?.contains("gzip", ignoreCase = true) == true
        val useGzip = acceptsGzip && cached.gzipBytes != null
        val payload = if (useGzip) cached.gzipBytes!! else cached.rawBytes

        val respHeaders = StringBuilder()
        respHeaders.append("HTTP/1.1 200 OK\r\n")
        respHeaders.append("Content-Type: ${cached.mimeType}\r\n")
        respHeaders.append("Content-Length: ${payload.size}\r\n")
        if (useGzip) {
            respHeaders.append("Content-Encoding: gzip\r\n")
            respHeaders.append("Vary: Accept-Encoding\r\n")
        }
        respHeaders.append("ETag: ${cached.etag}\r\n")
        respHeaders.append("Cache-Control: public, max-age=3600\r\n")
        respHeaders.append("Access-Control-Allow-Origin: *\r\n")
        respHeaders.append("Connection: close\r\n\r\n")

        output.write(respHeaders.toString().toByteArray(StandardCharsets.UTF_8))
        output.write(payload)
        output.flush()
        onBytesTransferred?.invoke(payload.size.toLong(), 0L)
        return 200
    }

    private fun serveFileDownload(
        file: File,
        headers: Map<String, String>,
        output: OutputStream,
        headOnly: Boolean
    ): Int {
        val fileLength = file.length()
        val mimeType = fileManager.getMimeType(file)
        val rangeHeader = headers["range"]
        val safeFileName = file.name.replace("\"", "_")

        if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
            // Range Request (Partial Content - 206)
            try {
                val rangeValue = rangeHeader.substring(6).substringBefore(",")
                val parts = rangeValue.split("-")
                val start = (parts[0].toLongOrNull() ?: 0L).coerceIn(0L, (fileLength - 1).coerceAtLeast(0L))
                val end = if (parts.size > 1 && parts[1].isNotEmpty()) {
                    (parts[1].toLongOrNull() ?: (fileLength - 1)).coerceIn(start, (fileLength - 1).coerceAtLeast(start))
                } else {
                    (fileLength - 1).coerceAtLeast(start)
                }

                val contentLength = if (fileLength == 0L) 0L else (end - start + 1)
                val responseHeaders = StringBuilder()
                responseHeaders.append("HTTP/1.1 206 Partial Content\r\n")
                responseHeaders.append("Content-Type: $mimeType\r\n")
                responseHeaders.append("Content-Range: bytes $start-$end/$fileLength\r\n")
                responseHeaders.append("Content-Length: $contentLength\r\n")
                responseHeaders.append("Accept-Ranges: bytes\r\n")
                responseHeaders.append("Access-Control-Allow-Origin: *\r\n")
                responseHeaders.append("Connection: close\r\n\r\n")

                output.write(responseHeaders.toString().toByteArray(StandardCharsets.UTF_8))
                if (!headOnly && contentLength > 0L) {
                    FileInputStream(file).use { fis ->
                        skipFully(fis, start)
                        var bytesRemaining = contentLength
                        val buffer = ByteArray(STREAM_BUFFER_SIZE)
                        while (bytesRemaining > 0) {
                            val toRead = if (bytesRemaining < buffer.size) bytesRemaining.toInt() else buffer.size
                            val read = fis.read(buffer, 0, toRead)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            bytesRemaining -= read
                            onBytesTransferred?.invoke(read.toLong(), 0L)
                        }
                    }
                    output.flush()
                }
                return 206
            } catch (_: Exception) {
                // If range parsing fails, fall back to full download
            }
        }

        // Full File Transfer (200 OK)
        val responseHeaders = StringBuilder()
        responseHeaders.append("HTTP/1.1 200 OK\r\n")
        responseHeaders.append("Content-Type: $mimeType\r\n")
        responseHeaders.append("Content-Length: $fileLength\r\n")
        responseHeaders.append("Accept-Ranges: bytes\r\n")
        responseHeaders.append("Content-Disposition: inline; filename=\"$safeFileName\"\r\n")
        responseHeaders.append("Access-Control-Allow-Origin: *\r\n")
        responseHeaders.append("Connection: close\r\n\r\n")

        output.write(responseHeaders.toString().toByteArray(StandardCharsets.UTF_8))
        if (!headOnly) {
            FileInputStream(file).use { fis ->
                val buffer = ByteArray(STREAM_BUFFER_SIZE)
                var read: Int
                while (fis.read(buffer).also { read = it } != -1) {
                    output.write(buffer, 0, read)
                    onBytesTransferred?.invoke(read.toLong(), 0L)
                }
            }
            output.flush()
        }
        return 200
    }

    private fun skipFully(fis: FileInputStream, bytesToSkip: Long) {
        var remaining = bytesToSkip
        while (remaining > 0) {
            val skipped = fis.skip(remaining)
            if (skipped <= 0) break
            remaining -= skipped
        }
    }

    private fun serveZipStream(paths: List<String>, output: OutputStream): Int {
        val dateFormat = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val filename = "files_$dateFormat.zip"

        val headers = StringBuilder()
        headers.append("HTTP/1.1 200 OK\r\n")
        headers.append("Content-Type: application/zip\r\n")
        headers.append("Content-Disposition: attachment; filename=\"$filename\"\r\n")
        headers.append("Access-Control-Allow-Origin: *\r\n")
        headers.append("Connection: close\r\n\r\n")

        output.write(headers.toString().toByteArray(StandardCharsets.UTF_8))
        val countingOut = object : OutputStream() {
            override fun write(b: Int) {
                output.write(b)
                onBytesTransferred?.invoke(1L, 0L)
            }
            override fun write(b: ByteArray, off: Int, len: Int) {
                output.write(b, off, len)
                onBytesTransferred?.invoke(len.toLong(), 0L)
            }
            override fun flush() {
                output.flush()
            }
        }
        fileManager.writeZipStream(paths, countingOut)
        output.flush()
        return 200
    }

    private fun handleMultipartUpload(
        input: InputStream,
        headers: Map<String, String>,
        output: OutputStream,
        defaultDestinationDir: String = "/"
    ): Int {
        val contentType = headers["content-type"] ?: return sendError(output, 400, "Missing Content-Type")
        val boundaryIndex = contentType.indexOf("boundary=")
        if (boundaryIndex < 0) return sendError(output, 400, "Missing boundary in multipart form")

        val boundary = contentType.substring(boundaryIndex + 9).substringBefore(';').trim().replace("\"", "")
        val contentLength = headers["content-length"]?.toLongOrNull() ?: 0L
        val limitBytes = maxUploadBytes

        // Fast upfront check using Content-Length (allowing 64 KB for multipart form headers)
        if (limitBytes > 0L && contentLength > limitBytes + 65536L) {
            val limitMb = (limitBytes / (1024L * 1024L)).coerceAtLeast(1L)
            return sendError(output, 413, "Payload Too Large: Maximum upload limit is $limitMb MB")
        }

        try {
            val parser = MultipartStreamParser(
                input = input,
                boundary = boundary,
                fileManager = fileManager,
                destinationDir = if (uploadOnlyMode) "/" else defaultDestinationDir,
                maxFileSizeBytes = limitBytes,
                enforceRootOnUpload = uploadOnlyMode,
                onBytesReceived = { delta ->
                    onBytesTransferred?.invoke(0L, delta)
                }
            )
            val uploadedFiles = parser.parseAndSave()

            val res = JSONObject()
            res.put("success", true)
            res.put("uploadedFiles", JSONArray(uploadedFiles))
            sendJsonResponse(output, 200, res.toString(), headers["accept-encoding"])
            return 200
        } catch (e: UploadSizeLimitExceededException) {
            return sendError(output, 413, e.message ?: "File exceeds upload size limit")
        } catch (e: Exception) {
            return sendError(output, 500, "Upload failed: ${e.message}")
        }
    }

    private fun sendNotModified(output: OutputStream, etag: String) {
        val header = "HTTP/1.1 304 Not Modified\r\n" +
                "ETag: $etag\r\n" +
                "Cache-Control: public, max-age=3600\r\n" +
                "Access-Control-Allow-Origin: *\r\n" +
                "Connection: close\r\n\r\n"
        output.write(header.toByteArray(StandardCharsets.UTF_8))
        output.flush()
    }

    private fun sendJsonResponse(
        output: OutputStream,
        statusCode: Int,
        json: String,
        acceptEncoding: String? = null,
        extraHeaders: List<String> = emptyList()
    ) {
        sendTextResponse(output, statusCode, json, "application/json; charset=utf-8", acceptEncoding, extraHeaders)
    }

    private fun sendTextResponse(
        output: OutputStream,
        statusCode: Int,
        text: String,
        contentType: String,
        acceptEncoding: String? = null,
        extraHeaders: List<String> = emptyList()
    ) {
        val rawBytes = text.toByteArray(StandardCharsets.UTF_8)
        val shouldGzip = acceptEncoding?.contains("gzip", ignoreCase = true) == true && rawBytes.size >= 512
        val payload = if (shouldGzip) gzipCompress(rawBytes) else rawBytes
        val statusText = when (statusCode) {
            200 -> "OK"
            204 -> "No Content"
            304 -> "Not Modified"
            400 -> "Bad Request"
            401 -> "Unauthorized"
            403 -> "Forbidden"
            404 -> "Not Found"
            413 -> "Payload Too Large"
            429 -> "Too Many Requests"
            500 -> "Internal Server Error"
            else -> "Response"
        }

        val header = StringBuilder()
        header.append("HTTP/1.1 $statusCode $statusText\r\n")
        header.append("Content-Type: $contentType\r\n")
        header.append("Content-Length: ${payload.size}\r\n")
        if (shouldGzip) {
            header.append("Content-Encoding: gzip\r\n")
            header.append("Vary: Accept-Encoding\r\n")
        }
        extraHeaders.forEach { h ->
            header.append(h).append("\r\n")
        }
        header.append("X-Content-Type-Options: nosniff\r\n")
        header.append("Access-Control-Allow-Origin: *\r\n")
        header.append("Access-Control-Allow-Headers: Content-Type, Authorization, Range, X-Access-PIN, *\r\n")
        header.append("Connection: close\r\n\r\n")

        output.write(header.toString().toByteArray(StandardCharsets.UTF_8))
        output.write(payload)
        output.flush()
        onBytesTransferred?.invoke(payload.size.toLong(), 0L)
    }

    private fun gzipCompress(data: ByteArray): ByteArray {
        val baos = ByteArrayOutputStream(data.size / 2 + 64)
        GZIPOutputStream(baos).use { gzip ->
            gzip.write(data)
        }
        return baos.toByteArray()
    }

    private fun sendError(output: OutputStream, statusCode: Int, message: String): Int {
        val json = JSONObject()
        json.put("error", message)
        json.put("statusCode", statusCode)
        sendJsonResponse(output, statusCode, json.toString())
        return statusCode
    }

    private fun sendUnauthorized(output: OutputStream, message: String): Int {
        val json = JSONObject()
        json.put("error", message)
        json.put("statusCode", 401)
        val bytes = json.toString().toByteArray(StandardCharsets.UTF_8)
        val header = "HTTP/1.1 401 Unauthorized\r\n" +
                "Content-Type: application/json; charset=utf-8\r\n" +
                "WWW-Authenticate: Basic realm=\"X-Server Pro Protected\"\r\n" +
                "Access-Control-Allow-Origin: *\r\n" +
                "Access-Control-Allow-Headers: Content-Type, Authorization, Range, X-Access-PIN, *\r\n" +
                "Content-Length: ${bytes.size}\r\n" +
                "Connection: close\r\n\r\n"
        output.write(header.toByteArray(StandardCharsets.UTF_8))
        output.write(bytes)
        output.flush()
        return 401
    }

    private fun sendCorsPreflight(output: OutputStream) {
        val header = "HTTP/1.1 204 No Content\r\n" +
                "Access-Control-Allow-Origin: *\r\n" +
                "Access-Control-Allow-Methods: GET, POST, OPTIONS, DELETE, PUT, HEAD\r\n" +
                "Access-Control-Allow-Headers: Content-Type, Authorization, Range, X-Access-PIN, *\r\n" +
                "Access-Control-Max-Age: 86400\r\n" +
                "Connection: close\r\n\r\n"
        output.write(header.toByteArray(StandardCharsets.UTF_8))
        output.flush()
    }

    private fun readHeaderLines(input: InputStream): List<String> {
        val lines = mutableListOf<String>()
        val currentLine = StringBuilder(128)

        while (true) {
            val c = input.read()
            if (c == -1) break

            if (c == '\n'.code) {
                val line = currentLine.toString()
                if (line.isEmpty()) {
                    break
                }
                lines.add(line)
                currentLine.setLength(0)
            } else if (c != '\r'.code) {
                currentLine.append(c.toChar())
            }
        }
        return lines
    }

    private fun readBodyString(input: InputStream, headers: Map<String, String>): String {
        val contentLength = headers["content-length"]?.toIntOrNull() ?: return ""
        if (contentLength <= 0 || contentLength > 10 * 1024 * 1024) return ""
        val bytes = ByteArray(contentLength)
        var totalRead = 0
        while (totalRead < contentLength) {
            val read = input.read(bytes, totalRead, contentLength - totalRead)
            if (read == -1) break
            totalRead += read
        }
        return String(bytes, 0, totalRead, StandardCharsets.UTF_8)
    }

    private fun parseQueryParams(query: String): Map<String, String> {
        if (query.isEmpty()) return emptyMap()
        val params = HashMap<String, String>()
        val pairs = query.split("&")
        for (pair in pairs) {
            val idx = pair.indexOf('=')
            if (idx > 0) {
                val key = URLDecoder.decode(pair.substring(0, idx), "UTF-8")
                val value = URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
                params[key] = value
            }
        }
        return params
    }

    companion object {
        private const val SOCKET_BUFFER_SIZE = 131072
        private const val STREAM_BUFFER_SIZE = 65536
        private const val SESSION_COOKIE_NAME = "wfs_session"
        private const val SESSION_MAX_AGE_SECONDS = 43200L // 12 hours
        private const val SESSION_MAX_AGE_MS = SESSION_MAX_AGE_SECONDS * 1000L
        private const val MAX_LOGIN_ATTEMPTS = 5
        private const val LOCKOUT_DURATION_MS = 30_000L
        private const val ACTIVE_CLIENT_WINDOW_MS = 60_000L
        private const val MAX_CLIPBOARD_LENGTH = 100_000
    }
}

/**
 * High-speed 64 KB buffered streaming Multipart/form-data parser that writes uploaded files
 * directly to disk with sliding-window boundary detection and strict size limit enforcement.
 */
class MultipartStreamParser(
    private val input: InputStream,
    private val boundary: String,
    private val fileManager: FileManagerEngine,
    private var destinationDir: String = "/",
    private val maxFileSizeBytes: Long = 0L,
    private val enforceRootOnUpload: Boolean = false,
    private val onBytesReceived: ((Long) -> Unit)? = null
) {
    private val buffer = ByteArray(BUFFER_SIZE)
    private var bufPos = 0
    private var bufLen = 0
    private var eofReached = false

    fun parseAndSave(): List<String> {
        val uploadedFiles = mutableListOf<String>()

        // Advance to initial boundary
        var line = readLine() ?: return uploadedFiles
        while (!line.contains("--$boundary")) {
            line = readLine() ?: return uploadedFiles
        }
        if (line.contains("--$boundary--")) return uploadedFiles

        while (true) {
            val partHeaders = HashMap<String, String>()
            while (true) {
                val hLine = readLine() ?: break
                if (hLine.isEmpty()) break
                val colon = hLine.indexOf(':')
                if (colon > 0) {
                    val key = hLine.substring(0, colon).trim().lowercase(Locale.ROOT)
                    val value = hLine.substring(colon + 1).trim()
                    partHeaders[key] = value
                }
            }

            val disposition = partHeaders["content-disposition"] ?: ""
            val fieldName = extractParam(disposition, "name")
            val rawFileName = extractParam(disposition, "filename")

            val isLastPart: Boolean
            if (rawFileName.isNullOrEmpty()) {
                val out = ByteArrayOutputStream(256)
                isLastPart = streamPartBody(out, enforceLimit = false)
                val fieldValue = out.toString(StandardCharsets.UTF_8.name()).trim()
                if (!enforceRootOnUpload && fieldName == "destinationDir" && fieldValue.isNotBlank()) {
                    destinationDir = fieldValue
                }
            } else {
                val safeName = fileManager.sanitizeFileName(rawFileName)
                val targetDirFile = fileManager.resolveFile(if (enforceRootOnUpload) "/" else destinationDir)
                targetDirFile.mkdirs()
                val targetFile = fileManager.getUniqueFile(targetDirFile, safeName)

                try {
                    BufferedOutputStream(FileOutputStream(targetFile), BUFFER_SIZE).use { bos ->
                        isLastPart = streamPartBody(bos, enforceLimit = maxFileSizeBytes > 0L)
                        bos.flush()
                    }
                    fileManager.scanMedia(targetFile)
                    uploadedFiles.add(fileManager.getRelativePath(targetFile))
                } catch (e: UploadSizeLimitExceededException) {
                    try { targetFile.delete() } catch (_: Exception) {}
                    throw e
                }
            }

            if (isLastPart) break
        }

        return uploadedFiles
    }

    private fun ensureBuffered(minBytes: Int): Boolean {
        if (bufLen - bufPos >= minBytes) return true
        if (eofReached) return bufLen - bufPos > 0

        val remaining = bufLen - bufPos
        if (remaining > 0 && bufPos > 0) {
            System.arraycopy(buffer, bufPos, buffer, 0, remaining)
        }
        bufPos = 0
        bufLen = remaining

        while (bufLen < minBytes && bufLen < buffer.size) {
            val read = input.read(buffer, bufLen, buffer.size - bufLen)
            if (read == -1) {
                eofReached = true
                break
            }
            bufLen += read
        }
        return bufLen > 0
    }

    private fun readByte(): Int {
        if (bufPos >= bufLen) {
            if (!ensureBuffered(1)) return -1
        }
        return buffer[bufPos++].toInt() and 0xFF
    }

    private fun readLine(): String? {
        val sb = StringBuilder(128)
        while (true) {
            val c = readByte()
            if (c == -1) return if (sb.isEmpty()) null else sb.toString()
            if (c == '\n'.code) {
                return sb.toString()
            } else if (c != '\r'.code) {
                sb.append(c.toChar())
            }
        }
    }

    /**
     * Streams part bytes in 64 KB chunks to [out] until "\r\n--boundary" is found.
     * Returns true if the boundary ends with "--" (terminal boundary).
     */
    private fun streamPartBody(out: OutputStream, enforceLimit: Boolean): Boolean {
        val delimiter = ("\r\n--$boundary").toByteArray(StandardCharsets.ISO_8859_1)
        val delimLen = delimiter.size
        var bytesWritten = 0L

        while (true) {
            if (!ensureBuffered(delimLen + 4)) {
                // EOF reached before finding boundary; flush remaining bytes
                val avail = bufLen - bufPos
                if (avail > 0) {
                    writeWithLimit(out, buffer, bufPos, avail, enforceLimit, bytesWritten)
                    bufPos = bufLen
                }
                return true
            }

            val avail = bufLen - bufPos
            val matchIdx = indexOf(buffer, bufPos, bufLen, delimiter)
            if (matchIdx >= 0) {
                val toWrite = matchIdx - bufPos
                if (toWrite > 0) {
                    bytesWritten = writeWithLimit(out, buffer, bufPos, toWrite, enforceLimit, bytesWritten)
                }
                bufPos = matchIdx + delimLen

                // Check whether boundary is terminal ("--") or followed by CRLF/LF
                val next1 = readByte()
                val next2 = readByte()
                return if (next1 == '-'.code && next2 == '-'.code) {
                    readLine() // consume trailing CRLF
                    true
                } else if (next1 == '\r'.code && next2 == '\n'.code) {
                    false
                } else if (next1 == '\n'.code) {
                    false
                } else {
                    readLine()
                    false
                }
            } else {
                // Keep (delimLen - 1) trailing bytes in case delimiter spans buffer boundary
                val safeCount = avail - (delimLen - 1)
                if (safeCount > 0) {
                    bytesWritten = writeWithLimit(out, buffer, bufPos, safeCount, enforceLimit, bytesWritten)
                    bufPos += safeCount
                } else if (eofReached) {
                    if (avail > 0) {
                        writeWithLimit(out, buffer, bufPos, avail, enforceLimit, bytesWritten)
                        bufPos = bufLen
                    }
                    return true
                }
            }
        }
    }

    private fun writeWithLimit(
        out: OutputStream,
        src: ByteArray,
        offset: Int,
        length: Int,
        enforceLimit: Boolean,
        currentTotal: Long
    ): Long {
        val newTotal = currentTotal + length
        if (enforceLimit && maxFileSizeBytes > 0L && newTotal > maxFileSizeBytes) {
            throw UploadSizeLimitExceededException(maxFileSizeBytes)
        }
        out.write(src, offset, length)
        if (enforceLimit || length > 0) {
            onBytesReceived?.invoke(length.toLong())
        }
        return newTotal
    }

    private fun indexOf(haystack: ByteArray, from: Int, to: Int, needle: ByteArray): Int {
        val needleLen = needle.size
        val maxStart = to - needleLen
        val first = needle[0]
        var i = from
        while (i <= maxStart) {
            if (haystack[i] == first) {
                var j = 1
                while (j < needleLen && haystack[i + j] == needle[j]) {
                    j++
                }
                if (j == needleLen) return i
            }
            i++
        }
        return -1
    }

    private fun extractParam(header: String, param: String): String? {
        val search = "$param=\""
        val start = header.indexOf(search)
        if (start >= 0) {
            val end = header.indexOf("\"", start + search.length)
            if (end >= 0) {
                return header.substring(start + search.length, end)
            }
        }
        val unquoted = "$param="
        val uStart = header.indexOf(unquoted)
        if (uStart >= 0) {
            val semi = header.indexOf(';', uStart + unquoted.length)
            return if (semi > 0) header.substring(uStart + unquoted.length, semi).trim()
            else header.substring(uStart + unquoted.length).trim()
        }
        return null
    }

    companion object {
        private const val BUFFER_SIZE = 65536
    }
}
