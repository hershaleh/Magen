package app.magen.lock

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.magen.lock.core.BlockSource
import app.magen.lock.core.Pairing
import app.magen.lock.core.Redeem
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.security.KeyStore

/** Stage 9.2 on a real Android Keystore: the parent's key signs, the child's phone only verifies with the public code. */
@RunWith(AndroidJUnit4::class)
class PartnerApprovalDeviceTest {
    private val ctx: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val pkg = "com.example.app"
    private var entry: ParentKeys.Entry? = null

    @Before fun setUp() { ExtrasStore.init(ctx); ExtrasStore.forgetPartner() }

    @After fun tearDown() { ExtrasStore.forgetPartner(); entry?.let { ParentKeys.remove(ctx, it) } }

    private fun pair(): ParentKeys.Entry = ParentKeys.create(ctx, "test").also { entry = it; assertTrue(ExtrasStore.pairWithPublicKey(Pairing.pairText(it.code))) }

    @Test fun theKeystoreKeyIsNotExportable() {
        val e = pair()
        val k = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.getKey(e.alias, null)
        assertNotNull(k); assertNull("the private key cannot be read out", k.encoded)
        assertEquals("the child phone keeps the public code only", e.code, ExtrasStore.partnerKey)
        assertEquals("", ExtrasStore.partnerSecret)
    }

    @Test fun approvalFromTheParentKeyLiftsOnlyTheRequestedSource() {
        val e = pair()
        val p = ExtrasStore.requestMore(pkg, listOf(BlockSource.PERSONAL_QUOTA), 15)!!
        val text = ParentKeys.approve(ctx, e, p.id, pkg, p.source, 30)!!
        assertEquals(Redeem.OK, ExtrasStore.redeem(text))
        assertEquals(setOf(BlockSource.PERSONAL_QUOTA), ExtrasStore.coveredSources(pkg))
        assertEquals(listOf(BlockSource.SCHEDULE), ExtrasStore.remainingSources(pkg, listOf(BlockSource.SCHEDULE, BlockSource.PERSONAL_QUOTA)))
        assertEquals(listOf(BlockSource.SHABBAT), ExtrasStore.remainingSources(pkg, listOf(BlockSource.SHABBAT)))
        assertTrue(ExtrasStore.coveredSources("com.other.app").isEmpty())
        assertEquals("a used approval is refused", Redeem.NO_PENDING, ExtrasStore.redeem(text))
    }

    @Test fun approvalForAnotherAppIsRefused() {
        val e = pair()
        val p = ExtrasStore.requestMore(pkg, listOf(BlockSource.PERSONAL_QUOTA), 15)!!
        val wrong = ParentKeys.approve(ctx, e, p.id, "com.evil.app", p.source, 15)!!
        assertEquals(Redeem.BAD_SIGNATURE, ExtrasStore.redeem(wrong))
        assertTrue(ExtrasStore.coveredSources(pkg).isEmpty())
    }

    @Test fun noRequestIsOfferedWhenShabbatAlsoBlocks() {
        pair()
        assertNull(ExtrasStore.requestMore(pkg, listOf(BlockSource.PERSONAL_QUOTA, BlockSource.SHABBAT), 15))
    }

    @Test fun removingTheParentPairingDeletesTheKey() {
        val e = pair()
        ParentKeys.remove(ctx, e); entry = null
        assertNull(ParentKeys.find(ctx, e.kid))
        assertNull(ParentKeys.approve(ctx, e, "123456789012", pkg, BlockSource.PERSONAL_QUOTA, 15))
    }
}
