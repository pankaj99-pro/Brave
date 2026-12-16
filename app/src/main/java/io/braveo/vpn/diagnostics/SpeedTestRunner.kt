/*
 * BraveO — GPLv3 (https://www.gnu.org/licenses/gpl-3.0.html)
 * Real HTTP/socket speed test runner measuring ping, jitter, download Mbps, and upload Mbps.
 */
package io.braveo.vpn.diagnostics

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.TimeUnit
import kotlin.math.abs

@Immutable
data class SpeedTestResult(
    val isRunning: Boolean = false,
    val currentGaugeMbps: Double = 0.0,
    val downloadMbps: Double = 0.0,
    val uploadMbps: Double = 0.0,
    val pingMs: Int? = null,
    val jitterMs: Int? = null,
    val errorMessage: String? = null,
    val completedAtMs: Long = 0L
)

class SpeedTestRunner(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .writeTimeout(12, TimeUnit.SECONDS)
        .build(),
    private val pingHost: String = "speed.cloudflare.com",
    private val pingPort: Int = 443,
    private val downloadUrl: String = "https://speed.cloudflare.com/__down?bytes=5000000",
    private val uploadUrl: String = "https://speed.cloudflare.com/__up",
    private val uploadPayloadBytes: Int = 1_500_000
) {
    suspend fun run(
        onProgress: (SpeedTestResult) -> Unit
    ): SpeedTestResult = withContext(Dispatchers.IO) {
        var latest = SpeedTestResult(isRunning = true)
        onProgress(latest)

        try {
            // 1. Measure Ping & Jitter (4 bounded TCP RTT samples)
            val rtts = mutableListOf<Int>()
            repeat(4) {
                currentCoroutineContext().ensureActive()
                val rtt = measureTcpRttMs(pingHost, pingPort)
                if (rtt != null) rtts.add(rtt)
            }
            val avgPing = rtts.takeIf { it.isNotEmpty() }?.average()?.toInt()
            val jitter = if (rtts.size >= 2) {
                rtts.zipWithNext { a, b -> abs(a - b) }.average().toInt()
            } else {
                0
            }
            latest = latest.copy(pingMs = avgPing, jitterMs = jitter)
            onProgress(latest)

            // 2. Measure real HTTP Download throughput
            currentCoroutineContext().ensureActive()
            val dlMbps = measureDownloadMbps { liveMbps ->
                latest = latest.copy(downloadMbps = liveMbps, currentGaugeMbps = liveMbps)
                onProgress(latest)
            }
            latest = latest.copy(downloadMbps = dlMbps, currentGaugeMbps = dlMbps)
            onProgress(latest)

            // 3. Measure real HTTP Upload throughput
            currentCoroutineContext().ensureActive()
            val ulMbps = measureUploadMbps { liveMbps ->
                latest = latest.copy(uploadMbps = liveMbps, currentGaugeMbps = liveMbps)
                onProgress(latest)
            }

            val done = latest.copy(
                isRunning = false,
                uploadMbps = ulMbps,
                currentGaugeMbps = dlMbps,
                completedAtMs = System.currentTimeMillis()
            )
            onProgress(done)
            done
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            val failed = latest.copy(
                isRunning = false,
                errorMessage = t.message ?: "Speed test failed"
            )
            onProgress(failed)
            failed
        }
    }

    private fun measureTcpRttMs(host: String, port: Int): Int? = runCatching {
        val start = System.nanoTime()
        Socket().use { s ->
            s.connect(InetSocketAddress(host, port), 2000)
        }
        ((System.nanoTime() - start) / 1_000_000L).toInt().coerceAtLeast(1)
    }.getOrNull()

    private suspend fun measureDownloadMbps(onSample: (Double) -> Unit): Double {
        val req = Request.Builder().url(downloadUrl).get().build()
        val startNs = System.nanoTime()
        var totalBytes = 0L
        var lastEmitNs = startNs
        val buf = ByteArray(64 * 1024)

        httpClient.newCall(req).execute().use { resp ->
            check(resp.isSuccessful) { "Download test HTTP ${resp.code}" }
            val stream = resp.body?.byteStream() ?: error("Empty speed test response")
            stream.use { input ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = input.read(buf)
                    if (read < 0) break
                    if (read == 0) continue
                    totalBytes += read
                    val nowNs = System.nanoTime()
                    if (nowNs - lastEmitNs >= 180_000_000L) {
                        lastEmitNs = nowNs
                        onSample(ThroughputCalculator.bytesToMbps(totalBytes, (nowNs - startNs) / 1_000_000L))
                    }
                }
            }
        }
        val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
        return ThroughputCalculator.bytesToMbps(totalBytes, elapsedMs)
    }

    private suspend fun measureUploadMbps(onSample: (Double) -> Unit): Double {
        val startNs = System.nanoTime()
        val chunk = ByteArray(32 * 1024) { 0x5A }
        val body = object : RequestBody() {
            override fun contentType() = "application/octet-stream".toMediaType()
            override fun contentLength(): Long = uploadPayloadBytes.toLong()
            override fun writeTo(sink: BufferedSink) {
                var remaining = uploadPayloadBytes
                var sent = 0L
                var lastEmitNs = startNs
                while (remaining > 0) {
                    val toWrite = minOf(remaining, chunk.size)
                    sink.write(chunk, 0, toWrite)
                    remaining -= toWrite
                    sent += toWrite
                    val nowNs = System.nanoTime()
                    if (nowNs - lastEmitNs >= 180_000_000L) {
                        lastEmitNs = nowNs
                        onSample(ThroughputCalculator.bytesToMbps(sent, (nowNs - startNs) / 1_000_000L))
                    }
                }
                sink.flush()
            }
        }
        val req = Request.Builder().url(uploadUrl).post(body).build()
        httpClient.newCall(req).execute().use { resp ->
            check(resp.isSuccessful) { "Upload test HTTP ${resp.code}" }
        }
        val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
        return ThroughputCalculator.bytesToMbps(uploadPayloadBytes.toLong(), elapsedMs)
    }
}
