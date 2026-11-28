package dev.airtv.launcher

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {
    private fun dp(n: Int) = (resources.displayMetrics.density*n).toInt()
    private lateinit var grid: LinearLayout
    private lateinit var shelf: LinearLayout
    private lateinit var hero: TextView
    private lateinit var subtitle: TextView
    private lateinit var clock: TextView
    private lateinit var scroll: ScrollView
    private var selected = ""
    private val handler = Handler(Looper.getMainLooper())
    private val tick = object: Runnable {
        override fun run() {
            clock.text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date()) + "   ⚙"
            handler.postDelayed(this,30000)
        }
    }
    private fun label(s: String, size: Int, color: Int = Color.WHITE) = TextView(this).apply {
        text=s; textSize=size.toFloat(); setTextColor(color); gravity=Gravity.CENTER_VERTICAL
        typeface=Typeface.create("sans-serif",Typeface.NORMAL)
    }
    private fun bg(a: Int,b: Int,r: Int=12) = GradientDrawable(GradientDrawable.Orientation.TL_BR,intArrayOf(a,b)).apply { cornerRadius=dp(r).toFloat() }
    private fun c(s:String)=Color.parseColor(s)
    private data class App(val pkg:String,val title:String,val intent:Intent)
    private fun apps():List<App>{
        val found=linkedMapOf<String,App>()
        for(category in listOf(Intent.CATEGORY_LEANBACK_LAUNCHER,Intent.CATEGORY_LAUNCHER)){
            for(info in packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(category),0)){
                val pkg=info.activityInfo.packageName
                if(pkg==packageName || found.containsKey(pkg)) continue
                found[pkg]=App(pkg,info.loadLabel(packageManager).toString(),Intent(Intent.ACTION_MAIN).addCategory(category).setClassName(pkg,info.activityInfo.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
        val order=listOf("lampa","lampan tv","youtube","rutube","яндекс")
        return found.values.sortedWith(compareBy<App>{ val i=order.indexOf(it.title.lowercase(Locale.ROOT)); if(i<0) 99 else i }.thenBy{it.title.lowercase(Locale.ROOT)})
    }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        window.decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        scroll=ScrollView(this).apply { isFillViewport=true; isVerticalScrollBarEnabled=false; clipToPadding=false }
        val root=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(36),dp(16),dp(36),dp(24)); background=bg(c("#24262D"),c("#101116"),0); clipChildren=false; clipToPadding=false }
        clock=label("",18).apply { gravity=Gravity.END or Gravity.CENTER_VERTICAL; isFocusable=true; setOnClickListener{controls()} }
        root.addView(clock,LinearLayout.LayoutParams(-1,dp(36)))
        shelf=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; gravity=Gravity.CENTER_VERTICAL; setPadding(dp(28),0,dp(28),0); background=bg(c("#353842"),c("#1A1C22"),16) }
        hero=label("AirTV",40).apply { typeface=Typeface.create("sans-serif-medium",0) }
        subtitle=label("Выберите приложение",16,c("#D1D2D7"))
        shelf.addView(hero); shelf.addView(subtitle)
        root.addView(shelf,LinearLayout.LayoutParams(-1,dp(142)).apply{bottomMargin=dp(22)})
        grid=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; clipChildren=false; clipToPadding=false }
        root.addView(grid)
        scroll.addView(root); setContentView(scroll)
    }
    private fun palette(app:App):Pair<Int,Int>{
        val s=app.title.lowercase(Locale.ROOT)
        return when {
            s.contains("youtube")->c("#F7F7F7") to c("#DADDE2")
            s=="lampa"->c("#263849") to c("#101820")
            s.contains("lampan")->c("#256E65") to c("#143B38")
            s.contains("rutube")->c("#172B54") to c("#080D1D")
            s.contains("vlc")->c("#F69A25") to c("#C35A0C")
            s.contains("torr")->c("#255E83") to c("#16334E")
            s.contains("rustore")->c("#285CDB") to c("#183599")
            s.contains("яндекс")->c("#F5F5F5") to c("#D5D5D5")
            else->c("#424650") to c("#24262D")
        }
    }
    private fun focusApp(app:App){
        selected=app.pkg
        hero.text=app.title
        subtitle.text="Нажмите OK, чтобы открыть"
        val (a,b)=palette(app)
        shelf.background=bg(a,b,16)
        val light=app.title.lowercase(Locale.ROOT).let{it.contains("youtube")||it.contains("яндекс")}
        hero.setTextColor(if(light)c("#15171A") else Color.WHITE)
        subtitle.setTextColor(if(light)c("#40434A") else c("#D1D2D7"))
    }
    private fun tile(app:App,width:Int):View{
        val h=(width*0.56f).toInt()
        val box=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; gravity=Gravity.CENTER; isFocusable=true; clipChildren=false; clipToPadding=false }
        val (a,b)=palette(app)
        val card=FrameLayout(this).apply { background=bg(a,b); clipToOutline=true }
        val image=ImageView(this).apply {
            scaleType=ImageView.ScaleType.FIT_CENTER
            val banner=try{packageManager.getApplicationBanner(app.pkg)}catch(_:Exception){null}
            if(banner!=null){setImageDrawable(banner);scaleType=ImageView.ScaleType.CENTER_CROP}
            else { try{setImageDrawable(packageManager.getApplicationIcon(app.pkg))}catch(_:Exception){setImageResource(android.R.drawable.sym_def_app_icon)}; val padding=(h*0.12f).toInt();setPadding(padding,padding,padding,padding) }
        }
        card.addView(image,FrameLayout.LayoutParams(-1,-1))
        box.addView(card,LinearLayout.LayoutParams(width,h))
        val title=label(app.title,13,c("#C9CAD0")).apply{gravity=Gravity.CENTER;maxLines=1;ellipsize=android.text.TextUtils.TruncateAt.END}
        box.addView(title,LinearLayout.LayoutParams(width,dp(28)))
        box.setOnFocusChangeListener{_,focused->
            card.animate().scaleX(if(focused)1.075f else 1f).scaleY(if(focused)1.075f else 1f).setDuration(150).start()
            card.elevation=if(focused)dp(12).toFloat() else 0f
            title.setTextColor(if(focused)Color.WHITE else c("#C9CAD0"))
            if(focused)focusApp(app)
        }
        box.setOnClickListener{try{startActivity(app.intent)}catch(_:Exception){Toast.makeText(this,"Не удалось открыть приложение",Toast.LENGTH_SHORT).show()}}
        box.setOnLongClickListener{openSettings(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:${app.pkg}")));true}
        return box
    }
    private fun openSettings(intent:Intent){try{startActivity(intent)}catch(_:Exception){Toast.makeText(this,"Недоступно на этой приставке",Toast.LENGTH_SHORT).show()}}
    private fun controls(){
        val names=arrayOf("Wi-Fi","Bluetooth","Звук","Настройки приставки")
        val actions=arrayOf(android.provider.Settings.ACTION_WIFI_SETTINGS,android.provider.Settings.ACTION_BLUETOOTH_SETTINGS,android.provider.Settings.ACTION_SOUND_SETTINGS,android.provider.Settings.ACTION_SETTINGS)
        AlertDialog.Builder(this).setTitle("Пункт управления").setItems(names){_,i->openSettings(Intent(actions[i]))}.setNegativeButton("Закрыть",null).show()
    }
    override fun onResume(){
        super.onResume()
        grid.removeAllViews()
        val available=apps()
        val width=((resources.displayMetrics.widthPixels-dp(72)-dp(16)*5)/5).coerceAtLeast(dp(60))
        var first:View?=null
        var restore:View?=null
        for(start in available.indices step 5){
            val row=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.START;clipChildren=false;clipToPadding=false;setPadding(0,dp(5),0,dp(7))}
            for(app in available.subList(start,minOf(start+5,available.size))){
                val view=tile(app,width)
                row.addView(view,LinearLayout.LayoutParams(width,-2).apply{setMargins(dp(8),0,dp(8),0)})
                if(first==null)first=view
                if(app.pkg==selected)restore=view
            }
            grid.addView(row)
        }
        (restore?:first)?.requestFocus()
        handler.removeCallbacks(tick);tick.run()
    }
    override fun onPause(){handler.removeCallbacks(tick);super.onPause()}
}
