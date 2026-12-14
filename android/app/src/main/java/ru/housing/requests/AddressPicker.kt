package ru.housing.requests

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.io.IOException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONException

@Composable
fun AddressPicker(selected: House?, account: AccountViewModel, choose: (House?) -> Unit) {
    var houses by remember { mutableStateOf<List<House>?>(null) }
    var listOpen by remember { mutableStateOf(false) }
    var mapOpen by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(retry) {
        houses = try {
            account.houses()
        } catch (_: IOException) {
            emptyList()
        } catch (_: JSONException) {
            emptyList()
        }
    }
    Column {
        selected?.let { Text(it.address, style = MaterialTheme.typography.titleMedium) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val available = !houses.isNullOrEmpty()
            OutlinedButton({ listOpen = true }, enabled = available, shape = MaterialTheme.shapes.medium) {
                Text(stringResource(R.string.houses))
            }
            TextButton({ mapOpen = true }, enabled = available) {
                Text(stringResource(R.string.map))
            }
        }
        if (selected != null) {
            TextButton({ choose(null) }) { Text(stringResource(R.string.manual_house)) }
        }
        if (houses?.isEmpty() == true) {
            Text(stringResource(R.string.houses_error))
            TextButton({ retry++ }) { Text(stringResource(R.string.retry)) }
        }
    }
    val options = houses ?: return
    if (listOpen) {
        AlertDialog(
            onDismissRequest = { listOpen = false },
            title = { Text(stringResource(R.string.houses), style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    options.forEachIndexed { index, house ->
                        if (index > 0) HorizontalDivider()
                        TextButton(
                            onClick = {
                                listOpen = false
                                choose(house)
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.medium,
                        ) {
                            Text(
                                house.address,
                                modifier = Modifier.fillMaxWidth(),
                                style = MaterialTheme.typography.bodyLarge.copy(lineBreak = LineBreak.Heading),
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton({ listOpen = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
    if (mapOpen) {
        val markers = if (selected != null && selected !in options) options + selected else options
        HouseMap(markers, markers.indexOf(selected), account, onClose = { mapOpen = false }) {
            mapOpen = false
            if (it != selected) choose(it)
        }
    }
}

@Composable
private fun HouseMap(
    houses: List<House>, selected: Int, account: AccountViewModel,
    onClose: () -> Unit, choose: (House) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var lookup by remember { mutableStateOf<Job?>(null) }
    var candidate by remember { mutableStateOf<House?>(null) }
    var message by remember { mutableIntStateOf(R.string.map_help) }

    fun select(uri: Uri) {
        lookup?.cancel()
        message = R.string.map_help
        when (uri.host) {
            "marker" -> {
                val index = uri.getQueryParameter("index")?.toIntOrNull() ?: return
                candidate = houses.getOrNull(index)
            }
            "point" -> {
                val lat = uri.getQueryParameter("lat")?.toDoubleOrNull() ?: return
                val lon = uri.getQueryParameter("lon")?.toDoubleOrNull() ?: return
                lookup = scope.launch {
                    message = R.string.looking_up
                    try {
                        candidate = account.nearest(lat, lon)
                        message = if (candidate == null) R.string.no_house else R.string.map_help
                    } catch (_: IOException) {
                        message = R.string.lookup_error
                    } catch (_: JSONException) {
                        message = R.string.lookup_error
                    }
                }
            }
        }
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().padding(12.dp)) {
                Text(stringResource(message), Modifier.padding(bottom = 8.dp))
                MapView(Modifier.weight(1f).fillMaxWidth().clip(MaterialTheme.shapes.large), houses, selected, ::select) {
                    message = R.string.map_error
                }
                TextButton(onClose, Modifier.fillMaxWidth()) { Text(stringResource(R.string.cancel)) }
            }
        }
    }
    candidate?.let { house ->
        AlertDialog(
            onDismissRequest = { candidate = null },
            text = { Text(house.address) },
            dismissButton = {
                TextButton({ candidate = null }) { Text(stringResource(R.string.cancel)) }
            },
            confirmButton = {
                Button({ choose(house) }, shape = MaterialTheme.shapes.medium) { Text(stringResource(R.string.choose_house)) }
            },
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun MapView(
    modifier: Modifier, houses: List<House>, selected: Int,
    select: (Uri) -> Unit, onError: () -> Unit,
) {
    // OpenLayers работает только на локальной странице без cookie и доступа к файлам.
    val page = "${ResidentApi.HOST}/static/android-map.html"
    AndroidView(
        modifier = modifier,
        factory = { context ->
            WebView(context).apply {
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.javaScriptEnabled = true
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        if (request.isForMainFrame && request.url.scheme == "housing") select(request.url)
                        return true
                    }

                    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                        if (request.isForMainFrame) onError()
                    }

                    override fun onPageFinished(view: WebView, url: String) {
                        if (url != page) return
                        val markers = JSONArray()
                        houses.forEach {
                            markers.put(JSONArray(listOf(it.longitude, it.latitude, it.address)))
                        }
                        view.evaluateJavascript("showHouses($markers, $selected); true") {
                            if (it != "true") onError()
                        }
                    }
                }
                loadUrl(page)
            }
        },
        onReset = null,
        onRelease = { it.destroy() },
    )
}
