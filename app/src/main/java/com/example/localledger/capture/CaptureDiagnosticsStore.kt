package com.example.localledger.capture

import android.content.Context
import com.example.localledger.di.ApplicationScope
import com.example.localledger.domain.importing.BillSource
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Local-only diagnostic log for accessibility & bank-SMS capture.
 * Never stores screen text, merchant names, or amounts — only source, ruleId, and outcome.
 */
@Serializable
data class CaptureDiagnostic(
    val id: String,
    val recordedAt: Long,
    val source: String,
    val outcome: String,
    val ruleId: String? = null,
)

@Singleton
class CaptureDiagnosticsStore @Inject constructor(
    @ApplicationContext context: Context,
    @ApplicationScope private val scope: CoroutineScope,
) {
    private val file = File(context.filesDir, "capture-diagnostics.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()
    private val entries = MutableStateFlow<List<CaptureDiagnostic>>(emptyList())
    private var loaded = false

    val recent: StateFlow<List<CaptureDiagnostic>> = entries.asStateFlow()

    init {
        scope.launch {
            mutex.withLock { ensureLoaded() }
        }
    }

    suspend fun record(source: BillSource, outcome: String, ruleId: String? = null) {
        val now = System.currentTimeMillis()
        val label = source.label()
        mutex.withLock {
            ensureLoaded()
            val latest = entries.value.firstOrNull()
            if (latest != null &&
                latest.source == label &&
                latest.outcome == outcome &&
                latest.ruleId == ruleId &&
                now - latest.recordedAt < DEDUP_WINDOW_MS
            ) {
                return
            }
            val entry = CaptureDiagnostic(
                id = UUID.randomUUID().toString(),
                recordedAt = now,
                source = label,
                outcome = outcome,
                ruleId = ruleId,
            )
            val next = (listOf(entry) + entries.value).take(MAX_ENTRIES)
            entries.value = next
            withContext(Dispatchers.IO) { write(next) }
        }
    }

    suspend fun clear() {
        mutex.withLock {
            loaded = true
            entries.value = emptyList()
            withContext(Dispatchers.IO) {
                if (file.exists() && !file.delete()) file.writeText("[]")
            }
        }
    }

    private fun ensureLoaded() {
        if (loaded) return
        entries.value = read()
        loaded = true
    }

    private fun read(): List<CaptureDiagnostic> {
        if (!file.exists()) return emptyList()
        return runCatching {
            json.decodeFromString<List<CaptureDiagnostic>>(file.readText())
        }.getOrDefault(emptyList())
    }

    private fun write(values: List<CaptureDiagnostic>) {
        runCatching {
            file.parentFile?.mkdirs()
            file.writeText(json.encodeToString(values))
        }
    }

    private companion object {
        const val MAX_ENTRIES = 20
        const val DEDUP_WINDOW_MS = 2_000L
    }
}
