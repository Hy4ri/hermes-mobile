package com.m57.hermescontrol.data.remote

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import retrofit2.Response
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

class RetryPolicyTest {
    @Test
    fun safeApiCallDoesNotReplayOnConnectionFailure() =
        runTest {
            // #1555: a timeout may mean the server already applied a mutation.
            for (exception in connectionFailures()) {
                var attempts = 0
                val result =
                    safeApiCall<String> {
                        attempts++
                        throw exception
                    }
                assertTrue(
                    exception.toString(),
                    result is NetworkResult.Failure && result.error is NetworkError.Connection,
                )
                assertEquals(exception.toString(), 1, attempts)
            }
        }

    @Test
    fun safeApiCallDoesNotReplayOnRetryableHttpStatus() =
        runTest {
            for (code in listOf(500, 503, 429)) {
                var attempts = 0
                val result =
                    safeApiCall<String> {
                        attempts++
                        failedResponse(code)
                    }
                assertHttpFailure(code, result)
                assertEquals("HTTP $code", 1, attempts)
            }
        }

    @Test
    fun safeApiReadStopsAfterThreeConnectionFailures() =
        runTest {
            for (exception in connectionFailures()) {
                var attempts = 0
                val result =
                    safeApiRead<String> {
                        attempts++
                        throw exception
                    }
                assertTrue(
                    exception.toString(),
                    result is NetworkResult.Failure && result.error is NetworkError.Connection,
                )
                assertEquals(exception.toString(), 3, attempts)
            }
        }

    @Test
    fun safeApiReadStopsAfterThreeRetryableHttpFailures() =
        runTest {
            for (code in listOf(500, 429)) {
                var attempts = 0
                val result =
                    safeApiRead<String> {
                        attempts++
                        failedResponse(code)
                    }
                assertHttpFailure(code, result)
                assertEquals("HTTP $code", 3, attempts)
            }
        }

    private fun connectionFailures() = listOf(IOException("Network dropped"), SocketTimeoutException("Read timeout"))

    private fun failedResponse(code: Int): Response<String> = Response.error(code, "HTTP $code".toResponseBody())

    private fun assertHttpFailure(
        code: Int,
        result: NetworkResult<String>,
    ) {
        val error = (result as? NetworkResult.Failure)?.error as? NetworkError.Http
        assertEquals("HTTP $code must be returned as an HTTP failure", code, error?.code)
    }

    @Test
    fun safeApiReadSucceedsOnSecondAttemptAfterIoException() =
        runTest {
            var callCount = 0
            val result =
                safeApiRead<String> {
                    callCount++
                    if (callCount == 1) {
                        throw IOException("Transient connection drop")
                    } else {
                        Response.success("read-success")
                    }
                }
            assertTrue(result is NetworkResult.Success)
            assertEquals("read-success", (result as NetworkResult.Success).data)
            assertEquals(2, callCount)
        }

    @Test
    fun safeApiReadSucceedsOnThirdAttemptAfter5xx() =
        runTest {
            var callCount = 0
            val result =
                safeApiRead<String> {
                    callCount++
                    if (callCount < 3) {
                        Response.error(502, "Bad Gateway".toResponseBody("text/plain".toMediaTypeOrNull()))
                    } else {
                        Response.success("recovered-data")
                    }
                }
            assertTrue(result is NetworkResult.Success)
            assertEquals("recovered-data", (result as NetworkResult.Success).data)
            assertEquals(3, callCount)
        }

    // ── Explicit Retries = 2 on safeApiCall Still Performs 3 Attempts ─────────

    @Test
    fun safeApiCallWithExplicitRetries2PerformsThreeAttemptsOnIoException() =
        runTest {
            var callCount = 0
            val result =
                safeApiCall<String>(retries = 2) {
                    callCount++
                    throw IOException("Network error")
                }
            assertTrue(result is NetworkResult.Failure)
            assertEquals(3, callCount)
        }

    @Test
    fun safeApiCallWithExplicitRetries2PerformsThreeAttemptsOnHttp500() =
        runTest {
            var callCount = 0
            val result =
                safeApiCall<String>(retries = 2) {
                    callCount++
                    Response.error(500, "Server Error".toResponseBody("text/plain".toMediaTypeOrNull()))
                }
            assertTrue(result is NetworkResult.Failure)
            assertEquals(3, callCount)
        }

    // ── Non-Retryable Failures: Even With retries = 2, Exactly 1 Call ─────────

    @Test
    fun nonRetryable401AuthExpiredDoesNotRetry() =
        runTest {
            var callCount = 0
            val result =
                safeApiRead<String>(retries = 2) {
                    callCount++
                    Response.error(401, "Unauthorized".toResponseBody("text/plain".toMediaTypeOrNull()))
                }
            assertTrue(result is NetworkResult.Failure)
            val error = (result as NetworkResult.Failure).error
            assertTrue(error is NetworkError.AuthExpired)
            assertEquals(1, callCount)
        }

    @Test
    fun nonRetryable404NotFoundDoesNotRetry() =
        runTest {
            var callCount = 0
            val result =
                safeApiRead<String>(retries = 2) {
                    callCount++
                    Response.error(404, "Not Found".toResponseBody("text/plain".toMediaTypeOrNull()))
                }
            assertTrue(result is NetworkResult.Failure)
            val error = (result as NetworkResult.Failure).error
            assertTrue(error is NetworkError.Http)
            assertEquals(404, (error as NetworkError.Http).code)
            assertEquals(1, callCount)
        }

    @Test
    fun nonRetryableUnknownHostExceptionDoesNotRetry() =
        runTest {
            var callCount = 0
            val result =
                safeApiRead<String>(retries = 2) {
                    callCount++
                    throw UnknownHostException("No such host")
                }
            assertTrue(result is NetworkResult.Failure)
            val error = (result as NetworkResult.Failure).error
            assertTrue(error is NetworkError.Connection)
            assertEquals(1, callCount)
        }

    @Test
    fun nonRetryableSslExceptionDoesNotRetry() =
        runTest {
            var callCount = 0
            val result =
                safeApiRead<String>(retries = 2) {
                    callCount++
                    throw SSLException("TLS handshake failed")
                }
            assertTrue(result is NetworkResult.Failure)
            val error = (result as NetworkResult.Failure).error
            assertTrue(error is NetworkError.Connection)
            assertEquals(1, callCount)
        }

    @Test
    fun nonRetryableRuntimeExceptionDoesNotRetry() =
        runTest {
            var callCount = 0
            val result =
                safeApiRead<String>(retries = 2) {
                    callCount++
                    throw IllegalStateException("State invalid")
                }
            assertTrue(result is NetworkResult.Failure)
            val error = (result as NetworkResult.Failure).error
            assertTrue(error is NetworkError.Unknown)
            assertEquals(1, callCount)
        }

    // ── Cancellation Propagation and No Subsequent Attempts ─────────────────

    @Test
    fun cancellationWhileExecutingAttemptPropagatesAndNeverTriggersNextAttempt() =
        runTest {
            var callCount = 0
            var job: Job? = null
            var caughtCancellation: CancellationException? = null

            job =
                launch {
                    try {
                        safeApiRead<String>(retries = 2) {
                            callCount++
                            job?.cancel(CancellationException("Cancelled mid-call"))
                            throw CancellationException("Cancelled mid-call")
                        }
                    } catch (e: CancellationException) {
                        caughtCancellation = e
                        throw e
                    }
                }

            job.join()
            assertTrue(job.isCancelled)
            assertEquals("Cancelled mid-call", caughtCancellation?.message)
            assertEquals(1, callCount)
        }

    @Test
    fun cancellationDuringBackoffDelayPropagatesAndNeverTriggersNextAttempt() =
        runTest {
            var callCount = 0
            var job: Job? = null
            var caughtCancellation: CancellationException? = null

            job =
                launch {
                    try {
                        safeApiRead<String>(retries = 2) {
                            callCount++
                            if (callCount == 1) {
                                // Trigger cancel so the subsequent backoff delay in safeApiCall throws
                                job?.cancel(CancellationException("Cancelled before backoff ends"))
                                throw IOException("First attempt failed")
                            }
                            Response.success("never-reached")
                        }
                    } catch (e: CancellationException) {
                        caughtCancellation = e
                        throw e
                    }
                }

            job.join()
            assertTrue(job.isCancelled)
            assertEquals("Cancelled before backoff ends", caughtCancellation?.message)
            assertEquals(1, callCount)
        }

    // ── Success and Null/Unit Body Mapping Consistency ───────────────────────

    @Test
    fun safeApiReadMapsNonNullSuccessBodyCorrectly() =
        runTest {
            var callCount = 0
            val result =
                safeApiRead<String> {
                    callCount++
                    Response.success("payload")
                }
            assertTrue(result is NetworkResult.Success)
            assertEquals("payload", (result as NetworkResult.Success).data)
            assertEquals(1, callCount)
        }

    @Test
    fun safeApiReadMapsNullBodyCorrectly() =
        runTest {
            var callCount = 0
            val result =
                safeApiRead<String?> {
                    callCount++
                    Response.success(null)
                }
            assertTrue(result is NetworkResult.Success)
            assertNull((result as NetworkResult.Success).data)
            assertEquals(1, callCount)
        }

    @Test
    fun safeApiReadMapsUnitSuccessBodyCorrectly() =
        runTest {
            var callCount = 0
            val result =
                safeApiRead<Unit> {
                    callCount++
                    Response.success(Unit)
                }
            assertTrue(result is NetworkResult.Success)
            assertEquals(Unit, (result as NetworkResult.Success).data)
            assertEquals(1, callCount)
        }

    @Test
    fun safeApiCallMapsUnitSuccessBodyWithNullResponsePayload() =
        runTest {
            var callCount = 0
            val result =
                safeApiCall<Unit> {
                    callCount++
                    Response.success<Unit>(null)
                }
            assertTrue(result is NetworkResult.Success)
            // Unit is non-nullable: an empty 2xx body maps to the Unit value, never a smuggled null.
            assertEquals(Unit, (result as NetworkResult.Success).data)
            assertEquals(1, callCount)
        }
}
