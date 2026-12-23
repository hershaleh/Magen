package app.magen.lock

import android.content.Context
import android.content.SharedPreferences
import app.magen.lock.core.NetCounters
import app.magen.lock.core.NetSnapshot
import app.magen.lock.core.VpnState
import java.net.InetSocketAddress

/**
 * Settings of the local network filter. Only two things are stored: whether the person wants it on, and whether the
 * names of well-known DoH resolvers are refused. No host name, address or count is ever written to disk.
 */
object NetSettings {
    private var sp: SharedPreferences? = null

    fun init(ctx: Context) { sp = ctx.applicationContext.getSharedPreferences("magen_net", Context.MODE_PRIVATE) }

    /** The person asked for the filter and has not turned it off. A stop always clears it. */
    var wanted: Boolean
        get() = sp?.getBoolean("wanted", false) ?: false
        set(v) { sp?.edit()?.putBoolean("wanted", v)?.apply() }

    var dohGuard: Boolean
        get() = sp?.getBoolean("dohGuard", true) ?: true
        set(v) { sp?.edit()?.putBoolean("dohGuard", v)?.apply() }

    /** An explicit resolver instead of the network's own (advanced and tests). Memory only, never persisted. */
    @Volatile var upstreamOverride: InetSocketAddress? = null

    /** How long the resolver may stay silent before the tunnel releases itself (memory only; shortened by tests). */
    @Volatile var giveUpMs: Long = 90_000L
}

/** The live state of the engine, in memory. Counters hold no names. */
object NetRuntime {
    val counters = NetCounters()
    @Volatile var state: VpnState = VpnState.OFF
    @Volatile var lastError: String? = null
    @Volatile var excluded: List<String> = emptyList()
    @Volatile var alwaysOn: Boolean? = null
    @Volatile var rulesActive: Boolean = false
    @Volatile var tunnelOpenCount: Int = 0
    @Volatile var privateDnsStrict: Boolean = false

    fun snapshot(): NetSnapshot = NetSnapshot(
        state, ExtrasStore.netRules().hasRules, counters.queries.get(), counters.blocked.get(), counters.forwarded.get(),
        counters.passed.get(), counters.upstreamFailed.get(), counters.unidentified.get(), counters.truncated.get(),
        lastError, privateDnsStrict, alwaysOn,
    )
}
