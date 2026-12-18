package com.tynote.tyboard.ui

import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.tynote.tyboard.data.K
import com.tynote.tyboard.dpi
import com.tynote.tyboard.ime.Themes
import com.tynote.tyboard.net.Http
import com.tynote.tyboard.store.Pack
import com.tynote.tyboard.store.PackStore

/**
 * Online theme and layout store. Packs are plain JSON data fetched from a public store index
 * (by default the `store/index.json` file of the Tyboard GitHub repository). They are installed into
 * Tyboard's private storage and applied inside Tyboard itself.
 */
class StoreFragment : BaseScreen() {
    override val screenTitle = "Theme & layout store"

    private enum class Tab(val label: String) { BROWSE("Browse"), INSTALLED("Installed"), FAVOURITES("Favourites"), RECENT("Recent") }

    private var tab = Tab.BROWSE
    private lateinit var tabsRow: LinearLayout
    private lateinit var status: TextView
    private lateinit var list: LinearLayout
    private var loading = false
    private var error: String? = null

    override fun build() {
        val ctx = requireContext()
        add(
            Ui.body(
                ctx,
                "Themes and layouts here are small data files with no code. Browsing downloads a public list from GitHub " +
                    "(GitHub can see your IP address; nothing else about you is sent). Everything you install is stored on this device.",
                13f
            ), 8
        )
        tabsRow = Ui.horizontal(ctx)
        add(tabsRow, 12)
        status = Ui.body(ctx, "")
        add(status, 8)
        list = Ui.vertical(ctx)
        add(list, 4)

        val urlBox = Ui.input(ctx, "Install from a pack URL (https://…/pack.json)")
        add(urlBox, 20)
        add(Ui.button(ctx, "Install from URL", false) {
            val u = urlBox.text.toString().trim()
            if (u.isEmpty()) {
                toast("Paste the address of a pack file")
                return@button
            }
            toast("Downloading…")
            Http.async({
                val p = PackStore.fetchOne(u)
                PackStore.install(ctx.applicationContext, p)
                p
            }) { r ->
                if (!isAdded) return@async
                r.onSuccess {
                    urlBox.setText("")
                    toast("Installed ${it.name}")
                    refresh()
                }.onFailure { toast("Couldn't install: ${message(it)}") }
            }
        }, 6)

        buildTabs()
        if (cache.isEmpty()) loadIndex() else refresh()
    }

    private fun buildTabs() {
        val ctx = requireContext()
        tabsRow.removeAllViews()
        for (t in Tab.values()) {
            val b = Ui.button(ctx, t.label, t == tab) {
                tab = t
                buildTabs()
                refresh()
            }
            b.insetTop = 0
            b.insetBottom = 0
            b.setPadding(ctx.dpi(6), 0, ctx.dpi(6), 0)
            tabsRow.addView(b, LinearLayout.LayoutParams(0, ctx.dpi(40), 1f))
        }
    }

    private fun message(e: Throwable): String = when (e) {
        is java.net.UnknownHostException, is java.net.ConnectException -> "No internet connection"
        is java.net.SocketTimeoutException -> "The store timed out"
        else -> e.message ?: "unknown error"
    }

    private fun storeUrl(): String = settings.str(K.STORE_URL).trim().ifEmpty { DEFAULT_URL }

    private fun loadIndex() {
        if (loading) return
        loading = true
        error = null
        refresh()
        val url = storeUrl()
        Http.async({ PackStore.fetchIndex(url) }) { r ->
            loading = false
            if (!isAdded) return@async
            r.onSuccess {
                cache = it
                error = null
            }.onFailure { error = message(it) }
            refresh()
        }
    }

    private fun packsForTab(): List<Pack> {
        val installed = PackStore.installed()
        fun byIds(ids: List<String>): List<Pack> = ids.mapNotNull { id -> installed.firstOrNull { it.id == id } ?: cache.firstOrNull { it.id == id } }
        return when (tab) {
            Tab.BROWSE -> cache
            Tab.INSTALLED -> installed
            Tab.FAVOURITES -> byIds(settings.csv(K.STORE_FAVS, ""))
            Tab.RECENT -> byIds(settings.csv(K.STORE_RECENT, ""))
        }
    }

    private fun refresh() {
        val ctx = requireContext()
        list.removeAllViews()
        val packs = packsForTab()
        status.text = when {
            tab == Tab.BROWSE && loading -> "Loading the store…"
            tab == Tab.BROWSE && error != null -> "Couldn't load the store: $error"
            tab == Tab.BROWSE && packs.isEmpty() -> "The store is empty."
            packs.isEmpty() -> when (tab) {
                Tab.INSTALLED -> "Nothing installed yet. Browse the store to add themes and layouts."
                Tab.FAVOURITES -> "Tap ♡ on a theme or layout to keep it here."
                else -> "Packs you install appear here."
            }
            else -> ""
        }
        if (tab == Tab.BROWSE && !loading) {
            list.addView(Ui.button(ctx, "Refresh store", false) { loadIndex() }, Ui.lp(top = 4, context = ctx))
        }
        for (p in packs) list.addView(card(p), Ui.lp(top = 10, context = ctx))
    }

    private fun card(p: Pack): View {
        val ctx = requireContext()
        val card = Ui.card(ctx)
        val head = Ui.horizontal(ctx)
        val titles = Ui.vertical(ctx)
        titles.addView(Ui.title(ctx, p.name, 16f))
        titles.addView(Ui.body(ctx, "${if (p.isTheme) "Theme" else "Layout"} · by ${p.author}", 12f))
        head.addView(titles, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val favs = settings.csv(K.STORE_FAVS, "")
        val fav = Ui.button(ctx, if (favs.contains(p.id)) "♥" else "♡", false) {
            val cur = settings.csv(K.STORE_FAVS, "").toMutableList()
            if (cur.contains(p.id)) cur.remove(p.id) else cur.add(0, p.id)
            settings.putStr(K.STORE_FAVS, cur.joinToString(","))
            refresh()
        }
        fav.minWidth = ctx.dpi(52)
        head.addView(fav)
        card.addView(head)
        if (p.description.isNotEmpty()) card.addView(Ui.body(ctx, p.description, 13f), Ui.lp(top = 4, context = ctx))

        if (p.isTheme) {
            val pv = ThemePreviewView(ctx)
            pv.corner = p.corner.toFloat()
            pv.style = p.keyStyle
            pv.border = p.border
            pv.opacity = p.opacity
            pv.font = Themes.typeface(p.font)
            pv.theme = Themes.fromColors(Themes.build(Themes.presetById("indigo"), p.dark), p.background, p.key, p.text, p.accent, p.dark)
            card.addView(pv, Ui.lp(h = ctx.dpi(150), top = 8, context = ctx))
        } else {
            val tv = TextView(ctx)
            tv.typeface = android.graphics.Typeface.MONOSPACE
            tv.textSize = 15f
            tv.setTextColor(Ui.onSurface(ctx))
            tv.text = p.rows.joinToString("\n") { it.toCharArray().joinToString(" ") }
            tv.gravity = android.view.Gravity.CENTER
            tv.background = Ui.rounded(Ui.color(ctx, com.google.android.material.R.attr.colorSurfaceContainerLowest, 0xFFFFFFFF.toInt()), 12f, ctx)
            tv.setPadding(ctx.dpi(8), ctx.dpi(10), ctx.dpi(8), ctx.dpi(10))
            card.addView(tv, Ui.lp(top = 8, context = ctx))
        }

        val actions = Ui.horizontal(ctx)
        val installed = PackStore.isInstalled(p.id)
        if (!installed) {
            val b = Ui.button(ctx, "Install") {}
            b.setOnClickListener {
                b.isEnabled = false
                b.text = "Installing…"
                Http.async({ PackStore.install(ctx.applicationContext, p) }) { r ->
                    if (!isAdded) return@async
                    r.onSuccess { toast("Installed ${p.name}") }.onFailure { toast("Couldn't install: ${message(it)}") }
                    refresh()
                }
            }
            actions.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        } else {
            val applied = settings.str(K.APPLIED_PACK, "") == p.id
            val use = Ui.button(ctx, if (p.isTheme) (if (applied) "Applied ✓" else "Apply") else "Add to my keyboard") {
                if (p.isTheme) {
                    PackStore.apply(ctx.applicationContext, p)
                    toast("${p.name} applied")
                } else {
                    PackStore.enableLayout(ctx.applicationContext, p)
                    toast("${p.name} added. Switch with the globe key or long-press space")
                }
                refresh()
            }
            actions.addView(use, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val un = Ui.button(ctx, "Uninstall", false) {
                Ui.confirm(ctx, "Uninstall ${p.name}?", "It will be removed from this device.", "Uninstall") {
                    PackStore.uninstall(ctx.applicationContext, p)
                    refresh()
                }
            }
            actions.addView(un, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        card.addView(actions, Ui.lp(top = 8, context = ctx))
        return card
    }

    companion object {
        const val DEFAULT_URL = "https://raw.githubusercontent.com/muhammadzamanahmad/Tyboard/main/store/index.json"

        @Volatile
        private var cache: List<Pack> = emptyList()
    }
}
