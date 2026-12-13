package ru.housing.requests

import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale
import org.json.JSONObject

enum class RequestStatus(val label: Int) {
    Draft(R.string.draft), New(R.string.new_request),
    InProgress(R.string.request_in_progress), Closed(R.string.closed)
}

data class RequestSummary(val id: Int, val status: RequestStatus, val location: String)

data class HistoryEvent(
    val date: String,
    val actor: String,
    val previous: RequestStatus?,
    val status: RequestStatus,
    val comment: String?,
)

data class Attachment(val id: Int, val name: String, val type: String)

data class House(
    val id: String,
    val address: String,
    val latitude: Double,
    val longitude: Double,
    val token: String? = null,
)

fun JSONObject.house() = House(
    getString("id"), getString("address"), getDouble("latitude"), getDouble("longitude"),
    optional("token"),
)

enum class Review { Unchecked, NeedsDetails, Ready, Unavailable }

data class RequestDetail(
    val summary: RequestSummary,
    val location: String,
    val house: House?,
    val review: Review,
    val questions: List<String>,
    val textRevision: Int,
    val description: String,
    val created: String,
    val executor: String?,
    val attachments: List<Attachment>,
    val closingComment: String?,
    val history: List<HistoryEvent>,
)

private val dateFormat = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm 'UTC'", Locale.ROOT)
    .withZone(ZoneOffset.UTC)

private fun JSONObject.createdDate(): String = try {
    dateFormat.format(Instant.parse(getString("created_at")))
} catch (_: DateTimeParseException) {
    throw ApiError(R.string.unexpected)
}

private fun JSONObject.status(key: String) = when (getString(key)) {
    "draft" -> RequestStatus.Draft
    "new" -> RequestStatus.New
    "in_progress" -> RequestStatus.InProgress
    "closed" -> RequestStatus.Closed
    else -> throw ApiError(R.string.unexpected)
}

private fun JSONObject.optional(key: String) = if (isNull(key)) null else getString(key)

private fun JSONObject.summary() = RequestSummary(
    getInt("id"), status("status"), getString("display_location"),
)

fun JSONObject.requestList(): List<RequestSummary> {
    val items = getJSONArray("requests")
    return List(items.length()) { items.getJSONObject(it).summary() }
}

fun JSONObject.requestDetail(): RequestDetail {
    val questions = getJSONArray("ai_questions")
    val files = getJSONArray("attachments")
    val events = getJSONArray("history")
    val executor = optJSONObject("executor")?.let {
        listOfNotNull(it.getString("name"), it.optional("specialization")?.ifBlank { null })
            .joinToString(" · ")
    }
    return RequestDetail(
        summary = summary(),
        location = getString("location"),
        house = optional("map_address")?.let {
            House(getString("map_address_id"), it, getDouble("latitude"), getDouble("longitude"))
        },
        review = when (optional("ai_check_status")) {
            null -> Review.Unchecked
            "needs_details" -> Review.NeedsDetails
            "ready" -> Review.Ready
            "unavailable" -> Review.Unavailable
            else -> throw ApiError(R.string.unexpected)
        },
        questions = List(questions.length()) { questions.getString(it) },
        textRevision = getInt("text_revision"),
        description = getString("description"),
        created = createdDate(),
        executor = executor,
        attachments = List(files.length()) { index ->
            val file = files.getJSONObject(index)
            Attachment(file.getInt("id"), file.getString("filename"), file.getString("media_type"))
        },
        closingComment = optional("closing_comment"),
        history = List(events.length()) { index ->
            val event = events.getJSONObject(index)
            HistoryEvent(
                date = event.createdDate(),
                actor = event.getString("actor"),
                previous = if (event.isNull("previous_status")) null else event.status("previous_status"),
                status = event.status("new_status"),
                comment = event.optional("comment"),
            )
        },
    )
}
