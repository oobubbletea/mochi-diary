package com.localdiary.android

import android.content.Context
import java.security.KeyStore

internal fun verifyAmapSettings(context: Context) {
    val store = "amap-test-" + java.util.UUID.randomUUID()
    val prefs = context.getSharedPreferences(store, Context.MODE_PRIVATE)
    val android = "a".repeat(32)
    val web = "b".repeat(32)
    try {
        val blank = AmapKeys(context, store)
        check(blank.android.isEmpty() && blank.web.isEmpty())
        check(!blank.save("wrong", web) && !blank.save(web, web))
        check(blank.save(android, "") && AmapKeys(context, store).android == android)
        check(blank.save(android, web))
        val restored = AmapKeys(context, store)
        check(restored.web == web && restored.android == android)
        check(prefs.all.values.none { it.toString().contains(web) || it.toString().contains(android) })
        check(restored.save("", web) && AmapKeys(context, store).android.isEmpty())
        check(restored.save("", "") && prefs.all.isEmpty())
        val personal = AmapKeys(context, store, android, web)
        check(personal.android == android && personal.web == web && prefs.all.isEmpty())
        check(AmapKeys(context, store, "", "").web.isEmpty())
        val custom = "c".repeat(32)
        check(personal.save(android, custom))
        val switched = AmapKeys(context, store, "", "")
        check(switched.android.isEmpty() && switched.web == custom)
        check(AmapKeys(context, store, android, web).android == android)
        check(personal.save(custom, web))
        val other = AmapKeys(context, store, "", "")
        check(other.android == custom && other.web.isEmpty())
        check(AmapKeys(context, store, android, web).web == web)
        check(personal.save("", web))
        check(AmapKeys(context, store, android, web).android.isEmpty())
        check(AmapKeys(context, store, "", "").web.isEmpty())
        check(personal.save("", ""))
        val cleared = AmapKeys(context, store, android, web)
        check(cleared.android.isEmpty() && cleared.web.isEmpty())
        check(prefs.edit().putString("amap-web-key", custom).commit())
        val legacy = AmapKeys(context, store, android, web)
        check(legacy.android == android && legacy.web == custom)
        check(AmapKeys(context, store, "", "").android.isEmpty())
        check(legacy.save("", ""))
        check(prefs.edit().putString("amap-web-key", web).commit())
        val migrated = AmapKeys(context, store)
        check(migrated.web == web && migrated.android.isEmpty() && !prefs.contains("amap-web-key"))
        check(AmapKeys(context, store).web == web)
        check(prefs.edit().putString("amap-keys-v1", "corrupt").commit())
        val broken = AmapKeys(context, store)
        check(broken.unreadable && broken.android.isEmpty() && broken.web.isEmpty())
        check(broken.save(android, web) && !broken.unreadable && AmapKeys(context, store).web == web)
    } finally {
        context.deleteSharedPreferences(store)
        KeyStore.getInstance("AndroidKeyStore").apply {
            load(null)
            deleteEntry("localdiary.$store.amap")
        }
    }
}
