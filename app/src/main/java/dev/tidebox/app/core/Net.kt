package dev.tidebox.app.core

import android.content.Context
import android.os.Build
import dev.tidebox.app.BuildConfig
import dev.tidebox.app.data.api.TideboxApi
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Response
import retrofit2.Invocation
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.Streaming
import java.io.IOException
import java.util.concurrent.TimeUnit

val AppJson: Json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
    isLenient = true
    encodeDefaults = true
}

class NotPairedException : IllegalStateException("Not paired with a Tidebox server")

/**
 * The address answered with a web page where the Tidebox API was expected:
 * a sign-in wall in front of the server (Cloudflare Access, a proxy login, a
 * captive portal) or a site that is not Tidebox. [host] is where the page came
 * from, after redirects.
 */
class NotTideboxServerException(val host: String) : IOException("Web page from $host instead of the Tidebox API")

/**
 * Stops HTML answers before the JSON converter sees them. The API never
 * redirects and never answers HTML, so an HTML page is a wall in front of
 * the server when the call was redirected, or when it went to a JSON
 * endpoint (downloads are marked [Streaming] and may be HTML files).
 */
class HtmlAnswerGuard : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        val type = response.body.contentType()
        val isHtml = type != null && type.type == "text" && type.subtype == "html"
        if (!isHtml) return response
        val redirected = response.priorResponse != null
        val streaming = request.tag(Invocation::class.java)?.method()?.isAnnotationPresent(Streaming::class.java) == true
        if (!redirected && streaming) return response
        val host = response.request.url.host
        response.close()
        throw NotTideboxServerException(host)
    }
}

/**
 * Adds `Authorization: Bearer <device token>` to requests for the paired server
 * only (never to other hosts, e.g. public share URLs), and notices a revoked
 * device (401) and a disabled account (403 `account_disabled`, temporary: the
 * device is not treated as removed and nothing is wiped).
 */
class AuthInterceptor(private val sessions: SessionManager) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val session = sessions.current
        val original = chain.request()
        val url = original.url.toString()
        val builder = original.newBuilder().header("User-Agent", USER_AGENT)
        // Place names of the photo endpoints follow the language of the phone (it/en).
        if (original.header("Accept-Language") == null) {
            builder.header("Accept-Language", if (java.util.Locale.getDefault().language == "it") "it" else "en")
        }
        val sendsToken = session != null && original.header("Authorization") == null && session.isOwnUrl(url) &&
            !url.contains("/api/v1/signed/") && original.header(NO_AUTH) == null
        if (sendsToken) builder.header("Authorization", "Bearer ${session.token}")
        builder.removeHeader(NO_AUTH)
        val response = chain.proceed(builder.build())
        if (sendsToken && response.code == 401) {
            val code = runCatching { response.peekBody(4096).string() }.getOrNull()
            if (code != null && (code.contains("\"device_revoked\"") || code.contains("\"unauthenticated\""))) {
                sessions.markRevoked()
            }
        }
        if (sendsToken && response.code == 403) {
            val code = runCatching { response.peekBody(4096).string() }.getOrNull()
            if (code != null && code.contains("\"account_disabled\"")) sessions.setAccountDisabled(true)
        } else if (sendsToken && response.isSuccessful && !url.contains("/api/v1/capabilities")) {
            // Any authenticated answer: the account works (again). Capabilities
            // answers without looking at the token, so it proves nothing.
            sessions.setAccountDisabled(false)
        }
        return response
    }

    companion object {
        /** Marker header: do not add the token (pairing, capabilities). */
        const val NO_AUTH = "X-Tidebox-No-Auth"
        val USER_AGENT = "Tidebox-Android/${BuildConfig.VERSION_NAME} (Android ${Build.VERSION.RELEASE}; ${Build.MODEL})"
    }
}

/** Builds the shared OkHttp client and Retrofit services per base URL. */
class ApiProvider(context: Context, private val sessions: SessionManager) {
    val okHttp: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .addInterceptor(LocalNetworkGuard(context))
        .addInterceptor(HtmlAnswerGuard())
        .addInterceptor(AuthInterceptor(sessions))
        .build()

    private var cached: Pair<String, TideboxApi>? = null

    /** The API of the paired server. */
    fun api(): TideboxApi {
        val base = sessions.current?.baseUrl ?: throw NotPairedException()
        return apiFor(base)
    }

    /** The API of any server (used before pairing). */
    @Synchronized
    fun apiFor(baseUrl: String): TideboxApi {
        val key = baseUrl.trimEnd('/') + "/"
        cached?.let { if (it.first == key) return it.second }
        val api = Retrofit.Builder()
            .baseUrl(key)
            .client(okHttp)
            .addConverterFactory(AppJson.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(TideboxApi::class.java)
        cached = key to api
        return api
    }
}
