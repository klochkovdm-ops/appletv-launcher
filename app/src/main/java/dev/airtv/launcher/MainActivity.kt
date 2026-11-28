package dev.airtv.launcher

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.LinearGradient
import android.graphics.drawable.Drawable
import android.view.KeyEvent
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
    private lateinit var backdrop: Ambient
    private lateinit var heroIcon: ImageView
    private lateinit var updateButton: TextView
    private lateinit var settingsButton: TextView
    private val hidden get() = prefs.getStringSet("hidden",emptySet())!!.toSet()
    private val tiles = mutableListOf<View>()
    private var moving: String? = null
    private lateinit var hero: TextView
    private lateinit var subtitle: TextView
    private lateinit var clock: TextView
    private lateinit var scroll: ScrollView
    private var selected = ""
    private val prefs by lazy { getSharedPreferences("airtv",0) }
    private var checked = false
    private val updater by lazy { Updater(this) }
    private val handler = Handler(Looper.getMainLooper())
    private val tick = object: Runnable {
        override fun run() {
            clock.text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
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
        val saved=prefs.getString("order","")!!.split("|")
        return found.values.sortedWith(compareBy<App>{ val i=saved.indexOf(it.pkg); if(i<0) Int.MAX_VALUE else i }.thenComparator { a,b -> compareValuesBy(a,b,{ val i=order.indexOf(it.title.lowercase(Locale.ROOT)); if(i<0) 99 else i },{it.title.lowercase(Locale.ROOT)}) })
        /* return found.values.sortedWith(compareBy<App>{ val i=order.indexOf(it.title.lowercase(Locale.ROOT)); if(i<0) 99 else i }.thenBy{it.title.lowercase(Locale.ROOT)}) */
    }
    private inner class Ambient: View(this@MainActivity){
        var tint=c("#354B73")
        private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(canvas:Canvas){
            val w=width.toFloat();val h=height.toFloat()
            if(w<=0||h<=0)return
            paint.shader=LinearGradient(0f,0f,w,h,intArrayOf(c("#202B40"),c("#111827"),c("#080C15")),null,Shader.TileMode.CLAMP)
            canvas.drawRect(0f,0f,w,h,paint)
            paint.shader=RadialGradient(w*.76f,h*.12f,w*.65f,intArrayOf(tint,Color.TRANSPARENT),null,Shader.TileMode.CLAMP)
            canvas.drawRect(0f,0f,w,h,paint)
            paint.shader=null
        }
    }
    private fun pill(text:String, action:()->Unit)=label(text,14).apply{
        id=View.generateViewId();gravity=Gravity.CENTER;setPadding(dp(16),0,dp(16),0);isFocusable=true;isClickable=true
        background=bg(c("#445063"),c("#293447"),24)
        setOnFocusChangeListener{_,f->background=bg(if(f)Color.WHITE else c("#445063"),if(f)c("#DDE6F2") else c("#293447"),24);setTextColor(if(f)c("#101827") else Color.WHITE);animate().scaleX(if(f)1.05f else 1f).scaleY(if(f)1.05f else 1f).setDuration(140).start()}
        setOnClickListener{action()}
    }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        window.decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        val frame=FrameLayout(this)
        backdrop=Ambient();frame.addView(backdrop,FrameLayout.LayoutParams(-1,-1))
        val root=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(40),dp(14),dp(40),dp(12));clipChildren=false;clipToPadding=false}
        val bar=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL;clipChildren=false}
        bar.addView(label("AirTV",24).apply{typeface=Typeface.create("sans-serif-medium",0)},LinearLayout.LayoutParams(0,dp(44),1f))
        updateButton=pill("Обновить · "+packageManager.getPackageInfo(packageName,0).versionName){updater.check(true)}
        settingsButton=pill("Настройки"){controls()}
        bar.addView(updateButton,LinearLayout.LayoutParams(-2,dp(38)).apply{marginEnd=dp(12)})
        bar.addView(settingsButton,LinearLayout.LayoutParams(-2,dp(38)).apply{marginEnd=dp(20)})
        clock=label("",18,c("#D5DDEA"));bar.addView(clock)
        root.addView(bar,LinearLayout.LayoutParams(-1,dp(50)))
        scroll=ScrollView(this).apply{isVerticalScrollBarEnabled=false;clipToPadding=false;clipChildren=false}
        val content=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;clipChildren=false;clipToPadding=false}
        shelf=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;setPadding(dp(12),0,dp(20),0)}
        val words=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER_VERTICAL}
        subtitle=label("ДОМА",13,c("#AABBD3")).apply{letterSpacing=.18f}
        hero=label("AirTV",42).apply{typeface=Typeface.create("sans-serif-light",0);maxLines=1}
        words.addView(subtitle);words.addView(hero)
        words.addView(label("OK — открыть   ·   Удержание OK — изменить",13,c("#AABBD3")))
        shelf.addView(words,LinearLayout.LayoutParams(0,-1,1f))
        heroIcon=ImageView(this).apply{scaleType=ImageView.ScaleType.FIT_CENTER;alpha=.95f}
        shelf.addView(heroIcon,LinearLayout.LayoutParams(dp(160),dp(110)))
        content.addView(shelf,LinearLayout.LayoutParams(-1,(resources.displayMetrics.heightPixels*.23f).toInt().coerceAtLeast(dp(100))))
        grid=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;clipChildren=false;clipToPadding=false}
        content.addView(grid);scroll.addView(content);root.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        frame.addView(root,FrameLayout.LayoutParams(-1,-1));setContentView(frame)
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
        selected=app.pkg;hero.text=app.title
        subtitle.text=if(moving==null)"ПРИЛОЖЕНИЯ" else "ПЕРЕМЕЩЕНИЕ"
        val (a,b)=palette(app)
        backdrop.tint=Color.rgb((Color.red(a)*.45).toInt(),(Color.green(a)*.45).toInt(),(Color.blue(a)*.45).toInt())
        backdrop.invalidate()
        try{heroIcon.setImageDrawable(packageManager.getApplicationIcon(app.pkg))}catch(_:Exception){heroIcon.setImageDrawable(null)}
    }
    private fun tile(app:App,width:Int):View{
        val h=(width*.60f).toInt()
        val box=LinearLayout(this).apply{id=View.generateViewId();orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER;isFocusable=true;isClickable=true;clipChildren=false;clipToPadding=false}
        val (a,b)=palette(app)
        val card=FrameLayout(this).apply{background=bg(a,b,14);clipToOutline=true}
        val icon=ImageView(this).apply{scaleType=ImageView.ScaleType.FIT_CENTER;try{setImageDrawable(packageManager.getApplicationIcon(app.pkg))}catch(_:Exception){setImageResource(android.R.drawable.sym_def_app_icon)}}
        val banner=try{packageManager.getApplicationBanner(app.pkg)}catch(_:Exception){null}
        if(banner!=null){
            val image=ImageView(this).apply{setImageDrawable(banner);scaleType=ImageView.ScaleType.FIT_CENTER;setPadding(dp(5),dp(5),dp(5),dp(5))}
            card.addView(image,FrameLayout.LayoutParams(-1,-1))
        }else{
            card.addView(icon,FrameLayout.LayoutParams((h*.68).toInt(),(h*.68).toInt(),Gravity.CENTER))
        }
        val shine=View(this).apply{background=GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,intArrayOf(0x25FFFFFF,0x00FFFFFF,0x15000000))}
        card.addView(shine,FrameLayout.LayoutParams(-1,-1))
        val border=View(this)
        card.addView(border,FrameLayout.LayoutParams(-1,-1))
        box.addView(card,LinearLayout.LayoutParams(width,h))
        val title=label(app.title,13).apply{gravity=Gravity.CENTER;maxLines=1;ellipsize=android.text.TextUtils.TruncateAt.END;alpha=0f}
        box.addView(title,LinearLayout.LayoutParams(width,dp(25)))
        box.setOnFocusChangeListener{_,f->
            card.animate().scaleX(if(f)1.09f else 1f).scaleY(if(f)1.09f else 1f).setDuration(160).start()
            card.elevation=if(f)dp(15).toFloat() else dp(2).toFloat()
            box.translationZ=if(f)dp(16).toFloat() else 0f
            border.background=GradientDrawable().apply{cornerRadius=dp(14).toFloat();setColor(Color.TRANSPARENT);setStroke(dp(if(f)2 else 1),if(f)Color.WHITE else 0x22FFFFFF)}
            title.alpha=if(f)1f else 0f
            if(f)focusApp(app)
        }
        box.setOnClickListener{if(moving!=null){moving=null;refreshGrid()}else try{startActivity(app.intent)}catch(_:Exception){Toast.makeText(this,"Не удалось открыть приложение",Toast.LENGTH_SHORT).show()}}
        box.setOnLongClickListener{
            AlertDialog.Builder(this).setTitle(app.title).setItems(arrayOf("Переместить","Скрыть","Настройки приложения")){_,i->
                when(i){0->{moving=app.pkg;focusApp(app);Toast.makeText(this,"Стрелки — переместить, OK — сохранить",Toast.LENGTH_LONG).show()}
                    1->{prefs.edit().putStringSet("hidden",hidden+app.pkg).apply();refreshGrid()}
                    2->openSettings(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:"+app.pkg)))}
            }.show();true
        }
        box.setOnKeyListener{_,key,event->
            if(moving==app.pkg && event.action==KeyEvent.ACTION_DOWN && key in listOf(KeyEvent.KEYCODE_DPAD_LEFT,KeyEvent.KEYCODE_DPAD_RIGHT,KeyEvent.KEYCODE_DPAD_UP,KeyEvent.KEYCODE_DPAD_DOWN)){
                val list=apps().filter{it.pkg !in hidden}.map{it.pkg}.toMutableList();val old=list.indexOf(app.pkg)
                val delta=when(key){KeyEvent.KEYCODE_DPAD_LEFT->-1;KeyEvent.KEYCODE_DPAD_RIGHT->1;KeyEvent.KEYCODE_DPAD_UP->-5;else->5}
                if(old>=0){list.removeAt(old);list.add((old+delta).coerceIn(0,list.size),app.pkg);prefs.edit().putString("order",list.joinToString("|")).apply();refreshGrid()};true
            }else false
        }
        return box
    }
    private fun openSettings(intent:Intent){try{startActivity(intent)}catch(_:Exception){Toast.makeText(this,"Недоступно на этой приставке",Toast.LENGTH_SHORT).show()}}
    private fun controls(){
        val names=arrayOf("Показать скрытые приложения","Wi-Fi","Bluetooth","Звук","Настройки приставки")
        val actions=arrayOf(android.provider.Settings.ACTION_WIFI_SETTINGS,android.provider.Settings.ACTION_BLUETOOTH_SETTINGS,android.provider.Settings.ACTION_SOUND_SETTINGS,android.provider.Settings.ACTION_SETTINGS)
        AlertDialog.Builder(this).setTitle("Пункт управления").setItems(names){_,i->if(i==0){prefs.edit().remove("hidden").apply();refreshGrid()} else openSettings(Intent(actions[i-1]))}.setNegativeButton("Закрыть",null).show()
    }
    override fun onResume(){
        super.onResume()
        refreshGrid()
        if(!checked){checked=true;updater.check(false)}
        handler.removeCallbacks(tick);tick.run()
    }
    private fun refreshGrid(){
        grid.removeAllViews()
        tiles.clear()
        val available=apps().filter{it.pkg !in hidden}
        val width=((resources.displayMetrics.widthPixels-dp(80)-dp(16)*5)/5).coerceAtLeast(dp(60))
        var first:View?=null
        var restore:View?=null
        for(start in available.indices step 5){
            val row=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.START;clipChildren=false;clipToPadding=false;setPadding(0,dp(5),0,dp(7))}
            for(app in available.subList(start,minOf(start+5,available.size))){
                val view=tile(app,width)
                tiles.add(view)
                row.addView(view,LinearLayout.LayoutParams(width,-2).apply{setMargins(dp(8),0,dp(8),0)})
                if(first==null)first=view
                if(app.pkg==selected)restore=view
            }
            grid.addView(row)
        }
        for((i,v) in tiles.withIndex()){v.nextFocusUpId=if(i<5) (if(i<3)updateButton.id else settingsButton.id) else tiles[i-5].id;v.nextFocusDownId=tiles.getOrNull(i+5)?.id?:v.id;v.nextFocusLeftId=if(i%5>0)tiles[i-1].id else v.id;v.nextFocusRightId=if(i%5<4)tiles.getOrNull(i+1)?.id?:v.id else v.id}
        updateButton.nextFocusDownId=tiles.firstOrNull()?.id?:settingsButton.id
        settingsButton.nextFocusDownId=tiles.getOrNull(4)?.id?:updateButton.nextFocusDownId
        updateButton.nextFocusRightId=settingsButton.id;settingsButton.nextFocusLeftId=updateButton.id
        (restore?:first?:updateButton).requestFocus()
    }
    override fun onPause(){handler.removeCallbacks(tick);super.onPause()}
}
