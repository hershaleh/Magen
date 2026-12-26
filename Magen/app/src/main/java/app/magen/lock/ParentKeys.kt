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
    /** [confirmed]: the partner compared the short code with the child's phone and approved. Until then nothing is signed. */
    class Entry(val alias: String, val label: String, val code: String, val confirmed: Boolean = true) {
        val kid: String get() = Pairing.kid(code)
        val sas: String get() = Pairing.sas(code)
    }

    private const val PROVIDER = "AndroidKeyStore"
    private const val PREFS = "magen_parent_keys"

    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun list(ctx: Context): List<Entry> = (sp(ctx).getStringSet("entries", emptySet()) ?: emptySet()).mapNotNull {
        val p = it.split("|", limit = 4)
        // Entries from before stage 9.3 have three fields and were already in use: they stay confirmed.
        if (p.size >= 3) Entry(p[0], p[1], p[2], p.getOrNull(3) != "0") else null
    }.sortedBy { it.label }

    fun find(ctx: Context, kid: String): Entry? = list(ctx).firstOrNull { it.kid == kid }

    fun create(ctx: Context, label: String, confirmed: Boolean = false): Entry {
        val alias = "magen_partner_" + java.util.UUID.randomUUID().toString().replace("-", "")
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            .setDigests(KeyProperties.DIGEST_SHA256)
            .build()
        val pair = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, PROVIDER).apply { initialize(spec) }.generateKeyPair()
        val e = Entry(alias, label.trim().replace("|", " ").ifBlank { "ילד" }, Pairing.publicCode(pair.public.encoded), confirmed)
        sp(ctx).edit().putStringSet("entries", (sp(ctx).getStringSet("entries", emptySet()) ?: emptySet()) + enc(e)).apply()
        return e
    }

    private fun enc(e: Entry) = "${e.alias}|${e.label}|${e.code}|${if (e.confirmed) 1 else 0}"

    /** The partner saw the same short code on the child's phone and approves this pairing. */
    fun confirm(ctx: Context, e: Entry) {
        val all = sp(ctx).getStringSet("entries", emptySet()) ?: emptySet()
        sp(ctx).edit().putStringSet("entries", all.filterNot { it.startsWith(e.alias + "|") }.toSet() + enc(Entry(e.alias, e.label, e.code, true))).apply()
    }

    fun remove(ctx: Context, e: Entry) {
        runCatching { KeyStore.getInstance(PROVIDER).apply { load(null) }.deleteEntry(e.alias) }
        sp(ctx).edit().putStringSet("entries", (sp(ctx).getStringSet("entries", emptySet()) ?: emptySet()).filterNot { it.startsWith(e.alias + "|") }.toSet()).apply()
    }

    /** Signs an approval for exactly this request (app, rule, minutes). Null when the key is gone. */
    fun approve(ctx: Context, e: Entry, id: String, pkg: String, source: BlockSource, minutes: Int): String? = runCatching {
        if (!list(ctx).any { it.alias == e.alias && it.confirmed }) return null
        val key = KeyStore.getInstance(PROVIDER).apply { load(null) }.getKey(e.alias, null) as? PrivateKey ?: return null
        Pairing.approvalText(id, minutes, Pairing.sign(key, Pairing.message(e.kid, id, pkg, source, minutes)))
    }.getOrNull()
}
