package app.rahgozar.android

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Persists endpoint health only. Credentials and complete proxy URIs are never
 * written to disk; keys contain a coarse network class and normalized host:port.
 */
internal object ServerHealthStore {
    private const val PREFS = "rahgozar_connection_health"
    private const val KEY_ENTRIES = "endpoint_health_v1"
    private const val MAX_AGE_MS = 30L * 24L * 60L * 60L * 1000L
    private const val MAX_ENTRIES = 256

    @Volatile private var initialized = false

    @Synchronized
    fun initialize(context: Context) {
        if (initialized) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_ENTRIES, null)
        val now = System.currentTimeMillis()
        val restored = LinkedHashMap<String, ServerHealth>()
        if (!raw.isNullOrBlank()) {
            runCatching {
                val array = JSONArray(raw)
                val start = (array.length() - MAX_ENTRIES).coerceAtLeast(0)
                for (index in start until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val key = item.optString("endpoint")
                    if (key.isBlank() || key.length > 512) continue
                    val state = ServerHealth(
                        successes = item.optInt("successes").coerceIn(0, 20),
                        consecutiveFailures = item.optInt("failures").coerceIn(0, 8),
                        lastSuccessAtMs = item.optLong("lastSuccess").coerceAtLeast(0L),
                        lastFailureAtMs = item.optLong("lastFailure").coerceAtLeast(0L),
                        cooldownUntilMs = item.optLong("cooldownUntil").coerceAtLeast(0L)
                    )
                    val latest = maxOf(state.lastSuccessAtMs, state.lastFailureAtMs)
                    if (latest > 0L && now - latest <= MAX_AGE_MS) restored[key] = state
                }
            }
        }
        ServerHealthRegistry.ledger.restore(restored)
        initialized = true
    }

    @Synchronized
    fun persist(context: Context) {
        initialize(context)
        val array = JSONArray()
        ServerHealthRegistry.ledger.snapshotAll().forEach { (endpoint, state) ->
            array.put(JSONObject().apply {
                put("endpoint", endpoint)
                put("successes", state.successes)
                put("failures", state.consecutiveFailures)
                put("lastSuccess", state.lastSuccessAtMs)
                put("lastFailure", state.lastFailureAtMs)
                put("cooldownUntil", state.cooldownUntilMs)
            })
        }
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_ENTRIES, array.toString()).apply()
    }
}
