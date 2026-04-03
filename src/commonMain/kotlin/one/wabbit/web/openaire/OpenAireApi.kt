package one.wabbit.web.openaire

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.expectSuccess
import io.ktor.client.plugins.pluginOrNull
import io.ktor.client.request.accept
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.Parameters
import io.ktor.http.formUrlEncode
import io.ktor.http.isSuccess
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import one.wabbit.web.common.Etiquette
import one.wabbit.web.common.RetryAction
import one.wabbit.web.common.RetryPolicy
import one.wabbit.web.common.Schedule
import one.wabbit.web.common.Timeouts
import one.wabbit.web.common.applyEtiquette
import one.wabbit.web.common.applyTimeouts
import one.wabbit.web.common.runWithRetry
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

@Serializable
data class OpenAireGraphSearchResponse<T>(
    val header: OpenAireGraphSearchHeader = OpenAireGraphSearchHeader(),
    val results: List<T> = emptyList(),
)

@Serializable
data class OpenAireGraphSearchHeader(
    val numFound: Int = 0,
    val maxScore: Double? = null,
    val queryTime: Int? = null,
    val page: Int = 1,
    val pageSize: Int = 0,
)

@Serializable
data class OpenAireIdentifier(
    val scheme: String? = null,
    val value: String? = null,
)

@Serializable
data class OpenAireQualifiedIdentifier(
    val id: OpenAireIdentifier? = null,
    val provenance: JsonElement? = null,
)

@Serializable
data class OpenAireCodeLabel(
    val code: String? = null,
    val label: String? = null,
    val scheme: String? = null,
    val openAccessRoute: String? = null,
)

@Serializable
data class OpenAireKeyValue(
    val key: String? = null,
    val value: String? = null,
)

@Serializable
data class OpenAireSubject(
    val subject: OpenAireIdentifier? = null,
    val provenance: JsonElement? = null,
)

@Serializable
data class OpenAireAuthor(
    val fullName: String? = null,
    val name: String? = null,
    val surname: String? = null,
    val rank: Int? = null,
    val pid: OpenAireQualifiedIdentifier? = null,
)

@Serializable
data class OpenAireContainer(
    val name: String? = null,
    val issnPrinted: String? = null,
    val issnOnline: String? = null,
    val issnLinking: String? = null,
    val ep: String? = null,
    val iss: String? = null,
    val sp: String? = null,
    val vol: String? = null,
    val edition: String? = null,
    val conferencePlace: String? = null,
    val conferenceDate: String? = null,
)

@Serializable
data class OpenAireCitationImpact(
    val citationCount: Double? = null,
    val influence: Double? = null,
    val popularity: Double? = null,
    val impulse: Double? = null,
    val citationClass: String? = null,
    val influenceClass: String? = null,
    val impulseClass: String? = null,
    val popularityClass: String? = null,
)

@Serializable
data class OpenAireIndicators(
    val citationImpact: OpenAireCitationImpact? = null,
)

@Serializable
data class OpenAireInstance(
    val pids: List<OpenAireIdentifier> = emptyList(),
    val license: String? = null,
    val accessRight: OpenAireCodeLabel? = null,
    val type: String? = null,
    val urls: List<String> = emptyList(),
    val publicationDate: String? = null,
    val refereed: String? = null,
    val hostedBy: OpenAireKeyValue? = null,
    val collectedFrom: OpenAireKeyValue? = null,
)

@Serializable
data class OpenAireOrganization(
    val legalName: String? = null,
    val acronym: String? = null,
    val id: String? = null,
    val pids: List<OpenAireIdentifier> = emptyList(),
)

@Serializable
data class OpenAireResearchProduct(
    val authors: List<OpenAireAuthor> = emptyList(),
    val bestAccessRight: OpenAireCodeLabel? = null,
    val container: OpenAireContainer? = null,
    val descriptions: List<String> = emptyList(),
    val documentationUrls: List<String> = emptyList(),
    val id: String,
    val indicators: OpenAireIndicators? = null,
    val instances: List<OpenAireInstance> = emptyList(),
    val isGreen: Boolean? = null,
    val isInDiamondJournal: Boolean? = null,
    val language: OpenAireCodeLabel? = null,
    val mainTitle: String? = null,
    val openAccessColor: String? = null,
    val organizations: List<OpenAireOrganization> = emptyList(),
    val originalIds: List<String> = emptyList(),
    val pids: List<OpenAireIdentifier> = emptyList(),
    val publicationDate: String? = null,
    val publiclyFunded: Boolean? = null,
    val publisher: String? = null,
    val sources: List<String> = emptyList(),
    val subjects: List<OpenAireSubject> = emptyList(),
    val subTitle: String? = null,
    val type: String? = null,
)

enum class OpenAireLogicalOperator {
    AND,
    OR,
}

data class OpenAireResearchProductSearchRequest(
    val search: String? = null,
    val mainTitle: String? = null,
    val description: String? = null,
    val authorFullName: String? = null,
    val authorOrcid: String? = null,
    val pid: String? = null,
    val subjects: List<String> = emptyList(),
    val sdg: List<String> = emptyList(),
    val fos: List<String> = emptyList(),
    val type: String? = null,
    val instanceType: String? = null,
    val publisher: String? = null,
    val countryCode: String? = null,
    val fromPublicationDate: String? = null,
    val toPublicationDate: String? = null,
    val sortBy: String? = null,
    val logicalOperator: OpenAireLogicalOperator? = null,
    val page: Int = 1,
    val pageSize: Int = 25,
    val extraParameters: Map<String, String> = emptyMap(),
) {
    init {
        require(
            listOf(
                search,
                mainTitle,
                description,
                authorFullName,
                authorOrcid,
                pid,
                type,
                instanceType,
                publisher,
                countryCode,
                fromPublicationDate,
                toPublicationDate,
                sortBy,
            ).any { !it.isNullOrBlank() } ||
                subjects.isNotEmpty() ||
                sdg.isNotEmpty() ||
                fos.isNotEmpty(),
        ) { "at least one search/filter parameter must be provided" }
        require(subjects.all { it.isNotBlank() }) { "subjects must not be blank" }
        require(sdg.all { it.isNotBlank() }) { "sdg values must not be blank" }
        require(fos.all { it.isNotBlank() }) { "fos values must not be blank" }
        require(page >= 1) { "page must be at least 1" }
        require(pageSize >= 1) { "pageSize must be at least 1" }
        require(extraParameters.keys.all { it.isNotBlank() }) { "extra parameter names must not be blank" }
        require(extraParameters.values.all { it.isNotBlank() }) { "extra parameter values must not be blank" }
    }
}

data class OpenAireLegacyResearchProductsCsvRequest(
    val keywords: String,
    val page: Int = 1,
    val size: Int = 100,
    val extraParameters: Map<String, String> = emptyMap(),
) {
    init {
        require(keywords.isNotBlank()) { "keywords must not be blank" }
        require(page >= 1) { "page must be at least 1" }
        require(size >= 1) { "size must be at least 1" }
        require(extraParameters.keys.all { it.isNotBlank() }) { "extra parameter names must not be blank" }
        require(extraParameters.values.all { it.isNotBlank() }) { "extra parameter values must not be blank" }
    }
}

@Serializable
data class OpenAireAccessTokenResponse(
    @SerialName("access_token") val accessToken: String,
    @SerialName("token_type") val tokenType: String? = null,
    @SerialName("expires_in") val expiresIn: Long? = null,
    @SerialName("refresh_token") val refreshToken: String? = null,
)

sealed class OpenAireApiError(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class InvalidInput(message: String) : OpenAireApiError(message)

    class Http(
        val url: String,
        val status: Int,
        val bodySample: String?,
        cause: Throwable? = null,
    ) : OpenAireApiError(
            buildString {
                append("HTTP ")
                append(status)
                append(" from ")
                append(url)
                if (!bodySample.isNullOrBlank()) {
                    append(", body sample: ")
                    append(bodySample.take(256))
                }
            },
            cause,
        )

    class RateLimit(
        val url: String,
        val retryAfter: String?,
        val bodySample: String?,
        cause: Throwable? = null,
    ) : OpenAireApiError(
            buildString {
                append("Rate limit exceeded for ")
                append(url)
                if (!retryAfter.isNullOrBlank()) {
                    append(" (Retry-After: ")
                    append(retryAfter)
                    append(')')
                }
                if (!bodySample.isNullOrBlank()) {
                    append(", body sample: ")
                    append(bodySample.take(256))
                }
            },
            cause,
        )

    class Network(
        val url: String,
        cause: Throwable,
    ) : OpenAireApiError(
            "Network failure talking to $url: ${cause::class.simpleName}: ${cause.message}",
            cause,
        )

    class Parse(
        val url: String,
        val bodySample: String,
        cause: Throwable,
    ) : OpenAireApiError(
            "Failed to parse OpenAIRE response from $url: ${cause::class.simpleName}: ${cause.message}; body sample: ${bodySample.take(256)}",
            cause,
        )
}

typealias OpenAireRetryPolicy = RetryPolicy<OpenAireApiError>

interface OpenAireApi {
    data class Config(
        val graphBaseUrl: String = "https://api.openaire.eu/graph/v2",
        val legacySearchBaseUrl: String = "https://api.openaire.eu/search",
        val userManagementBaseUrl: String = "https://services.openaire.eu/uoa-user-management/api/users",
        val accessToken: String? = null,
        val etiquette: Etiquette = Etiquette("one.wabbit.web.openaire/0.1"),
        val timeouts: Timeouts = Timeouts(
            request = 30.seconds,
            connect = 30.seconds,
            socket = 30.seconds,
        ),
        val retryPolicy: OpenAireRetryPolicy? = defaultOpenAireRetryPolicy(),
    ) {
        init {
            require(graphBaseUrl.isNotBlank()) { "graphBaseUrl must not be blank" }
            require(legacySearchBaseUrl.isNotBlank()) { "legacySearchBaseUrl must not be blank" }
            require(userManagementBaseUrl.isNotBlank()) { "userManagementBaseUrl must not be blank" }
            require(accessToken == null || accessToken.isNotBlank()) { "accessToken must not be blank" }
        }
    }

    suspend fun searchResearchProductsRaw(request: OpenAireResearchProductSearchRequest): OpenAireGraphSearchResponse<JsonObject>

    suspend fun searchResearchProducts(request: OpenAireResearchProductSearchRequest): OpenAireGraphSearchResponse<OpenAireResearchProduct>

    suspend fun <T> searchResearchProducts(
        request: OpenAireResearchProductSearchRequest,
        documentSerializer: KSerializer<T>,
    ): OpenAireGraphSearchResponse<T>

    suspend fun getResearchProduct(id: String): OpenAireResearchProduct

    suspend fun refreshAccessToken(refreshToken: String): OpenAireAccessTokenResponse

    suspend fun searchLegacyResearchProductsCsv(
        request: OpenAireLegacyResearchProductsCsvRequest,
        accessToken: String? = config.accessToken,
    ): String

    val config: Config

    companion object {
        fun defaultOpenAireRetryPolicy(): OpenAireRetryPolicy {
            val schedule =
                Schedule.retries(
                    maxRetries = 4,
                    baseDelay = 200.milliseconds,
                    maxDelay = 5.seconds,
                    jitterFactor = 0.2,
                )

            return RetryPolicy(schedule) { error, _ ->
                when (error) {
                    is OpenAireApiError.Network,
                    is OpenAireApiError.RateLimit -> RetryAction.Retry()
                    is OpenAireApiError.Http -> {
                        if (error.status in 500..599) RetryAction.Retry() else RetryAction.Stop
                    }
                    is OpenAireApiError.InvalidInput,
                    is OpenAireApiError.Parse -> RetryAction.Stop
                }
            }
        }
    }
}

class KtorOpenAireApi(
    private val httpClient: HttpClient,
    override val config: OpenAireApi.Config = OpenAireApi.Config(),
) : OpenAireApi {
    init {
        requireNotNull(httpClient.pluginOrNull(HttpTimeout)) {
            "HttpClient must install HttpTimeout"
        }
    }

    private val json =
        Json {
            ignoreUnknownKeys = true
            isLenient = true
            explicitNulls = false
            coerceInputValues = true
        }

    override suspend fun searchResearchProductsRaw(request: OpenAireResearchProductSearchRequest): OpenAireGraphSearchResponse<JsonObject> =
        searchResearchProducts(request, JsonObject.serializer())

    override suspend fun searchResearchProducts(request: OpenAireResearchProductSearchRequest): OpenAireGraphSearchResponse<OpenAireResearchProduct> =
        searchResearchProducts(request, OpenAireResearchProduct.serializer())

    override suspend fun <T> searchResearchProducts(
        request: OpenAireResearchProductSearchRequest,
        documentSerializer: KSerializer<T>,
    ): OpenAireGraphSearchResponse<T> {
        val normalized = request.normalized()
        val url = "${config.graphBaseUrl.normalizedBaseUrl()}/researchProducts"
        val payload =
            executeTextRequest(url) {
                httpClient.get(url) {
                    expectSuccess = false
                    applyEtiquette(config.etiquette)
                    applyTimeouts(config.timeouts)
                    accept(ContentType.Application.Json)
                    config.accessToken?.let { header(HttpHeaders.Authorization, it.asBearerToken()) }
                    normalized.search?.let { parameter("search", it) }
                    normalized.mainTitle?.let { parameter("mainTitle", it) }
                    normalized.description?.let { parameter("description", it) }
                    normalized.authorFullName?.let { parameter("authorFullName", it) }
                    normalized.authorOrcid?.let { parameter("authorOrcid", it) }
                    normalized.pid?.let { parameter("pid", it) }
                    normalized.subjects.forEach { parameter("subjects", it) }
                    normalized.sdg.forEach { parameter("sdg", it) }
                    normalized.fos.forEach { parameter("fos", it) }
                    normalized.type?.let { parameter("type", it) }
                    normalized.instanceType?.let { parameter("instanceType", it) }
                    normalized.publisher?.let { parameter("publisher", it) }
                    normalized.countryCode?.let { parameter("countryCode", it) }
                    normalized.fromPublicationDate?.let { parameter("fromPublicationDate", it) }
                    normalized.toPublicationDate?.let { parameter("toPublicationDate", it) }
                    normalized.sortBy?.let { parameter("sortBy", it) }
                    normalized.logicalOperator?.let { parameter("logicalOperator", it.name) }
                    parameter("page", normalized.page)
                    parameter("pageSize", normalized.pageSize)
                    normalized.extraParameters.forEach { (name, value) -> parameter(name, value) }
                }
            }

        try {
            return json.decodeFromString(OpenAireGraphSearchResponse.serializer(documentSerializer), payload)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw OpenAireApiError.Parse(url, payload.safeBodySample(), e)
        }
    }

    override suspend fun getResearchProduct(id: String): OpenAireResearchProduct {
        val normalizedId = id.trim()
        if (normalizedId.isEmpty()) {
            throw OpenAireApiError.InvalidInput("id must not be blank")
        }

        val url = "${config.graphBaseUrl.normalizedBaseUrl()}/researchProducts/$normalizedId"
        val payload =
            executeTextRequest(url) {
                httpClient.get(url) {
                    expectSuccess = false
                    applyEtiquette(config.etiquette)
                    applyTimeouts(config.timeouts)
                    accept(ContentType.Application.Json)
                    config.accessToken?.let { header(HttpHeaders.Authorization, it.asBearerToken()) }
                }
            }

        try {
            return json.decodeFromString(OpenAireResearchProduct.serializer(), payload)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw OpenAireApiError.Parse(url, payload.safeBodySample(), e)
        }
    }

    override suspend fun refreshAccessToken(refreshToken: String): OpenAireAccessTokenResponse {
        val normalizedRefreshToken = refreshToken.trim()
        if (normalizedRefreshToken.isEmpty()) {
            throw OpenAireApiError.InvalidInput("refreshToken must not be blank")
        }

        val url = "${config.userManagementBaseUrl.normalizedBaseUrl()}/getAccessToken"
        val payload =
            executeTextRequest(url) {
                httpClient.get(url) {
                    expectSuccess = false
                    applyEtiquette(config.etiquette)
                    applyTimeouts(config.timeouts)
                    accept(ContentType.Application.Json)
                    parameter("refreshToken", normalizedRefreshToken)
                }
            }

        try {
            return json.decodeFromString(OpenAireAccessTokenResponse.serializer(), payload)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw OpenAireApiError.Parse(url, payload.safeBodySample(), e)
        }
    }

    override suspend fun searchLegacyResearchProductsCsv(
        request: OpenAireLegacyResearchProductsCsvRequest,
        accessToken: String?,
    ): String {
        val normalized = request.normalized()
        val url = "${config.legacySearchBaseUrl.normalizedBaseUrl()}/researchProducts"
        return executeTextRequest(url) {
            httpClient.get(url) {
                expectSuccess = false
                applyEtiquette(config.etiquette)
                applyTimeouts(config.timeouts)
                accept(ContentType.parse("text/csv"))
                accessToken?.takeIf { it.isNotBlank() }?.let { header(HttpHeaders.Authorization, it.asBearerToken()) }
                parameter("keywords", normalized.keywords)
                parameter("format", "csv")
                parameter("size", normalized.size)
                parameter("page", normalized.page)
                normalized.extraParameters.forEach { (name, value) -> parameter(name, value) }
            }
        }
    }

    private suspend fun executeTextRequest(
        url: String,
        block: suspend () -> HttpResponse,
    ): String {
        val execute =
            suspend {
                val response =
                    try {
                        block()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        throw OpenAireApiError.Network(url, e)
                    }

                val bodyText = response.readBody()
                if (response.status.value == 429) {
                    throw OpenAireApiError.RateLimit(
                        url = url,
                        retryAfter = response.headers[HttpHeaders.RetryAfter],
                        bodySample = bodyText.safeBodySample(),
                    )
                }
                if (!response.status.isSuccess()) {
                    throw OpenAireApiError.Http(
                        url = url,
                        status = response.status.value,
                        bodySample = bodyText.safeBodySample(),
                    )
                }

                bodyText
            }

        val retryPolicy = config.retryPolicy
        return if (retryPolicy != null) runWithRetry(retryPolicy, execute) else execute()
    }
}

private suspend fun HttpResponse.readBody(): String =
    try {
        bodyAsText()
    } catch (_: Throwable) {
        ""
    }

private fun OpenAireResearchProductSearchRequest.normalized(): OpenAireResearchProductSearchRequest {
    extraParameters.keys.firstOrNull { it in OPENAIRE_GRAPH_RESERVED_PARAMETERS }?.let { reserved ->
        throw OpenAireApiError.InvalidInput("extraParameters must not override reserved parameter '$reserved'")
    }

    return copy(
        search = search?.trim()?.takeIf { it.isNotEmpty() },
        mainTitle = mainTitle?.trim()?.takeIf { it.isNotEmpty() },
        description = description?.trim()?.takeIf { it.isNotEmpty() },
        authorFullName = authorFullName?.trim()?.takeIf { it.isNotEmpty() },
        authorOrcid = authorOrcid?.trim()?.takeIf { it.isNotEmpty() },
        pid = pid?.trim()?.takeIf { it.isNotEmpty() },
        subjects = subjects.map { it.trim() },
        sdg = sdg.map { it.trim() },
        fos = fos.map { it.trim() },
        type = type?.trim()?.takeIf { it.isNotEmpty() },
        instanceType = instanceType?.trim()?.takeIf { it.isNotEmpty() },
        publisher = publisher?.trim()?.takeIf { it.isNotEmpty() },
        countryCode = countryCode?.trim()?.takeIf { it.isNotEmpty() },
        fromPublicationDate = fromPublicationDate?.trim()?.takeIf { it.isNotEmpty() },
        toPublicationDate = toPublicationDate?.trim()?.takeIf { it.isNotEmpty() },
        sortBy = sortBy?.trim()?.takeIf { it.isNotEmpty() },
        extraParameters = extraParameters.mapValues { it.value.trim() },
    )
}

private fun OpenAireLegacyResearchProductsCsvRequest.normalized(): OpenAireLegacyResearchProductsCsvRequest {
    extraParameters.keys.firstOrNull { it in OPENAIRE_LEGACY_RESERVED_PARAMETERS }?.let { reserved ->
        throw OpenAireApiError.InvalidInput("extraParameters must not override reserved parameter '$reserved'")
    }

    return copy(
        keywords = keywords.trim(),
        extraParameters = extraParameters.mapValues { it.value.trim() },
    )
}

private fun String.normalizedBaseUrl(): String = trim().trimEnd('/')

private fun String.asBearerToken(): String =
    if (startsWith("Bearer ")) this else "Bearer $this"

private fun String.safeBodySample(maxLen: Int = 512): String = take(maxLen)

private val OPENAIRE_GRAPH_RESERVED_PARAMETERS =
    setOf(
        "search",
        "mainTitle",
        "description",
        "authorFullName",
        "authorOrcid",
        "pid",
        "subjects",
        "sdg",
        "fos",
        "type",
        "instanceType",
        "publisher",
        "countryCode",
        "fromPublicationDate",
        "toPublicationDate",
        "sortBy",
        "logicalOperator",
        "page",
        "pageSize",
    )

private val OPENAIRE_LEGACY_RESERVED_PARAMETERS =
    setOf(
        "keywords",
        "format",
        "size",
        "page",
    )

fun openAireGraphSearchUrl(baseUrl: String, request: OpenAireResearchProductSearchRequest): String {
    val normalized = request.normalized()
    return buildString {
        append(baseUrl.normalizedBaseUrl())
        append("/researchProducts?")
        append(
            Parameters.build {
                normalized.search?.let { append("search", it) }
                normalized.mainTitle?.let { append("mainTitle", it) }
                normalized.description?.let { append("description", it) }
                normalized.authorFullName?.let { append("authorFullName", it) }
                normalized.authorOrcid?.let { append("authorOrcid", it) }
                normalized.pid?.let { append("pid", it) }
                normalized.subjects.forEach { append("subjects", it) }
                normalized.sdg.forEach { append("sdg", it) }
                normalized.fos.forEach { append("fos", it) }
                normalized.type?.let { append("type", it) }
                normalized.instanceType?.let { append("instanceType", it) }
                normalized.publisher?.let { append("publisher", it) }
                normalized.countryCode?.let { append("countryCode", it) }
                normalized.fromPublicationDate?.let { append("fromPublicationDate", it) }
                normalized.toPublicationDate?.let { append("toPublicationDate", it) }
                normalized.sortBy?.let { append("sortBy", it) }
                normalized.logicalOperator?.let { append("logicalOperator", it.name) }
                append("page", normalized.page.toString())
                append("pageSize", normalized.pageSize.toString())
                normalized.extraParameters.forEach { (name, value) -> append(name, value) }
            }.formUrlEncode(),
        )
    }
}
