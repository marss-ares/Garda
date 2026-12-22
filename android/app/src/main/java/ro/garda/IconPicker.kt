package ro.garda

import android.app.Activity
import android.graphics.Color
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast

/** Alegerea iconiței pentru o aplicație (din pachetele instalate) și redenumirea ei. */
object IconPicker {
    fun pick(a: Activity, app: AppEntry, done: () -> Unit) {
        val packs = IconPacks.installed(a)
        val sh = Sheet(a).title("Icon for ${app.label}")
        sh.item(R.drawable.lc_rotate_ccw, "Original icon", selected = !AppRepo.hasCustomIcon(a, app)) { AppRepo.setCustomIcon(a, app, null); done() }
        for (p in packs) {
            val ic = runCatching { a.packageManager.getApplicationIcon(p.pkg) }.getOrNull()
            sh.item(R.drawable.lc_image, p.label, "Choose from this pack", drawable = ic, chevron = true) { grid(a, app, p, done) }
        }
        sh.item(R.drawable.lc_search, "Find icon packs on Play Store", chevron = true) {
            runCatching { a.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("market://search?q=icon pack&c=apps"))) }
        }
        sh.show()
    }

    /** Grilă cu toate iconițele din pachet, cu căutare după nume. */
    private fun grid(a: Activity, app: AppEntry, pack: IconPacks.Pack, done: () -> Unit) {
        val all = IconPacks.allIcons(a, pack.pkg)
        if (all.isEmpty()) { Toast.makeText(a, "This pack lists no icons", Toast.LENGTH_SHORT).show(); return }
        val d = a.resources.displayMetrics.density
        var shown = all
        val sh = Sheet(a).title(pack.label, "${all.size} icons")
        val search = sh.input("", "Search icons")
        sh.keyboard = false
        val adapter = object : BaseAdapter() {
            override fun getCount() = shown.size
            override fun getItem(p: Int) = shown[p]
            override fun getItemId(p: Int) = p.toLong()
            override fun getView(p: Int, convert: View?, parent: ViewGroup?): View {
                val iv = (convert as? ImageView) ?: ImageView(a).apply {
                    layoutParams = ViewGroup.LayoutParams((56 * d).toInt(), (56 * d).toInt())
                    setPadding((6 * d).toInt(), (6 * d).toInt(), (6 * d).toInt(), (6 * d).toInt())
                }
                iv.setImageDrawable(IconPacks.drawable(a, pack.pkg, shown[p]))
                return iv
            }
        }
        val gv = GridView(a).apply {
            numColumns = GridView.AUTO_FIT
            columnWidth = (60 * d).toInt()
            gravity = Gravity.CENTER
            this.adapter = adapter
        }
        sh.view(gv, LinearLayout.LayoutParams(-1, (a.resources.displayMetrics.heightPixels * 0.42f).toInt()))
        gv.setOnItemClickListener { _, _, p, _ ->
            AppRepo.setCustomIcon(a, app, pack.pkg + "|" + shown[p])
            sh.dismiss(done)
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, x: Int, y: Int, z: Int) {}
            override fun onTextChanged(s: CharSequence?, x: Int, y: Int, z: Int) {}
            override fun afterTextChanged(e: Editable?) {
                val q = e.toString().trim().lowercase().replace(' ', '_')
                shown = if (q.isEmpty()) all else all.filter { it.contains(q) }
                adapter.notifyDataSetChanged()
            }
        })
        sh.show()
    }

    fun rename(a: Activity, app: AppEntry, done: () -> Unit) {
        val sh = Sheet(a).title("Rename", "Original name: ${app.originalLabel}")
        val input = sh.input(app.label, "Name")
        sh.buttons("Reset" to { AppRepo.rename(a, app, null); done() }, "Save" to { AppRepo.rename(a, app, input.text.toString()); done() })
        sh.show()
    }
}
