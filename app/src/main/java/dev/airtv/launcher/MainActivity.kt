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
import android.graphics.RectF
import android.graphics.Path
import android.graphics.drawable.AdaptiveIconDrawable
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
    private lateinit var backdrop: Ambient
    private lateinit var updateButton: TextView
    private lateinit var settingsButton: TextView
    private val hidden get() = prefs.getStringSet("hidden",emptySet())!!.toSet()
    private val tiles = mutableListOf<View>()
    private var moving: String? = null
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
        val order=listOf("youtube","lampa","lampan tv","rutube","google play store","rustore","torserve matrix","vlc")
        val saved=prefs.getString("order","")!!.split("|")
        return found.values.sortedWith(compareBy<App>{ val i=saved.indexOf(it.pkg); if(i<0) Int.MAX_VALUE else i }.thenComparator { a,b -> compareValuesBy(a,b,{ val i=order.indexOf(it.title.lowercase(Locale.ROOT)); if(i<0) 99 else i },{it.title.lowercase(Locale.ROOT)}) })
        /* return found.values.sortedWith(compareBy<App>{ val i=order.indexOf(it.title.lowercase(Locale.ROOT)); if(i<0) 99 else i }.thenBy{it.title.lowercase(Locale.ROOT)}) */
    }
    private inner class Ambient: View(this@MainActivity){
        private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(canvas:Canvas){
            val w=width.toFloat();val h=height.toFloat()
            if(w<=0||h<=0)return
            paint.shader=LinearGradient(0f,0f,w,h,intArrayOf(c("#14151A"),c("#0C0D11"),c("#08090C")),null,Shader.TileMode.CLAMP)
            canvas.drawRect(0f,0f,w,h,paint)
            paint.shader=RadialGradient(w*.76f,h*.12f,w*.65f,intArrayOf(c("#20242B"),0x0020242B),null,Shader.TileMode.CLAMP)
            canvas.drawRect(0f,0f,w,h,paint)
            paint.shader=LinearGradient(0f,h*.2f,w,h,intArrayOf(0x001A1E25,0x301F252E,0x00161A20),null,Shader.TileMode.CLAMP)
            val wave=android.graphics.Path().apply{moveTo(0f,h*.72f);cubicTo(w*.32f,h*.05f,w*.64f,h*.95f,w,h*.35f);lineTo(w,h*.58f);cubicTo(w*.67f,h*1.1f,w*.35f,h*.30f,0f,h*.94f);close()}
            canvas.drawPath(wave,paint)
            paint.shader=null
        }
    }
    private fun pill(text:String, action:()->Unit)=label(text,14).apply{
        id=View.generateViewId();gravity=Gravity.CENTER;setPadding(dp(16),0,dp(16),0);isFocusable=true;isClickable=true
        background=bg(c("#25272D"),c("#1A1C22"),24)
        setOnFocusChangeListener{_,f->background=bg(if(f)Color.WHITE else c("#25272D"),if(f)c("#DDE6F2") else c("#1A1C22"),24);setTextColor(if(f)c("#101827") else Color.WHITE);animate().scaleX(if(f)1.05f else 1f).scaleY(if(f)1.05f else 1f).setDuration(140).start()}
        setOnClickListener{action()}
    }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        window.decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        val frame=FrameLayout(this)
        backdrop=Ambient();frame.addView(backdrop,FrameLayout.LayoutParams(-1,-1))
        val root=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(40),dp(18),dp(40),dp(22));clipChildren=false;clipToPadding=false}
        val bar=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL;clipChildren=false}
        bar.addView(label("AirTV",27).apply{typeface=Typeface.create("sans-serif-medium",0)},LinearLayout.LayoutParams(0,dp(44),1f))
        updateButton=pill("Обновить · v"+packageManager.getPackageInfo(packageName,0).versionName){updater.check(true)}
        settingsButton=pill("Настройки"){controls()}
        bar.addView(updateButton,LinearLayout.LayoutParams(-2,dp(34)).apply{marginEnd=dp(12)})
        bar.addView(settingsButton,LinearLayout.LayoutParams(-2,dp(34)).apply{marginEnd=dp(20)})
        clock=label("",18,c("#D5DDEA"));bar.addView(clock)
        root.addView(bar,LinearLayout.LayoutParams(-1,dp(58)))
        scroll=ScrollView(this).apply{isVerticalScrollBarEnabled=false;clipToPadding=false;clipChildren=false}
        val content=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;clipChildren=false;clipToPadding=false;setPadding(0,dp(8),0,dp(10))}
        grid=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;clipChildren=false;clipToPadding=false}
        content.addView(grid);scroll.addView(content);root.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        frame.addView(root,FrameLayout.LayoutParams(-1,-1));setContentView(frame)
    }
    private fun palette(app:App):Pair<Int,Int>{
        val s=app.title.lowercase(Locale.ROOT)
        return when {
            s.contains("youtube")->c("#161616") to c("#070707")
            s=="lampa"->c("#20262D") to c("#11151A")
            s.contains("lampan")->c("#25695F") to c("#10413C")
            s.contains("rutube")->c("#1C2743") to c("#0B1123")
            s.contains("vlc")->c("#DD851D") to c("#A94A0E")
            s.contains("torr") || s.contains("torserve")->c("#305341") to c("#162F25")
            s.contains("rustore")->c("#315FC5") to c("#17348A")
            app.pkg=="com.android.vending"->c("#22262B") to c("#111418")
            s.contains("галере") || s.contains("gallery")->c("#B58B2D") to c("#775018")
            s.contains("медиа") || s.contains("media player")->c("#365F9A") to c("#20395F")
            else->c("#393C42") to c("#202227")
        }
    }
    private fun displayTitle(app:App):String {
        val t=app.title.lowercase(Locale.ROOT)
        return when {
            t.contains("youtube")->"YouTube"
            t=="lampa"->"LAMPA"
            t.contains("lampan")->"Lampan TV"
            t.contains("rutube")->"RUTUBE"
            app.pkg=="com.android.vending"->"Google Play"
            t.contains("torserve")->"TorServe Matrix"
            t.contains("галере") || t.contains("gallery")->"Галерея"
            t.contains("медиапроигрыватель")->"Медиаплеер"
            else->app.title
        }
    }
    private inner class CardArt(private val app:App):View(this@MainActivity){
        private val p=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val icon:Drawable?=try{packageManager.getApplicationIcon(app.pkg).mutate()}catch(_:Exception){null}
        private val title=displayTitle(app)
        override fun onDraw(canvas:Canvas){
            val w=width.toFloat();val h=height.toFloat()
            if(w<=0f||h<=0f)return
            val youtube=app.title.lowercase(Locale.ROOT).contains("youtube")
            val lampa=app.title.equals("lampa",true)
            val compact=title.length>15
            val size=if(youtube) h*.25f else h*.23f
            p.typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
            p.color=Color.WHITE
            p.textSize=if(compact)h*.19f else h*.22f
            val gap=h*.10f
            val mark=if(youtube) size*1.43f else if(lampa) size*1.1f else h*.36f
            val limit=w*.86f-mark-gap
            if(p.measureText(title)>limit&&limit>0) p.textSize*=limit/p.measureText(title)
            val tw=p.measureText(title)
            val x=(w-mark-gap-tw)/2f
            val cy=h/2f
            if(youtube){
                p.color=c("#FF0033")
                canvas.drawRoundRect(RectF(x,cy-size*.48f,x+mark,cy+size*.48f),size*.22f,size*.22f,p)
                p.color=Color.WHITE
                val path=Path().apply{moveTo(x+mark*.40f,cy-size*.24f);lineTo(x+mark*.40f,cy+size*.24f);lineTo(x+mark*.72f,cy);close()}
                canvas.drawPath(path,p)
            }else if(lampa){
                p.color=Color.WHITE;p.style=Paint.Style.STROKE;p.strokeWidth=size*.075f
                canvas.drawCircle(x+mark*.5f,cy,mark*.45f,p)
                canvas.drawCircle(x+mark*.5f,cy,mark*.31f,p)
                canvas.drawCircle(x+mark*.5f,cy,mark*.16f,p)
                p.style=Paint.Style.FILL
            }else{
                val d=icon
                if(d!=null){
                    val left=x.toInt();val top=(cy-mark/2f).toInt()
                    d.setBounds(left,top,(x+mark).toInt(),(cy+mark/2f).toInt())
                    d.draw(canvas)
                }
            }
            p.color=Color.WHITE
            canvas.drawText(title,x+mark+gap,cy-(p.ascent()+p.descent())/2f,p)
        }
    }
    private inner class FocusHalo:View(this@MainActivity){
        private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(canvas:Canvas){
            val r=dp(12).toFloat()
            val bounds=RectF(dp(7).toFloat(),dp(7).toFloat(),width-dp(7).toFloat(),height-dp(7).toFloat())
            paint.style=Paint.Style.STROKE
            for(i in 6 downTo 1){
                paint.strokeWidth=dp(i*2).toFloat()
                paint.color=Color.argb(4+(6-i)*5,170,201,255)
                canvas.drawRoundRect(bounds,r,r,paint)
            }
        }
    }
    private fun focusApp(app:App){ selected=app.pkg }
    private fun tile(app:App,width:Int,h:Int):View{
        val box=FrameLayout(this).apply{
            id=View.generateViewId();isFocusable=true;isClickable=true;clipChildren=false;clipToPadding=false
        }
        val (a,b)=palette(app)
        val halo=FocusHalo().apply{alpha=0f}
        box.addView(halo,FrameLayout.LayoutParams(width+dp(14),h+dp(14),Gravity.CENTER))
        val card=FrameLayout(this).apply{
            background=bg(a,b,12);clipToOutline=true;elevation=dp(5).toFloat()
        }
        card.addView(CardArt(app),FrameLayout.LayoutParams(-1,-1))
        val border=View(this)
        card.addView(border,FrameLayout.LayoutParams(-1,-1))
        box.addView(card,FrameLayout.LayoutParams(width,h,Gravity.CENTER))
        box.contentDescription=app.title
        fun stroke(f:Boolean)=GradientDrawable().apply{
            cornerRadius=dp(12).toFloat();setColor(Color.TRANSPARENT)
            setStroke(dp(if(f)2 else 1),if(f)c("#E9F1FF") else 0x18FFFFFF)
        }
        border.background=stroke(false)
        box.setOnFocusChangeListener{_,f->
            val scale=if(f)1.055f else 1f
            card.animate().cancel()
            card.animate().scaleX(scale).scaleY(scale).setInterpolator(android.view.animation.DecelerateInterpolator()).setDuration(190).start()
            halo.animate().cancel()
            halo.animate().alpha(if(f)1f else 0f).scaleX(scale).scaleY(scale).setDuration(190).start()
            card.elevation=if(f)dp(12).toFloat() else dp(5).toFloat()
            box.translationZ=if(f)dp(18).toFloat() else 0f
            border.background=stroke(f)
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
    private fun isDefaultHome():Boolean {
        return if(android.os.Build.VERSION.SDK_INT>=29){
            val roles=getSystemService(android.app.role.RoleManager::class.java)
            roles!=null && roles.isRoleAvailable(android.app.role.RoleManager.ROLE_HOME) && roles.isRoleHeld(android.app.role.RoleManager.ROLE_HOME)
        }else{
            packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName==packageName
        }
    }
    private fun chooseHome(){
        try{
            if(android.os.Build.VERSION.SDK_INT>=29){
                val roles=getSystemService(android.app.role.RoleManager::class.java)
                if(roles!=null && roles.isRoleAvailable(android.app.role.RoleManager.ROLE_HOME) && !roles.isRoleHeld(android.app.role.RoleManager.ROLE_HOME)){
                    startActivityForResult(roles.createRequestRoleIntent(android.app.role.RoleManager.ROLE_HOME),42)
                    return
                }
            }
            openSettings(Intent(android.provider.Settings.ACTION_HOME_SETTINGS))
        }catch(_:Exception){openSettings(Intent(android.provider.Settings.ACTION_HOME_SETTINGS))}
    }
    @Deprecated("Legacy back handling for target SDK 32")
    override fun onBackPressed(){
        if(moving!=null){moving=null;refreshGrid();return}
        if(isDefaultHome()){
            (tiles.firstOrNull()?:updateButton).requestFocus()
            return
        }
        super.onBackPressed()
    }
    private fun controls(){
        val names=arrayOf("Показать скрытые приложения","Wi-Fi","Bluetooth","Звук","Настройки приставки",if(isDefaultHome())"Основной лаунчер: AirTV" else "Сделать AirTV основным лаунчером")
        val actions=arrayOf(android.provider.Settings.ACTION_WIFI_SETTINGS,android.provider.Settings.ACTION_BLUETOOTH_SETTINGS,android.provider.Settings.ACTION_SOUND_SETTINGS,android.provider.Settings.ACTION_SETTINGS)
        AlertDialog.Builder(this).setTitle("Пункт управления").setItems(names){_,i->if(i==0){prefs.edit().remove("hidden").apply();refreshGrid()} else if(i==5)chooseHome() else openSettings(Intent(actions[i-1]))}.setNegativeButton("Закрыть",null).show()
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
        val availableHeight=resources.displayMetrics.heightPixels-dp(18+22+58+18)
        val height=minOf((width*.68f).toInt(),(availableHeight-dp(16)*3)/3).coerceAtLeast(dp(40))
        var first:View?=null
        var restore:View?=null
        for(start in available.indices step 5){
            val row=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.START;clipChildren=false;clipToPadding=false;setPadding(0,dp(8),0,dp(8))}
            for(app in available.subList(start,minOf(start+5,available.size))){
                val view=tile(app,width,height)
                tiles.add(view)
                row.addView(view,LinearLayout.LayoutParams(width,height).apply{setMargins(dp(8),0,dp(8),0)})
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
