package ro.garda

import android.app.Activity
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings

/** Garda ca ecran principal (launcher implicit). */
object DefaultHome {
    fun isDefault(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 29) {
            val rm = ctx.getSystemService(RoleManager::class.java)
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_HOME)) return rm.isRoleHeld(RoleManager.ROLE_HOME)
        }
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return ctx.packageManager.resolveActivity(i, 0)?.activityInfo?.packageName == ctx.packageName
    }

    /** Fereastra sistemului „Folosești Garda ca aplicație de pornire?”; altfel setările de pornire. */
    fun request(a: Activity) {
        if (Build.VERSION.SDK_INT >= 29) {
            val rm = a.getSystemService(RoleManager::class.java)
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_HOME) && !rm.isRoleHeld(RoleManager.ROLE_HOME)) {
                @Suppress("DEPRECATION")
                runCatching { a.startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_HOME), 77) }.onSuccess { return }
            }
        }
        runCatching { a.startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) }
    }
}
