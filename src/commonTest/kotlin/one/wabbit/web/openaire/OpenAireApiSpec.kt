package one.wabbit.web.openaire

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class OpenAireApiSpec {
    @Test
    fun `searchResearchProducts encodes graph query parameters and decodes typed results`() = runTest {
        lateinit var capturedRequest: HttpRequestData
        val client =
            testClient { request ->
                capturedRequest = request
                respondJson(
                    """
                    {
                      "header": {
                        "numFound": 1,
                        "maxScore": 4.87,
                        "queryTime": 41,
                        "page": 2,
                        "pageSize": 10
                      },
                      "results": [
                        {
                          "id": "doi_________::883ad5ab828c831032e60a5747c3cca7",
                          "mainTitle": "Climate action paper",
                          "type": "publication",
                          "publicationDate": "2024-03-08",
                          "publisher": "MDPI AG",
                          "openAccessColor": "gold",
                          "authors": [
                            {
                              "fullName": "Gonca Kurt",
                              "rank": 1
                            }
                          ],
                          "pids": [
                            {
                              "scheme": "doi",
                              "value": "10.3390/su16062269"
                            }
                          ],
                          "subjects": [
                            {
                              "subject": {
                                "scheme": "SDG",
                                "value": "13. Climate action"
                              }
                            }
                          ]
                        }
                      ]
                    }
                    """.trimIndent(),
                )
            }

        val api =
            KtorOpenAireApi(
                client,
                config =
                    OpenAireApi.Config(
                        accessToken = "graph-token",
                        retryPolicy = null,
                    ),
            )

        val result =
            api.searchResearchProducts(
                OpenAireResearchProductSearchRequest(
                    search = "climate action",
                    authorFullName = "Gonca Kurt",
                    subjects = listOf("SDG", "policy"),
                    logicalOperator = OpenAireLogicalOperator.OR,
                    page = 2,
                    pageSize = 10,
                ),
            )

        assertEquals("/graph/v2/researchProducts", capturedRequest.url.encodedPath)
        assertEquals("climate action", capturedRequest.url.parameters["search"])
        assertEquals("Gonca Kurt", capturedRequest.url.parameters["authorFullName"])
        assertEquals(listOf("SDG", "policy"), capturedRequest.url.parameters.getAll("subjects"))
        assertEquals("OR", capturedRequest.url.parameters["logicalOperator"])
        assertEquals("2", capturedRequest.url.parameters["page"])
        assertEquals("10", capturedRequest.url.parameters["pageSize"])
        assertEquals("Bearer graph-token", capturedRequest.headers[HttpHeaders.Authorization])
        assertTrue(capturedRequest.headers[HttpHeaders.Accept]?.contains(ContentType.Application.Json.toString()) == true)

        assertEquals(1, result.header.numFound)
        assertEquals("doi_________::883ad5ab828c831032e60a5747c3cca7", result.results.single().id)
        assertEquals("Climate action paper", result.results.single().mainTitle)
        assertEquals("10.3390/su16062269", result.results.single().pids.single().value)
    }

    @Test
    fun `getResearchProduct fetches a single graph record`() = runTest {
        lateinit var capturedRequest: HttpRequestData
        val client =
            testClient { request ->
                capturedRequest = request
                respondJson(
                    """
                    {
                      "id": "doi_________::abc123",
                      "mainTitle": "Example record",
                      "type": "publication",
                      "publicationDate": "2025-01-01",
                      "publisher": "Example Publisher",
                      "authors": [
                        {
                          "fullName": "Jane Doe",
                          "rank": 1
                        }
                      ]
                    }
                    """.trimIndent(),
                )
            }

        val api = KtorOpenAireApi(client, config = OpenAireApi.Config(retryPolicy = null))
        val record = api.getResearchProduct("doi_________::abc123")

        assertEquals("/graph/v2/researchProducts/doi_________::abc123", capturedRequest.url.encodedPath)
        assertEquals("doi_________::abc123", record.id)
        assertEquals("Example record", record.mainTitle)
        assertEquals("Jane Doe", record.authors.single().fullName)
    }

    @Test
    fun `refreshAccessToken exchanges a refresh token for an access token`() = runTest {
        lateinit var capturedRequest: HttpRequestData
        val client =
            testClient { request ->
                capturedRequest = request
                respondJson(
                    """
                    {
                      "access_token": "abc123",
                      "token_type": "Bearer",
                      "expires_in": 3600,
                      "refresh_token": "refresh-2"
                    }
                    """.trimIndent(),
                )
            }

        val api = KtorOpenAireApi(client, config = OpenAireApi.Config(retryPolicy = null))
        val token = api.refreshAccessToken("refresh-1")

        assertEquals("/uoa-user-management/api/users/getAccessToken", capturedRequest.url.encodedPath)
        assertEquals("refresh-1", capturedRequest.url.parameters["refreshToken"])
        assertEquals("abc123", token.accessToken)
        assertEquals("Bearer", token.tokenType)
        assertEquals(3600L, token.expiresIn)
    }

    @Test
    fun `searchLegacyResearchProductsCsv adds authorization and returns csv`() = runTest {
        lateinit var capturedRequest: HttpRequestData
        val client =
            testClient { request ->
                capturedRequest = request
                respond(
                    content = "title,doi\nClimate paper,10.1234/example\n",
                    status = HttpStatusCode.OK,
                    headers =
                        headersOf(
                            HttpHeaders.ContentType to listOf("text/csv"),
                        ),
                )
            }

        val api = KtorOpenAireApi(client, config = OpenAireApi.Config(retryPolicy = null))
        val csv =
            api.searchLegacyResearchProductsCsv(
                OpenAireLegacyResearchProductsCsvRequest(
                    keywords = "climate,cognition",
                    page = 3,
                    size = 50,
                ),
                accessToken = "legacy-token",
            )

        assertEquals("/search/researchProducts", capturedRequest.url.encodedPath)
        assertEquals("climate,cognition", capturedRequest.url.parameters["keywords"])
        assertEquals("csv", capturedRequest.url.parameters["format"])
        assertEquals("3", capturedRequest.url.parameters["page"])
        assertEquals("50", capturedRequest.url.parameters["size"])
        assertEquals("Bearer legacy-token", capturedRequest.headers[HttpHeaders.Authorization])
        assertTrue(capturedRequest.headers[HttpHeaders.Accept]?.contains("text/csv") == true)
        assertTrue(csv.contains("Climate paper"))
    }

    @Test
    fun `searchResearchProducts maps rate limit responses`() = runTest {
        val client =
            testClient {
                respond(
                    content = "slow down",
                    status = HttpStatusCode.TooManyRequests,
                    headers =
                        headersOf(
                            HttpHeaders.ContentType to listOf(ContentType.Text.Plain.toString()),
                            HttpHeaders.RetryAfter to listOf("120"),
                        ),
                )
            }

        val api = KtorOpenAireApi(client, config = OpenAireApi.Config(retryPolicy = null))
        val error =
            assertFailsWith<OpenAireApiError.RateLimit> {
                api.searchResearchProductsRaw(OpenAireResearchProductSearchRequest(search = "climate"))
            }

        assertEquals("120", error.retryAfter)
        assertTrue(error.bodySample?.contains("slow down") == true)
    }

    private fun testClient(
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
    ): HttpClient =
        HttpClient(MockEngine(handler)) {
            install(HttpTimeout)
        }

    private fun MockRequestHandleScope.respondJson(body: String): HttpResponseData =
        respond(
            content = body,
            status = HttpStatusCode.OK,
            headers =
                headersOf(
                    HttpHeaders.ContentType to listOf(ContentType.Application.Json.toString()),
                ),
        )
}
