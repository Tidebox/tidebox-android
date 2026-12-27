package dev.tidebox.app.core

import android.content.Context
import dev.tidebox.app.R
import dev.tidebox.app.data.api.ApiErrorBody
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import retrofit2.Response
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** An error answer of the server: HTTP status + the stable machine `code`. */
class ApiException(
    val status: Int,
    val code: String,
    override val message: String,
    /** The whole JSON error body (for `existing`, `conflicts`, `offset`, ...). */
    val body: JsonObject? = null,
    /** `Retry-After` in seconds, when sent. */
    val retryAfter: Long? = null,
) : Exception("$status $code: $message") {

    /** 5xx, 429, the temporary 503 codes and a disabled account: try again later. */
    val isTransient: Boolean get() = status >= 500 || status == 429 || status == 423 || status == 408 || isAccountDisabled

    /** An admin disabled the account: temporary, keep everything and wait. */
    val isAccountDisabled: Boolean get() = status == 403 && code == "account_disabled"

    fun longField(name: String): Long? = body?.get(name)?.let { runCatching { it.jsonPrimitive.longOrNull }.getOrNull() }

    /** A server older than the rev 2 endpoint answers 404 not_found on the whole path. */
    val isEndpointMissing: Boolean get() = status == 404 && code == "not_found"
}

/** Unwrap a Retrofit [Response] or throw [ApiException]. */
suspend fun <T> apiCall(block: suspend () -> Response<T>): T {
    val response = block()
    if (response.isSuccessful) {
        @Suppress("UNCHECKED_CAST")
        return (response.body() ?: Unit) as T
    }
    throw response.toApiException()
}

/** Like [apiCall] for endpoints whose success answer may have no body. */
suspend fun apiCallUnit(block: suspend () -> Response<*>) {
    val response = block()
    if (!response.isSuccessful) throw response.toApiException()
}

fun Response<*>.toApiException(): ApiException {
    val raw = try {
        errorBody()?.string()
    } catch (_: IOException) {
        null
    }
    return parseApiError(code(), raw, headers()["Retry-After"])
}

fun parseApiError(status: Int, raw: String?, retryAfterHeader: String?): ApiException {
    val obj: JsonObject? = raw?.takeIf { it.isNotBlank() }?.let {
        runCatching { AppJson.parseToJsonElement(it) as? JsonObject }.getOrNull()
    }
    val parsed = obj?.let { runCatching { AppJson.decodeFromJsonElement(ApiErrorBody.serializer(), it) }.getOrNull() }
    val code = parsed?.code ?: when (status) {
        401 -> "unauthenticated"
        404 -> "not_found"
        429 -> "too_many_requests"
        else -> "http_$status"
    }
    return ApiException(
        status = status,
        code = code,
        message = parsed?.message?.ifBlank { null } ?: "HTTP $status",
        body = obj,
        retryAfter = retryAfterHeader?.trim()?.toLongOrNull(),
    )
}

/** True when trying again later may help (network trouble, 5xx, 429, locked). */
fun Throwable.isRetryable(): Boolean = when (this) {
    is ApiException -> isTransient
    is IOException -> true
    else -> false
}

/** A user-facing, translated text for any error of a call. */
fun Throwable.userMessage(context: Context): String {
    if (this is CancellationException) return context.getString(R.string.err_cancelled)
    return when (this) {
        is ApiException -> apiMessage(context, this)
        is NotTideboxServerException -> context.getString(R.string.err_not_tidebox, host)
        is LocalNetworkException -> context.getString(R.string.err_local_network)
        is UnknownHostException -> context.getString(R.string.err_unknown_host)
        is ConnectException -> context.getString(R.string.err_connect)
        is SocketTimeoutException -> context.getString(R.string.err_timeout)
        is SSLException -> context.getString(R.string.err_ssl)
        is IOException -> context.getString(R.string.err_network)
        else -> context.getString(R.string.err_generic, this.message ?: this.javaClass.simpleName)
    }
}

private fun apiMessage(context: Context, e: ApiException): String {
    val res = when (e.code) {
        "unauthenticated" -> R.string.err_unauthenticated
        "device_revoked" -> R.string.err_device_revoked
        "not_found" -> R.string.err_not_found
        "method_not_allowed" -> R.string.err_not_found
        "login_request_other_account" -> R.string.err_login_request_other_account
        "login_request_not_found" -> R.string.err_login_request_not_found
        "quick_login_disabled" -> R.string.err_quick_login_disabled
        "device_limit" -> R.string.err_device_limit
        "app_password_limit" -> R.string.err_app_password_limit
        "pairing_conflict" -> R.string.err_pairing_conflict
        "login_request_approved" -> R.string.err_login_request_approved
        "login_request_denied" -> R.string.err_login_request_denied
        "login_request_consumed" -> R.string.err_login_request_consumed
        "login_request_expired" -> R.string.err_login_request_expired
        "validation_failed" -> R.string.err_validation_failed
        "invalid_pairing_code" -> R.string.err_invalid_pairing_code
        "match_number_required" -> R.string.err_match_number_required
        "match_number_mismatch" -> R.string.err_match_number_mismatch
        "too_many_requests" -> R.string.err_too_many_requests
        "invalid_cursor" -> R.string.err_invalid_cursor
        "invalid_signature" -> R.string.err_invalid_signature
        "trashed" -> R.string.err_trashed
        "not_in_trash" -> R.string.err_not_in_trash
        "name_conflict", "conflict" -> R.string.err_name_conflict
        "type_conflict" -> R.string.err_type_conflict
        "path_blocked", "path_conflict" -> R.string.err_path_conflict
        "offset_mismatch", "offset_required", "length_required", "chunk_too_large",
        "unsupported_media_type", "beyond_size", "not_fully_received" -> R.string.err_upload_protocol
        "parent_missing" -> R.string.err_parent_missing
        "blob_missing" -> R.string.err_blob_missing
        "cursor_expired" -> R.string.err_cursor_expired
        "upload_lost" -> R.string.err_upload_lost
        "precondition_failed" -> R.string.err_precondition_failed
        "too_large" -> R.string.err_too_large
        "invalid_name" -> R.string.err_invalid_name
        "invalid_path" -> R.string.err_invalid_path
        "parent_invalid" -> R.string.err_parent_invalid
        "source_invalid" -> R.string.err_source_invalid
        "cycle" -> R.string.err_cycle
        "quota_exceeded" -> R.string.err_quota_exceeded
        "checksum_mismatch" -> R.string.err_checksum_mismatch
        "upload_folder_only" -> R.string.err_upload_folder_only
        "invalid_ids", "invalid_cover", "nothing" -> R.string.err_validation_failed
        "locked" -> R.string.err_locked
        "people_off" -> R.string.err_people_off
        "group_changed" -> R.string.err_group_changed
        "too_many_uploads" -> R.string.err_too_many_uploads
        "write_failed", "copy_failed" -> R.string.err_write_failed
        "server_error" -> R.string.err_server_error
        "store_busy" -> R.string.err_store_busy
        "storage_unavailable" -> R.string.err_storage_unavailable
        "disk_full" -> R.string.err_disk_full
        "account_disabled" -> R.string.account_disabled_text
        "permission_denied" -> R.string.err_permission_denied
        "shared_reserve_full" -> R.string.err_shared_reserve_full
        else -> null
    }
    if (res != null) {
        if (e.code == "invalid_name" || e.code == "invalid_path") {
            val reason = e.body?.get("reason")?.let { runCatching { it.jsonPrimitive.content }.getOrNull() }
            val reasonText = when (reason) {
                "empty" -> context.getString(R.string.err_name_empty)
                "reserved" -> context.getString(R.string.err_name_reserved)
                "separator" -> context.getString(R.string.err_name_separator)
                "control" -> context.getString(R.string.err_name_control)
                "too_long" -> context.getString(R.string.err_name_too_long)
                "too_deep" -> context.getString(R.string.err_name_too_deep)
                "encoding" -> context.getString(R.string.err_name_encoding)
                else -> null
            }
            if (reasonText != null) return context.getString(res) + " " + reasonText
        }
        if (e.code == "validation_failed") {
            val first = e.body?.get("errors")?.let { it as? JsonObject }?.values?.firstOrNull()
                ?.let { runCatching { (it as kotlinx.serialization.json.JsonArray).first().jsonPrimitive.content }.getOrNull() }
            if (first != null) return context.getString(res) + " (" + first + ")"
        }
        return context.getString(res)
    }
    // Unknown code: by HTTP status (4xx: show the server's message).
    return when {
        e.status >= 500 -> context.getString(R.string.err_server, e.status)
        e.message.isNotBlank() && !e.message.startsWith("HTTP ") -> e.message
        else -> context.getString(R.string.err_http, e.status)
    }
}
