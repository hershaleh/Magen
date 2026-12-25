package app.magen.lock

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import app.magen.lock.core.BlockSource
import app.magen.lock.core.Pairing
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.spec.ECGenParameterSpec

/**
 * The partner's side of a pairing: one P-256 key pair per child phone, the private key in the Android Keystore of THIS
 * phone (not exportable, never sent anywhere). Only the public code leaves the phone. Removing an entry deletes the
 * key, which ends that pairing for good.
 */
object ParentKeys {
    class Entry(val alias: String, val label: String, val code: String) { val kid: String get() = Pairing.kid(code) }

    private const val PROVIDER = "AndroidKeyStore"
    private const val PREFS = "magen_parent_keys"

    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun list(ctx: Context): List<Entry> = (sp(ctx).getStringSet("entries", emptySet()) ?: emptySet()).mapNotNull {
        val p = it.split("|", limit = 3)
        if (p.size == 3) Entry(p[0], p[1], p[2]) else null
    }.sortedBy { it.label }

    fun find(ctx: Context, kid: String): Entry? = list(ctx).firstOrNull { it.kid == kid }

    fun create(ctx: Context, label: String): Entry {
        val alias = "magen_partner_" + java.util.UUID.randomUUID().toString().replace("-", "")
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            .setDigests(KeyProperties.DIGEST_SHA256)
            .build()
        val pair = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, PROVIDER).apply { initialize(spec) }.generateKeyPair()
        val e = Entry(alias, label.trim().replace("|", " ").ifBlank { "ילד" }, Pairing.publicCode(pair.public.encoded))
        sp(ctx).edit().putStringSet("entries", (sp(ctx).getStringSet("entries", emptySet()) ?: emptySet()) + "${e.alias}|${e.label}|${e.code}").apply()
        return e
    }

    fun remove(ctx: Context, e: Entry) {
        runCatching { KeyStore.getInstance(PROVIDER).apply { load(null) }.deleteEntry(e.alias) }
        sp(ctx).edit().putStringSet("entries", (sp(ctx).getStringSet("entries", emptySet()) ?: emptySet()).filterNot { it.startsWith(e.alias + "|") }.toSet()).apply()
    }

    /** Signs an approval for exactly this request (app, rule, minutes). Null when the key is gone. */
    fun approve(ctx: Context, e: Entry, id: String, pkg: String, source: BlockSource, minutes: Int): String? = runCatching {
        val key = KeyStore.getInstance(PROVIDER).apply { load(null) }.getKey(e.alias, null) as? PrivateKey ?: return null
        Pairing.approvalText(id, minutes, Pairing.sign(key, Pairing.message(e.kid, id, pkg, source, minutes)))
    }.getOrNull()
}
