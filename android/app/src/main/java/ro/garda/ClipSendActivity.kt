package ro.garda

import android.app.Activity
import android.content.ClipboardManager
import android.widget.Toast

/**
 * Fereastră invizibilă: Android lasă aplicațiile să citească clipboard-ul doar când au focus,
 * așa că butonul „📋 → PC” din widget deschide pentru o clipă ecranul ăsta.
 */
class ClipSendActivity : Activity() {
    private var done = false

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || done) return
        done = true
        val ctl = Engine.control
        val msg = if (ctl == null) "Not connected to the PC" else ClipUtil.sendPhoneClipboard(this, ctl)
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        finish()
        overridePendingTransition(0, 0)
    }
}
