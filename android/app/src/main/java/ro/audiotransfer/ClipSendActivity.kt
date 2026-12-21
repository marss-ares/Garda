package ro.audiotransfer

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
        val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        val t = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
        when {
            ctl == null -> Toast.makeText(this, "Nu ești conectat la PC", Toast.LENGTH_SHORT).show()
            t.isNullOrEmpty() -> Toast.makeText(this, "Clipboard-ul telefonului e gol", Toast.LENGTH_SHORT).show()
            else -> {
                ctl.sendClipboard(t)
                Toast.makeText(this, "📋 Trimis la ${Engine.pcLabel(this)}", Toast.LENGTH_SHORT).show()
            }
        }
        finish()
        overridePendingTransition(0, 0)
    }
}
