package dev.airtv.launcher

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {
    private val density by lazy { resources.displayMetrics.density }
    private fun dp(n: Int) = (density * n).toInt()
    private lateinit var grid: LinearLayout
    private lateinit var clock: TextView
    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            clock.text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
            handler.postDelayed(this, 30_000L)
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(40), dp(24), dp(40), dp(16))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(19, 28, 49), Color.rgb(4, 8, 19)))
        }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        top.addView(text("AirTV", 28).apply { setTypeface(null, 1) }, LinearLayout.LayoutParams(0, dp(56), 1f))
        clock = text("", 22).apply { gravity = Gravity.RIGHT or Gravity.CENTER_VERTICAL }
        top.addView(clock, LinearLayout.LayoutParams(dp(130), dp(56)))
        root.addView(top)
        root.addView(text("Ваши приложения", 24).apply { setPadding(0, dp(20), 0, dp(16)) })
        val scroll = ScrollView(this)
        grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(grid)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(text("OK — открыть  •  Удерживайте OK — настройки приложения", 13, Color.LTGRAY))
        setContentView(root)
    }
    private fun text(value: String, size: Int, color: Int = Color.WHITE) =
        TextView(this).apply { text = value; textSize = size.toFloat(); setTextColor(color); gravity = Gravity.CENTER_VERTICAL }
    private fun round(color: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(18).toFloat() }
    private data class App(val pkg: String, val title: String, val intent: Intent)
    private fun apps(): List<App> {
        val pm = packageManager
        val found = linkedMapOf<String, App>()
        for (category in listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)) {
            val query = Intent(Intent.ACTION_MAIN).addCategory(category)
            for (info in pm.queryIntentActivities(query, 0)) {
                val pkg = info.activityInfo.packageName
                if (pkg == packageName || found.containsKey(pkg)) continue
                val intent = Intent(Intent.ACTION_MAIN).addCategory(category)
                    .setClassName(pkg, info.activityInfo.name)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                found[pkg] = App(pkg, info.loadLabel(pm).toString(), intent)
            }
        }
        return found.values.sortedBy { it.title.lowercase(Locale.getDefault()) }
    }
    private fun tile(app: App): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            isFocusable = true
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = round(Color.rgb(30, 43, 69))
        }
        val image = ImageView(this).apply {
            try { setImageDrawable(packageManager.getApplicationIcon(app.pkg)) }
            catch (_: PackageManager.NameNotFoundException) { setImageResource(android.R.drawable.sym_def_app_icon) }
        }
        box.addView(image, LinearLayout.LayoutParams(dp(64), dp(64)))
        box.addView(text(app.title, 13).apply {
            gravity = Gravity.CENTER
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(-1, dp(40)))
        box.setOnFocusChangeListener { view, focused ->
            view.animate().scaleX(if (focused) 1.08f else 1f)
                .scaleY(if (focused) 1.08f else 1f).setDuration(130).start()
            view.background = round(if (focused) Color.rgb(76, 110, 170) else Color.rgb(30, 43, 69))
            view.elevation = if (focused) dp(14).toFloat() else 0f
        }
        box.setOnClickListener {
            try { startActivity(app.intent) }
            catch (_: Exception) { Toast.makeText(this, "Не удалось открыть приложение", Toast.LENGTH_SHORT).show() }
        }
        box.setOnLongClickListener {
            try {
                startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.parse("package:${app.pkg}")))
            } catch (_: Exception) {
                Toast.makeText(this, "Настройки недоступны", Toast.LENGTH_SHORT).show()
            }
            true
        }
        return box
    }
    override fun onResume() {
        super.onResume()
        grid.removeAllViews()
        val available = apps()
        if (available.isEmpty()) {
            grid.addView(text("Приложения не найдены", 20))
        } else {
            var first: View? = null
            for (start in available.indices step 5) {
                val row = LinearLayout(this).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    setPadding(0, dp(10), 0, dp(10))
                }
                for (app in available.subList(start, minOf(start + 5, available.size))) {
                    val view = tile(app)
                    row.addView(view, LinearLayout.LayoutParams(dp(165), dp(125)).apply {
                        setMargins(dp(8), 0, dp(8), 0)
                    })
                    if (first == null) first = view
                }
                grid.addView(row)
            }
            first?.requestFocus()
        }
        handler.removeCallbacks(tick)
        tick.run()
    }
    override fun onPause() {
        handler.removeCallbacks(tick)
        super.onPause()
    }
}
