package ru.housing.requests

import android.app.Application
import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException

sealed interface Screen {
    data object Loading : Screen
    data object Home : Screen
    data class Login(val error: Int? = null) : Screen
    data class Cabinet(val login: String, val requests: List<RequestSummary>) : Screen
    data class Detail(
        val login: String,
        val request: RequestDetail,
        val notice: Int? = null,
        val error: String? = null,
    ) : Screen
    data class DraftForm(
        val login: String,
        val draftId: Int? = null,
        val textRevision: Int = 0,
        val house: House? = null,
        val houseChanged: Boolean = false,
        val location: String = "",
        val description: String = "",
        val error: Int? = null,
        val locationError: String? = null,
        val descriptionError: String? = null,
        val conflict: Boolean = false,
    ) : Screen
    data class Failure(val message: Int, val requestId: Int?) : Screen
}

class AccountViewModel(app: Application) : AndroidViewModel(app) {
    private val storage = app.getSharedPreferences("auth", Context.MODE_PRIVATE)
    private var cookie = storage.getString("session", null)
        set(value) {
            field = value
            storage.edit { putString("session", value) }
        }
    private var session: Session? = null
    private var expiration: Job? = null
    private var busy = false

    var loadingMessage by mutableIntStateOf(R.string.checking)
        private set
    var screen by mutableStateOf<Screen>(Screen.Loading)
        private set
    val signedIn get() = cookie != null

    fun resume() {
        if (busy) return
        if (signedIn) {
            val current = screen
            if (current is Screen.DraftForm) {
                runRequest(form = current) {
                    val saved = cookie ?: throw ApiError(R.string.expired)
                    val checked = withContext(Dispatchers.IO) { ResidentApi.session(saved) }
                    if (cookie == saved) showSession(checked, form = current)
                }
                return
            }
            val id = when (current) {
                is Screen.Detail -> current.request.summary.id
                is Screen.Failure -> current.requestId
                else -> null
            }
            openCabinet(id)
        } else if (screen == Screen.Loading) checkConnection()
    }

    fun checkConnection() = runRequest {
        withContext(Dispatchers.IO) { ResidentApi.checkConnection() }
        screen = Screen.Home
    }

    fun openCabinet(requestId: Int? = null) = runRequest(requestId) {
        val saved = cookie ?: session?.cookie
        val current = withContext(Dispatchers.IO) { ResidentApi.session(saved) }
        showSession(current, requestId)
    }

    fun showRequests(requestId: Int? = null) = runRequest(requestId) {
        val current = session ?: throw ApiError(R.string.expired)
        loadRequests(current, requestId)
    }

    fun openCreateDraft() {
        val login = session?.login ?: return
        screen = Screen.DraftForm(login = login)
    }

    fun openEditDraft(detail: RequestDetail) {
        val login = session?.login ?: return
        if (detail.summary.status != RequestStatus.Draft) return
        screen = Screen.DraftForm(
            login = login,
            draftId = detail.summary.id,
            textRevision = detail.textRevision,
            house = detail.house,
            location = detail.location,
            description = detail.description,
        )
    }

    fun cancelDraftForm(draftId: Int?) {
        showRequests(draftId)
    }

    fun changeDraft(form: Screen.DraftForm) {
        if (!busy) screen = form.copy(error = null)
    }

    fun saveDraft(form: Screen.DraftForm) = runRequest(form = form) {
        val current = session ?: throw ApiError(R.string.expired)
        val saved = withContext(Dispatchers.IO) { ResidentApi.saveDraft(current, form) }
        if (session === current) screen = Screen.Detail(form.login, saved)
    }

    suspend fun houses() = mapRequest { ResidentApi.houses(it) }

    suspend fun nearest(lat: Double, lon: Double) = mapRequest { ResidentApi.nearest(it, lat, lon) }

    private suspend fun <T> mapRequest(load: (Session) -> T): T {
        val current = session ?: throw ApiError(R.string.expired)
        try {
            return withContext(Dispatchers.IO) { load(current) }
        } catch (error: ApiError) {
            if (session === current && error.messageId in listOf(R.string.expired, R.string.wrong_role)) {
                clearSession()
                screen = Screen.Login(error.messageId)
            }
            throw error
        }
    }

    fun check() = changeDetail(R.string.checking_ai, change = ResidentApi::check)

    fun submit(manual: Boolean) = changeDetail { current, id ->
        ResidentApi.submit(current, id, manual)
    }

    fun deleteFile(file: Attachment) = changeDetail { current, id ->
        ResidentApi.deleteFile(current, id, file)
    }

    fun deleteDraft() {
        val detail = screen as? Screen.Detail ?: return
        runRequest(detail.request.summary.id) {
            val current = session ?: throw ApiError(R.string.expired)
            withContext(Dispatchers.IO) { ResidentApi.deleteDraft(current, detail.request.summary.id) }
            if (session === current) loadRequests(current, null)
        }
    }

    fun transfer(uri: Uri, download: Attachment? = null) {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) return
        val detail = screen as? Screen.Detail ?: return
        val files = FileTransfer(getApplication<Application>().contentResolver, uri)
        val notice = if (download != null) R.string.file_saved else null
        changeDetail(R.string.transferring, notice) { current, id ->
            try {
                if (download == null) {
                    ResidentApi.upload(current, id, files)
                } else {
                    ResidentApi.download(current, id, download, files)
                    detail.request
                }
            } catch (error: ApiError) {
                throw error
            } catch (_: SecurityException) {
                throw ApiError(R.string.file_error)
            } catch (_: IOException) {
                throw ApiError(R.string.file_error)
            }
        }
    }

    private fun changeDetail(
        progress: Int = R.string.saving,
        notice: Int? = null,
        change: (Session, Int) -> RequestDetail,
    ) {
        val detail = screen as? Screen.Detail ?: return
        val id = detail.request.summary.id
        runRequest(id, progress = progress) {
            val current = session ?: throw ApiError(R.string.expired)
            val updated = withContext(Dispatchers.IO) { change(current, id) }
            if (session === current) {
                screen = Screen.Detail(detail.login, updated, notice)
            }
        }
    }

    fun openLatest(form: Screen.DraftForm) = runRequest(form = form) {
        val current = session ?: throw ApiError(R.string.expired)
        loadRequests(current, form.draftId)
    }

    private suspend fun loadRequests(current: Session, requestId: Int?) {
        val login = current.login ?: throw ApiError(R.string.expired)
        val result = withContext(Dispatchers.IO) {
            if (requestId == null) {
                Screen.Cabinet(login, ResidentApi.requests(current.cookie))
            } else {
                Screen.Detail(login, ResidentApi.detail(current.cookie, requestId))
            }
        }
        if (session === current) screen = result
    }

    fun login(login: String, password: String) = runRequest {
        val account = withContext(Dispatchers.IO) {
            val guest = session ?: ResidentApi.session(null)
            ResidentApi.login(guest, login, password)
        }
        showSession(account)
    }

    fun logout() {
        if (busy) return
        val saved = cookie ?: return
        val current = session
        clearSession()
        runRequest {
            try {
                withContext(Dispatchers.IO) {
                    val account = current ?: ResidentApi.session(saved)
                    if (account.login != null) ResidentApi.logout(account)
                }
                screen = Screen.Login()
            } catch (_: IOException) {
                screen = Screen.Login(R.string.local_logout)
            } catch (_: JSONException) {
                screen = Screen.Login(R.string.local_logout)
            }
        }
    }

    private fun clearSession() {
        expiration?.cancel()
        session = null
        cookie = null
    }

    private suspend fun showSession(
        current: Session, requestId: Int? = null, form: Screen.DraftForm? = null,
    ) {
        expiration?.cancel()
        session = current
        if (current.login == null) {
            val expired = signedIn
            cookie = null
            screen = Screen.Login(if (expired) R.string.expired else null)
            return
        }
        cookie = current.cookie
        expiration = viewModelScope.launch {
            delay(current.seconds * 1000)
            clearSession()
            screen = Screen.Login(R.string.expired)
        }
        if (form != null && form.login == current.login) screen = form
        else loadRequests(current, requestId)
    }

    private fun runRequest(
        requestId: Int? = null,
        form: Screen.DraftForm? = null,
        progress: Int = R.string.checking,
        block: suspend () -> Unit,
    ) {
        if (busy) return
        busy = true
        val previous = screen
        loadingMessage = progress
        screen = Screen.Loading
        fun fail(error: ApiError) {
            // Таймер мог завершить сессию, пока сервер готовил ответ.
            if ((form != null || previous is Screen.Detail) && !signedIn) return
            if (previous is Screen.Detail &&
                error.messageId in listOf(R.string.file_error, R.string.file_large)
            ) {
                val message = error.reason ?: getApplication<Application>().getString(error.messageId)
                screen = previous.copy(error = message, notice = null)
                return
            }
            screen = form?.copy(
                error = error.messageId,
                locationError = error.locationError,
                descriptionError = error.descriptionError,
                conflict = form.conflict || error.messageId == R.string.draft_conflict,
            ) ?: Screen.Failure(error.messageId, requestId)
        }
        viewModelScope.launch {
            try {
                block()
            } catch (error: ApiError) {
                when (error.messageId) {
                    R.string.invalid_credentials -> screen = Screen.Login(error.messageId)
                    R.string.expired, R.string.wrong_role -> {
                        clearSession()
                        screen = Screen.Login(error.messageId)
                    }
                    else -> fail(error)
                }
            } catch (_: IOException) {
                fail(ApiError(R.string.offline))
            } catch (_: JSONException) {
                fail(ApiError(R.string.unexpected))
            } finally {
                busy = false
            }
        }
    }
}
