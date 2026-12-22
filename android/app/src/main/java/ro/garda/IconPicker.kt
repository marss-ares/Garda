package ro.garda

import android.app.Activity
import android.app.AlertDialog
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
        val names = arrayOf("Original icon") + packs.map { it.label } + arrayOf("Find icon packs on Play Store…")
        AlertDialog.Builder(a)
            .setTitle("Icon for ${app.label}")
            .setItems(names) { _, i ->
                when {
                    i == 0 -> { AppRepo.setCustomIcon(a, app, null); done() }
                    i <= packs.size -> grid(a, app, packs[i - 1], done)
                    else -> runCatching {
                        a.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("market://search?q=icon pack&c=apps")))
                    }
                }
            }
            .show()
    }

    /** Grilă cu toate iconițele din pachet, cu căutare după nume. */
    private fun grid(a: Activity, app: AppEntry, pack: IconPacks.Pack, done: () -> Unit) {
        val all = IconPacks.allIcons(a, pack.pkg)
        if (all.isEmpty()) { Toast.makeText(a, "This pack lists no icons", Toast.LENGTH_SHORT).show(); return }
        val d = a.resources.displayMetrics.density
        var shown = all
        val box = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding((16 * d).toInt(), (8 * d).toInt(), (16 * d).toInt(), 0) }
        val search = EditText(a).apply { hint = "Search icons (${all.size})"; isSingleLine = true }
        box.addView(search)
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
        box.addView(gv, LinearLayout.LayoutParams(-1, (420 * d).toInt()))
        val dlg = AlertDialog.Builder(a).setTitle(pack.label).setView(box).setNegativeButton("Cancel", null).create()
        gv.setOnItemClickListener { _, _, p, _ ->
            AppRepo.setCustomIcon(a, app, pack.pkg + "|" + shown[p])
            dlg.dismiss(); done()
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
        dlg.show()
    }

    fun rename(a: Activity, app: AppEntry, done: () -> Unit) {
        val d = a.resources.displayMetrics.density
        val input = EditText(a).apply { setText(app.label); setSelection(text.length); isSingleLine = true }
        AlertDialog.Builder(a)
            .setTitle("Rename")
            .setMessage("Original name: ${app.originalLabel}")
            .setView(LinearLayout(a).apply { setPadding((20 * d).toInt(), 0, (20 * d).toInt(), 0); addView(input, LinearLayout.LayoutParams(-1, -2)) })
            .setPositiveButton("Save") { _, _ -> AppRepo.rename(a, app, input.text.toString()); done() }
            .setNeutralButton("Reset") { _, _ -> AppRepo.rename(a, app, null); done() }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
