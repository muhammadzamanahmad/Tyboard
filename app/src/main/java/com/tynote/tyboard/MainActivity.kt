package com.tynote.tyboard

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import com.google.android.material.appbar.MaterialToolbar
import com.tynote.tyboard.data.Screen
import com.tynote.tyboard.ui.AboutFragment
import com.tynote.tyboard.ui.DashboardFragment
import com.tynote.tyboard.ui.DictionaryFragment
import com.tynote.tyboard.ui.PrefScreenFragment
import com.tynote.tyboard.ui.StoreFragment
import com.tynote.tyboard.ui.ShortcutsFragment
import com.tynote.tyboard.ui.ThemeFragment
import com.tynote.tyboard.ui.ToolbarFragment

/** Hosts the settings dashboard and all settings screens. */
class MainActivity : AppCompatActivity() {

    private lateinit var toolbar: MaterialToolbar
    private val containerId = View.generateViewId()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        toolbar = MaterialToolbar(this)
        toolbar.title = "Tyboard"
        root.addView(toolbar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dpi(56)))
        val container = FrameLayout(this)
        container.id = containerId
        root.addView(container, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            insets
        }

        setSupportActionBar(toolbar)
        supportFragmentManager.addOnBackStackChangedListener { updateUp() }

        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction().replace(containerId, DashboardFragment()).commit()
            val target = intent.getStringExtra("screen")
            if (target != null) navigate(target, null)
        }
        updateUp()
    }

    private fun updateUp() {
        supportActionBar?.setDisplayHomeAsUpEnabled(supportFragmentManager.backStackEntryCount > 0)
    }

    override fun onSupportNavigateUp(): Boolean {
        if (supportFragmentManager.backStackEntryCount > 0) {
            supportFragmentManager.popBackStack()
            return true
        }
        return super.onSupportNavigateUp()
    }

    fun setScreenTitle(title: String) {
        supportActionBar?.title = title
    }

    fun push(fragment: Fragment) {
        supportFragmentManager.beginTransaction()
            .setCustomAnimations(android.R.anim.fade_in, android.R.anim.fade_out, android.R.anim.fade_in, android.R.anim.fade_out)
            .replace(containerId, fragment)
            .addToBackStack(null)
            .commit()
    }

    /** Opens a screen by destination id; [focusKey] scrolls to one setting. */
    fun navigate(dest: String, focusKey: String?) {
        when {
            dest == "themes" -> push(ThemeFragment())
            dest == "store" -> push(StoreFragment())
            dest == "dictionary" -> push(DictionaryFragment())
            dest == "shortcuts" -> push(ShortcutsFragment())
            dest == "toolbar" -> push(ToolbarFragment())
            dest == "about" -> push(AboutFragment())
            dest.startsWith("screen:") -> {
                val s = runCatching { Screen.valueOf(dest.removePrefix("screen:")) }.getOrNull() ?: return
                push(PrefScreenFragment.create(s, focusKey))
            }
        }
    }
}
