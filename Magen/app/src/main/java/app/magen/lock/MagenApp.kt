package app.magen.lock

import android.app.Application

class MagenApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // First: every store below sanitises what it loads against Magen's own package.
        app.magen.lock.core.SelfGuard.packageName = packageName
        Store.init(this)
        RuleStore.init(this)
        ScreenRuleStore.init(this)
        OcrSettings.init(this)
        ExtrasStore.init(this)
        BlockGroups.init(this)
        NetSettings.init(this)
        runCatching { VpnController.resumeIfWanted(this) }
    }
}
