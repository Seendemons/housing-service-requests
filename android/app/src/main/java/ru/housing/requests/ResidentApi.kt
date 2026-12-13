package ru.housing.requests

import java.io.IOException
import java.net.HttpCookie
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject

class Session(val cookie: String, val csrf: String, val login: String?, val seconds: Long)

class ApiError(
    val messageId: Int,
    val locationError: String? = null,
    val descriptionError: String? = null,
    val reason: String? = null,
) : IOException()

object ResidentApi {
    const val HOST = "http://localhost:8000"
    private const val SERVER = "$HOST/api"
    private const val REQUESTS = "resident/requests"
    private val token = Regex("[A-Za-z0-9_-]{43}")

    fun checkConnection() {
        val data = request("health").first
        if (data.optString("service") != "housing-service-requests" ||
            data.optString("status") != "ok"
        ) throw ApiError(R.string.unexpected)
    }

    fun session(cookie: String?): Session {
        val (data, current) = request("session", cookie)
        return readSession(data, current ?: cookie)
    }

    fun login(guest: Session, login: String, password: String): Session {
        val body = JSONObject().put("login", login).put("password", password)
        val (data, cookie) = request("login", guest.cookie, guest.csrf, body)
        val account = readSession(data, cookie)
        if (account.login == null || account.cookie == guest.cookie) {
            throw ApiError(R.string.unexpected)
        }
        return account
    }

    fun logout(account: Session) {
        request("logout", account.cookie, account.csrf)
    }

    fun requests(cookie: String): List<RequestSummary> =
        request(REQUESTS, cookie).first.requestList()

    fun detail(cookie: String, id: Int): RequestDetail {
        return request("$REQUESTS/$id", cookie).first.requestDetail().forId(id)
    }

    fun saveDraft(account: Session, form: Screen.DraftForm): RequestDetail {
        val body = JSONObject().put("location", form.location).put("description", form.description)
        // Если дом не менялся, сервер восстановит его из БД, включая найденные координаты.
        if (form.houseChanged) {
            body.put("map_address_id", form.house?.id.orEmpty())
            body.put("address_token", form.house?.token)
        }
        val id = form.draftId
        if (id == null) {
            return request(REQUESTS, account.cookie, account.csrf, body).first.requestDetail()
        }
        body.put("text_revision", form.textRevision)
        return request("$REQUESTS/$id", account.cookie, account.csrf, body, "PUT")
            .first.requestDetail().forId(id)
    }

    fun houses(account: Session): List<House> {
        val items = request("$REQUESTS/addresses", account.cookie).first.getJSONArray("houses")
        return List(items.length()) { items.getJSONObject(it).house() }
    }

    fun nearest(account: Session, lat: Double, lon: Double): House? {
        val point = JSONObject().put("latitude", lat).put("longitude", lon)
        return request("$REQUESTS/address-lookup", account.cookie, account.csrf, point)
            .first.optJSONObject("house")?.house()
    }

    fun check(account: Session, id: Int) =
        request("$REQUESTS/$id/check-ai", account.cookie, account.csrf).first.requestDetail().forId(id)

    fun submit(account: Session, id: Int, manual: Boolean): RequestDetail {
        val body = JSONObject().put("mode", if (manual) "manual" else "checked")
        return request("$REQUESTS/$id/submit", account.cookie, account.csrf, body)
            .first.requestDetail().forId(id)
    }

    fun deleteDraft(account: Session, id: Int) {
        request("$REQUESTS/$id/delete", account.cookie, account.csrf)
    }

    fun deleteFile(account: Session, id: Int, file: Attachment) =
        request("$REQUESTS/$id/attachments/${file.id}/delete", account.cookie, account.csrf)
            .first.requestDetail().forId(id)

    fun upload(account: Session, id: Int, source: FileTransfer) =
        request("$REQUESTS/$id/attachments", account.cookie, account.csrf, upload = source)
            .first.requestDetail().forId(id)

    fun download(account: Session, id: Int, file: Attachment, target: FileTransfer) {
        request("$REQUESTS/$id/attachments/${file.id}", account.cookie, download = {
            target.download(it, file)
        })
    }

    private fun RequestDetail.forId(id: Int): RequestDetail {
        if (summary.id != id) throw ApiError(R.string.unexpected)
        return this
    }

    private fun readSession(data: JSONObject, cookie: String?): Session {
        val csrf = data.getString("csrf_token")
        if (cookie == null || !token.matches(cookie) || !token.matches(csrf) || !data.has("user")) {
            throw ApiError(R.string.unexpected)
        }
        val user = if (data.isNull("user")) null else data.getJSONObject("user")
        if (user != null && user.getString("role") != "resident") {
            throw ApiError(R.string.wrong_role)
        }
        val seconds = data.getLong("expires_in")
        if (seconds <= 0) throw ApiError(R.string.expired)
        return Session(cookie, csrf, user?.getString("login"), seconds)
    }

    private fun request(
        path: String,
        cookie: String? = null,
        csrf: String? = null,
        body: JSONObject? = null,
        method: String? = null,
        upload: FileTransfer? = null,
        download: ((HttpURLConnection) -> Unit)? = null,
    ): Pair<JSONObject, String?> {
        val connection = URL("$SERVER/$path").openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 3000
            connection.readTimeout = when {
                path.endsWith("/check-ai") -> 60_000
                path.endsWith("/address-lookup") -> 15_000
                upload != null || download != null -> 30_000
                else -> 5_000
            }
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.setRequestProperty("Accept", "application/json")
            if (cookie != null) connection.setRequestProperty("Cookie", "session=$cookie")
            if (csrf != null) {
                connection.requestMethod = method ?: "POST"
                connection.setRequestProperty("X-CSRF-Token", csrf)
            }

            upload?.upload(connection)
            if (body != null) {
                val bytes = body.toString().toByteArray()
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.outputStream.use { it.write(bytes) }
            }
            val status = connection.responseCode
            if (path == "logout" && (status == 204 || status == 401)) {
                return JSONObject() to null
            }
            if (status == 204 && path.endsWith("/delete") && !path.contains("/attachments/")) {
                return JSONObject() to null
            }
            if (status == 401 && path == "login") throw ApiError(R.string.invalid_credentials)
            if (status == 401) throw ApiError(R.string.expired)
            if (status == 409 && method == "PUT") throw ApiError(R.string.draft_conflict)
            if (status == 409) throw ApiError(R.string.submit_conflict)
            if (status == 413) throw ApiError(R.string.file_large)
            if (status == 422 && upload != null) {
                val reason = connection.errorStream?.bufferedReader()?.use {
                    JSONObject(it.readText()).optString("detail")
                }
                throw ApiError(R.string.file_error, reason = reason)
            }
            if (status == 422 && path.startsWith(REQUESTS)) {
                val fields = connection.errorStream?.bufferedReader()?.use {
                    JSONObject(it.readText()).optJSONObject("detail")
                }
                throw ApiError(
                    if (fields?.has("map_address_id") == true) R.string.invalid_house
                    else R.string.validation_failed,
                    fields?.optString("location")?.takeIf { it.isNotBlank() },
                    fields?.optString("description")?.takeIf { it.isNotBlank() },
                )
            }
            if (status == 404 && path.startsWith("resident/requests/")) {
                throw ApiError(R.string.request_missing)
            }
            if (status == 403) {
                if (path.startsWith("resident/")) throw ApiError(R.string.wrong_role)
                val code = connection.errorStream?.bufferedReader()?.use {
                    JSONObject(it.readText()).optJSONObject("detail")?.optString("code")
                }
                if (path == "session" || code == "resident_required") {
                    throw ApiError(R.string.wrong_role)
                }
                throw ApiError(R.string.expired)
            }
            if (status >= 500) throw ApiError(R.string.server_error)
            if (status != 200 || path == "logout") throw ApiError(R.string.unexpected)
            if (download != null) {
                download(connection)
                return JSONObject() to null
            }
            val data = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            val updated = connection.getHeaderField("Set-Cookie")?.let { header ->
                val session = try {
                    HttpCookie.parse(header).singleOrNull()
                } catch (_: IllegalArgumentException) {
                    null
                }
                if (session == null || session.name != "session" || session.secure) {
                    throw ApiError(R.string.unexpected)
                }
                session.value
            }
            return data to updated
        } finally {
            connection.disconnect()
        }
    }
}
