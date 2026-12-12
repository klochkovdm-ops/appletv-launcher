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
    private lateinit var settingsButton: TextView
    private val hidden get() = prefs.getStringSet("hidden",emptySet())!!.toSet()
    private val tiles = mutableListOf<View>()
    private var moving: String? = null
    private lateinit var clock: TextView
    private lateinit var scroll: ScrollView
    private var rowStride=0
    private var rowsOnScreen=1
    private var firstVisibleRow=0
    private var selected = ""
    private var quickPanel: android.app.Dialog? = null
    private var captureDialog: AlertDialog? = null
    private val remoteBindings by lazy { RemoteBindings(this) }
    private val localHeld=mutableMapOf<String,Long>()
    private val taskHistory by lazy { TaskHistory(this) }
    private var returnToTasks=false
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
    private data class App(val pkg:String,val title:String,val intent:Intent,val banner:Drawable?)
    private val vacuumTileId="airtv.internal.vacuum"
    // System settings are already accessible in the quick settings panel.
    // Exclude their launcher tile even after restoring hidden apps.
    private val settingsTilePackages=setOf("com.android.tv.settings","com.android.settings","com.google.android.tv.settings","com.xiaomi.mitv.settings","com.xiaomi.android.tv.settings")
    private fun homeApps():List<App> {
        val settingsPackages=settingsTilePackages.toMutableSet()
        // Resolve the actual Settings app on this firmware instead of relying only on AOSP package names.
        try {
            val settings=Intent(android.provider.Settings.ACTION_SETTINGS)
            packageManager.resolveActivity(settings,android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)
                ?.activityInfo?.packageName?.takeUnless{it=="android"}?.let{settingsPackages.add(it)}
        }catch(_:Exception){}
        val settingsLabels=setOf("настройки","настройки устройства","настройки приставки","системные настройки","settings","device settings","system settings","tv settings","android tv settings")
        val items=apps().filter{app->
            app.pkg !in hidden && app.pkg !in settingsPackages &&
                app.title.trim().lowercase(Locale.ROOT) !in settingsLabels
        }.toMutableList()
        if(vacuumTileId !in hidden)items.add(App(vacuumTileId,"Умный дом",Intent(this,SmartHomeActivity::class.java),null))
        val saved=prefs.getString("order","").orEmpty().split("|")
        return items.sortedBy{val i=saved.indexOf(it.pkg);if(i<0)Int.MAX_VALUE else i}
    }
    private fun apps():List<App>{
        val found=linkedMapOf<String,App>()
        for(category in listOf(Intent.CATEGORY_LEANBACK_LAUNCHER,Intent.CATEGORY_LAUNCHER)){
            for(info in packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(category),0)){
                val pkg=info.activityInfo.packageName
                if(pkg==packageName || pkg=="com.google.android.apps.tv.launcherx" || found.containsKey(pkg)) continue
                found[pkg]=App(pkg,info.activityInfo.applicationInfo.loadLabel(packageManager).toString().replace(Regex("[\\s\\p{Cc}]+")," ").trim().ifBlank{info.loadLabel(packageManager).toString()},Intent(Intent.ACTION_MAIN).addCategory(category).setClassName(pkg,info.activityInfo.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), if(category==Intent.CATEGORY_LEANBACK_LAUNCHER) try { info.activityInfo.loadBanner(packageManager) ?: info.activityInfo.applicationInfo.loadBanner(packageManager) } catch(_:Exception){null} else null)
            }
        }
        val order=listOf("youtube","lampa","яндекс браузер","яндекс","rutube","медиаплеер","галерея","rustore","vlc","torserve matrix","lampan tv")
        val saved=prefs.getString("order","")!!.split("|")
        return found.values.sortedWith(compareBy<App>{ val i=saved.indexOf(it.pkg); if(i<0) Int.MAX_VALUE else i }.thenComparator { a,b -> compareValuesBy(a,b,{ val i=order.indexOf(it.title.lowercase(Locale.ROOT)); if(i<0) 99 else i },{it.title.lowercase(Locale.ROOT)}) })
        /* return found.values.sortedWith(compareBy<App>{ val i=order.indexOf(it.title.lowercase(Locale.ROOT)); if(i<0) 99 else i }.thenBy{it.title.lowercase(Locale.ROOT)}) */
    }
    // Static, staggered circular pattern inspired by the original Google TV promo background.
    // No image allocation or animation; geometry is derived from display size.
    private inner class Ambient: View(this@MainActivity){
        init{background=AirDesign.wallpaper()}
    }
    private fun pill(text:String, action:()->Unit)=label(text,15).apply{
        id=View.generateViewId();gravity=Gravity.CENTER;setPadding(dp(8),0,dp(8),0);isFocusable=true;isClickable=true
        typeface=Typeface.create("sans-serif-medium",0)
        fun style(f:Boolean)=AirDesign.card(this@MainActivity,f,12)
        background=style(false)
        setOnFocusChangeListener{_,f->background=style(f);setTextColor(c("#ECF4FF"))}
        setOnClickListener{action()}
    }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        window.decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        val frame=FrameLayout(this)
        backdrop=Ambient();frame.addView(backdrop,FrameLayout.LayoutParams(-1,-1))
        val root=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(36),dp(20),dp(36),dp(36));clipChildren=false;clipToPadding=false}
        val bar=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL;clipChildren=false}
        bar.addView(View(this),LinearLayout.LayoutParams(0,1,1f))
        clock=label("",28,c("#F3F7FC")).apply{typeface=Typeface.create("sans-serif-medium",0);includeFontPadding=false};bar.addView(clock)
        bar.addView(label("   |   AirTV",18,c("#EAF3FF")).apply{typeface=Typeface.create("sans-serif-medium",0)})
        settingsButton=pill("☷"){controls()}.apply{contentDescription="Центр управления";textSize=23f}
        bar.addView(settingsButton,LinearLayout.LayoutParams(dp(45),dp(36)).apply{marginStart=dp(14)})
        root.addView(bar,LinearLayout.LayoutParams(-1,dp(48)))
        scroll=ScrollView(this).apply{
            isVerticalScrollBarEnabled=false;clipToPadding=true;clipChildren=true
            overScrollMode=View.OVER_SCROLL_NEVER;isFocusable=false
            isSmoothScrollingEnabled=false
            setPadding(0,0,0,0)
        }
        grid=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;clipChildren=false;clipToPadding=false}
        scroll.addView(grid,FrameLayout.LayoutParams(-1,-2))
        root.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        scroll.addOnLayoutChangeListener{_,left,top,right,bottom,oldLeft,oldTop,oldRight,oldBottom->
            if(right-left>0 && bottom-top>0 && (right-left!=oldRight-oldLeft || bottom-top!=oldBottom-oldTop)){
                scroll.post{if(!isFinishing && !isDestroyed)refreshGrid()}
            }
        }
        grid.addOnLayoutChangeListener{_,_,_,_,_,_,_,_,_->
            val focused=tiles.firstOrNull{it.hasFocus()}
            if(focused!=null)revealTile(focused)
            else scroll.scrollTo(0,firstVisibleRow*rowStride)
        }
        frame.addView(root,FrameLayout.LayoutParams(-1,-1));setContentView(frame)
        when(intent.action){
            HomeKeyService.OPEN_PANEL->window.decorView.post{controls()}
            HomeKeyService.OPEN_TASKS->window.decorView.post{taskManager()}
        }
    }
    private fun palette(app:App):Pair<Int,Int>{
        val s=app.title.lowercase(Locale.ROOT)
        return when {
            app.pkg==vacuumTileId->c("#405B66") to c("#172E38")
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
            t.contains("torserve") || t.contains("torrserve")->"TorrServe Matrix"
            t.contains("галере") || t.contains("gallery")->"Галерея"
            t.contains("медиапроигрыватель")->"Медиаплеер"
            else->app.title
        }
    }
    private inner class CardArt(private val app:App):View(this@MainActivity){
        private val p=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val icon=FlatAppIcon(this@MainActivity,app.pkg,app.title)
        private val title=displayTitle(app)
        private val face=Typeface.create("sans-serif-medium",Typeface.NORMAL)
        private var iconSize=0f
        private var iconTop=0f
        private var caption:android.text.StaticLayout?=null
        private val captionPaint=android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply{
            color=Color.WHITE;typeface=face
        }
        private val arc=Path()
        private var sheen:Shader?=null
        override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){
            super.onSizeChanged(w,h,oldw,oldh)
            if(w<=0||h<=0)return
            iconSize=minOf(h*.53f,w*.32f)
            iconTop=h*.085f
            val available=(w*.90f).toInt().coerceAtLeast(1)
            captionPaint.textSize=minOf(h*.185f,resources.displayMetrics.scaledDensity*18f)
            val text=title.replace(Regex("[\\r\\n]+")," ").trim()
            if(captionPaint.measureText(text)>available){
                captionPaint.textSize=maxOf(h*.145f,captionPaint.textSize*available/captionPaint.measureText(text))
            }
            caption=android.text.StaticLayout.Builder.obtain(text,0,text.length,captionPaint,available)
                .setAlignment(android.text.Layout.Alignment.ALIGN_CENTER)
                .setIncludePad(false).setMaxLines(2)
                .setEllipsize(android.text.TextUtils.TruncateAt.END).build()
            arc.reset();arc.moveTo(w*.67f,h.toFloat())
            arc.cubicTo(w*.80f,h*.88f,w*.92f,h*.73f,w.toFloat(),h*.53f)
            arc.lineTo(w.toFloat(),h.toFloat());arc.close()
            sheen=LinearGradient(w*.65f,h*.40f,w.toFloat(),h.toFloat(),intArrayOf(Color.TRANSPARENT,0x263B9FEF,0x504B9FEF),null,Shader.TileMode.CLAMP)
        }
        override fun onDraw(canvas:Canvas){
            val w=width.toFloat();val h=height.toFloat()
            if(w<=0f||h<=0f)return
            p.shader=sheen;p.style=Paint.Style.FILL;canvas.drawPath(arc,p);p.shader=null
            val x=(w-iconSize)/2f
            icon.draw(canvas,x,iconTop,iconSize)
            caption?.let{
                val save=canvas.save()
                val top=iconTop+iconSize+h*.075f
                val y=top+((h-top-h*.06f-it.height)/2f).coerceAtLeast(0f)
                canvas.translate((w-it.width)/2f,y)
                it.draw(canvas);canvas.restoreToCount(save)
            }
        }
    }
    // A soft halo drawn behind the focused banner, without blur filters or bitmaps.
    private inner class FocusGlow(private val inset:Int):View(this@MainActivity){
        private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply{style=Paint.Style.STROKE}
        private val rect=RectF()
        override fun onDraw(canvas:Canvas){
            rect.set(inset.toFloat(),inset.toFloat(),(width-inset).toFloat(),(height-inset).toFloat())
            for(i in 5 downTo 1){
                paint.strokeWidth=dp(i*2).toFloat()
                paint.color=Color.argb(5+(5-i)*6,65,180,255)
                canvas.drawRoundRect(rect,dp(16).toFloat(),dp(16).toFloat(),paint)
            }
        }
    }
    // Remote navigation snaps to whole rows, including the final page.
    private fun revealTile(box:View){
        if(!box.hasFocus() || !box.isAttachedToWindow)return
        val row=box.parent as? View ?: return
        val index=grid.indexOfChild(row)
        val stride=rowStride
        if(index<0 || stride<=0 || scroll.height<=0)return
        val maxFirst=(grid.childCount-rowsOnScreen).coerceAtLeast(0)
        firstVisibleRow=when{
            index<firstVisibleRow -> index
            index>=firstVisibleRow+rowsOnScreen -> index-rowsOnScreen+1
            else -> firstVisibleRow
        }.coerceIn(0,maxFirst)
        scroll.scrollTo(0,firstVisibleRow*stride)
    }
    private fun focusApp(app:App){ selected=app.pkg }
    private fun tile(app:App,width:Int,h:Int):View{
        val box=FrameLayout(this).apply{
            id=View.generateViewId();isFocusable=true;isClickable=true;clipChildren=false;clipToPadding=false
        }
        val inset=dp(8)
        val glow=FocusGlow(inset).apply{alpha=0f;isFocusable=false;importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO}
        box.addView(glow,FrameLayout.LayoutParams(width+2*inset,h+2*inset,Gravity.CENTER))
        val card=FrameLayout(this).apply{
            background=AirDesign.card(this@MainActivity);clipToOutline=true;elevation=0f
        }
        card.addView(CardArt(app),FrameLayout.LayoutParams(-1,-1))
        val border=View(this)
        card.addView(border,FrameLayout.LayoutParams(-1,-1))
        box.addView(card,FrameLayout.LayoutParams(width,h,Gravity.CENTER))
        box.contentDescription=app.title
        fun stroke(f:Boolean)=GradientDrawable().apply{
            cornerRadius=dp(16).toFloat();setColor(Color.TRANSPARENT)
            setStroke(dp(if(f)2 else 1),if(f)c("#86DFFF") else 0x18FFFFFF)
        }
        border.background=stroke(false)
        box.setOnFocusChangeListener{_,f->
            val scale=if(f)1.035f else 1f
            card.animate().cancel()
            card.animate().scaleX(scale).scaleY(scale).setInterpolator(android.view.animation.DecelerateInterpolator()).setDuration(190).start()
            glow.animate().cancel()
            glow.animate().alpha(if(f)1f else 0f).scaleX(scale).scaleY(scale).setDuration(190).start()
            card.elevation=if(f)dp(4).toFloat() else 0f
            box.translationZ=if(f)dp(18).toFloat() else 0f
            border.background=stroke(f)
            card.background=AirDesign.card(this@MainActivity,f)
            if(f){focusApp(app);scroll.post{revealTile(box)}}
        }
        box.setOnClickListener{if(moving!=null){moving=null;refreshGrid()}else launchTaskApp(app)}
        box.setOnLongClickListener{
            AlertDialog.Builder(this).setTitle(app.title).setItems(arrayOf("Переместить","Скрыть",if(app.pkg==vacuumTileId)"Настройки умного дома" else "Настройки приложения")){_,i->
                when(i){0->{moving=app.pkg;focusApp(app);Toast.makeText(this,"Стрелки — переместить, OK — сохранить",Toast.LENGTH_LONG).show()}
                    1->{prefs.edit().putStringSet("hidden",hidden+app.pkg).apply();refreshGrid()}
                    2->if(app.pkg==vacuumTileId)startActivity(Intent(this,SmartHomeActivity::class.java).putExtra("configure",true)) else openSettings(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:"+app.pkg)))}
            }.show();true
        }
        box.setOnKeyListener{_,key,event->
            if(moving==app.pkg && event.action==KeyEvent.ACTION_DOWN && key in listOf(KeyEvent.KEYCODE_DPAD_LEFT,KeyEvent.KEYCODE_DPAD_RIGHT,KeyEvent.KEYCODE_DPAD_UP,KeyEvent.KEYCODE_DPAD_DOWN)){
                val list=homeApps().map{it.pkg}.toMutableList();val old=list.indexOf(app.pkg)
                val delta=when(key){KeyEvent.KEYCODE_DPAD_LEFT->-1;KeyEvent.KEYCODE_DPAD_RIGHT->1;KeyEvent.KEYCODE_DPAD_UP->-4;else->4}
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
            (tiles.firstOrNull()?:settingsButton).requestFocus()
            return
        }
        super.onBackPressed()
    }
    override fun onNewIntent(intent:Intent){
        super.onNewIntent(intent)
        setIntent(intent)
        when(intent.action){
            HomeKeyService.OPEN_PANEL->controls()
            HomeKeyService.OPEN_TASKS->taskManager()
            else->quickPanel?.dismiss()
        }
    }
    override fun dispatchKeyEvent(event:KeyEvent):Boolean{
        if(remoteBindings.isTaskKey(event)){
            if(event.action==KeyEvent.ACTION_UP && !event.isCanceled)taskManager()
            return true
        }
        if(!RemoteBindings.protected(event)){
            val key=RemoteBindings.id(event)
            if(event.action==KeyEvent.ACTION_DOWN && (remoteBindings.has(key)||localHeld.containsKey(key))){
                if(event.repeatCount==0)localHeld[key]=event.downTime
                return true
            }
            if(event.action==KeyEvent.ACTION_UP){
                val start=localHeld.remove(key)
                if(start!=null){
                    if(!event.isCanceled){
                        val short=remoteBindings.get(key,false)
                        val target=if(event.eventTime-start>=RemoteBindings.HOLD_MS)remoteBindings.get(key,true)?:short else short
                        if(target!=null)apps().firstOrNull{it.pkg==target}?.let{launchTaskApp(it)}
                    }
                    return true
                }
            }
        }
        if(event.keyCode==KeyEvent.KEYCODE_MENU || event.keyCode==KeyEvent.KEYCODE_SETTINGS){
            if(event.action==KeyEvent.ACTION_UP) controls()
            return true
        }
        return super.dispatchKeyEvent(event)
    }
    private fun networkStatus():String{
        return try {
            val cm=getSystemService(android.net.ConnectivityManager::class.java)
            val caps=cm?.getNetworkCapabilities(cm.activeNetwork)
            when{
                caps==null -> "Нет активного подключения"
                caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) -> "Подключено по Wi-Fi"
                caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET) -> "Подключено по кабелю"
                else -> "Сеть подключена"
            }
        }catch(_:Exception){"Настройки сети"}
    }
    private data class PanelAction(val icon:String,val name:String,val detail:String="",val image:Drawable?=null,val action:()->Unit)
    private fun serviceEnabled():Boolean{
        val component=android.content.ComponentName(this,HomeKeyService::class.java)
        val enabled=android.provider.Settings.Secure.getString(contentResolver,android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        return enabled.split(':').any{android.content.ComponentName.unflattenFromString(it)==component}
    }
    private fun serviceStatus()=when{
        HomeKeyService.isActive()->"Подключена"
        serviceEnabled()->"Разрешена, не подключена"
        else->"Не включена"
    }
    private fun appInfo(){
        openSettings(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:"+packageName)))
    }
    // Two-column remote-friendly card panel. All navigation is explicit.
    private fun showPanel(title:String,subtitle:String,actions:List<PanelAction>,onBack:(()->Unit)?=null,wide:Boolean=false){
        if(isFinishing||isDestroyed)return
        quickPanel?.dismiss()
        val dialog=android.app.Dialog(this)
        quickPanel=dialog
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        val panel=LinearLayout(this).apply{
            orientation=LinearLayout.VERTICAL
            setPadding(dp(20),dp(20),dp(20),dp(16))
            background=AirDesign.wallpaper()
        }
        panel.addView(label(title,22).apply{typeface=Typeface.create("sans-serif-medium",0)},LinearLayout.LayoutParams(-1,dp(34)))
        panel.addView(label(subtitle,12,c("#C4CBD5")),LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(14)})
        val sc=ScrollView(this).apply{isVerticalScrollBarEnabled=false;isFocusable=false;overScrollMode=View.OVER_SCROLL_NEVER}
        val list=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(0,dp(2),0,dp(4))}
        val views=mutableListOf<View>()
        val columns=if(wide)4 else 2
        for(start in actions.indices step columns){
            val row=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL}
            for(a in actions.subList(start,minOf(start+columns,actions.size))){
                val v=LinearLayout(this).apply{
                    orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER_VERTICAL
                    setPadding(dp(12),dp(8),dp(12),dp(8));id=View.generateViewId();isFocusable=true;isClickable=true
                }
                val symbol=label(a.icon,23,c("#C7DBF7"))
                val name=label(a.name,15).apply{typeface=Typeface.create("sans-serif-medium",0);maxLines=2}
                val sub=label(a.detail,11,c("#C4CBD5")).apply{maxLines=2}
                if(a.image!=null){
                    v.addView(ImageView(this).apply{setImageDrawable(a.image);scaleType=ImageView.ScaleType.FIT_CENTER;isFocusable=false},LinearLayout.LayoutParams(-1,dp(if(wide)48 else 28)))
                }else v.addView(symbol,LinearLayout.LayoutParams(-1,dp(28)))
                v.addView(name,LinearLayout.LayoutParams(-1,-2))
                if(a.detail.isNotBlank())v.addView(sub,LinearLayout.LayoutParams(-1,-2))
                fun style(f:Boolean)=AirDesign.card(this@MainActivity,f)
                v.background=style(false)
                v.setOnFocusChangeListener{_,f->
                    v.background=style(f)
                    name.setTextColor(Color.WHITE)
                    symbol.setTextColor(c("#C7DBF7"))
                    sub.setTextColor(c("#C4CBD5"))
                }
                v.setOnClickListener{dialog.dismiss();a.action()}
                row.addView(v,LinearLayout.LayoutParams(0,dp(if(wide)126 else 94),1f).apply{setMargins(dp(4),0,dp(4),dp(8))})
                views.add(v)
            }
            repeat((columns-(actions.size-start).coerceAtMost(columns)).coerceAtLeast(0)){row.addView(View(this),LinearLayout.LayoutParams(0,dp(if(wide)126 else 94),1f))}
            list.addView(row)
        }
        for((n,v) in views.withIndex()){
            v.nextFocusLeftId=if(n%columns>0)views[n-1].id else v.id
            v.nextFocusRightId=if(n%columns<columns-1)views.getOrNull(n+1)?.id?:v.id else v.id
            v.nextFocusUpId=views.getOrNull(n-columns)?.id?:v.id
            v.nextFocusDownId=if((n/columns+1)*columns<views.size)views[minOf(n+columns,views.lastIndex)].id else v.id
        }
        sc.addView(list,FrameLayout.LayoutParams(-1,-2))
        panel.addView(sc,LinearLayout.LayoutParams(-1,0,1f))
        dialog.setContentView(panel)
        dialog.setOnCancelListener{onBack?.let{handler.post{it()}}}
        dialog.setOnKeyListener{_,_,event->
            if(remoteBindings.isTaskKey(event)){
                if(event.action==KeyEvent.ACTION_UP && !event.isCanceled){dialog.dismiss();if(!wide)handler.post{taskManager()}}
                true
            }else false
        }
        dialog.setOnDismissListener{if(quickPanel===dialog)quickPanel=null}
        dialog.show()
        dialog.window?.apply{
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            setLayout(if(wide)(resources.displayMetrics.widthPixels*.91f).toInt() else minOf(dp(392),(resources.displayMetrics.widthPixels*.53f).toInt()),if(wide)(resources.displayMetrics.heightPixels*.86f).toInt() else -1)
            setGravity(if(wide)Gravity.CENTER else Gravity.END or Gravity.CENTER_VERTICAL)
            addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(.45f)
            decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        }
        views.firstOrNull()?.requestFocus()
    }
    private fun controls(){
        if(isFinishing||isDestroyed)return
        quickPanel?.dismiss()
        val dialog=android.app.Dialog(this)
        quickPanel=dialog
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        val root=LinearLayout(this).apply{
            orientation=LinearLayout.VERTICAL;setPadding(dp(24),dp(18),dp(24),dp(18));background=AirDesign.wallpaper()
        }
        val bar=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL}
        bar.addView(label("AirTV  |  Центр управления",24).apply{typeface=Typeface.DEFAULT_BOLD},LinearLayout.LayoutParams(0,dp(44),1f))
        bar.addView(label(SimpleDateFormat("HH:mm",Locale.getDefault()).format(Date()),23))
        root.addView(bar)
        val body=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;setBaselineAligned(false)}
        root.addView(body,LinearLayout.LayoutParams(-1,0,1f))
        val left=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        val right=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        body.addView(left,LinearLayout.LayoutParams(0,-1,42f).apply{marginEnd=dp(10)})
        body.addView(right,LinearLayout.LayoutParams(0,-1,58f))
        fun tile(title:String,sub:String,icon:String="",action:()->Unit):Pair<View,TextView>{
            val box=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER_VERTICAL;setPadding(dp(12),dp(5),dp(12),dp(5));isFocusable=true;isClickable=true;id=View.generateViewId();background=AirDesign.card(this@MainActivity)}
            val name=label((if(icon.isBlank())"" else icon+"  ")+title,17).apply{typeface=Typeface.DEFAULT_BOLD;maxLines=2}
            val info=label(sub,12,c("#BED2E9")).apply{maxLines=2;ellipsize=android.text.TextUtils.TruncateAt.END}
            box.addView(name);box.addView(info)
            box.setOnFocusChangeListener{_,f->box.background=AirDesign.card(this,f)}
            box.setOnClickListener{dialog.dismiss();action()}
            return box to info
        }
        fun link(title:String,sub:String,icon:String,action:String)=tile(title,sub,icon){openSettings(Intent(action))}.first
        fun pair(a:View,b:View){
            val row=LinearLayout(this)
            for(v in listOf(a,b))row.addView(v,LinearLayout.LayoutParams(0,-1,1f).apply{setMargins(dp(4),dp(4),dp(4),dp(4))})
            left.addView(row,LinearLayout.LayoutParams(-1,0,1f))
        }
        val wifi=link("Wi-Fi",networkStatus(),"◉",android.provider.Settings.ACTION_WIFI_SETTINGS)
        val bt=link("Bluetooth","Устройства","ᛒ",android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)
        val vpn=link("VPN","Подключения","◇",android.provider.Settings.ACTION_VPN_SETTINGS)
        val sound=link("Звук","Аудиовыход","♪",android.provider.Settings.ACTION_SOUND_SETTINGS)
        val screen=link("Экран","Изображение","▣",android.provider.Settings.ACTION_DISPLAY_SETTINGS)
        val power=tile("Питание","Системное меню","⏻"){if(!HomeKeyService.showPowerDialog())Toast.makeText(this,"Используйте кнопку питания пульта",Toast.LENGTH_SHORT).show()}.first
        pair(wifi,bt);pair(vpn,sound);pair(screen,power)
        fun heading(s:String){right.addView(label(s,15,c("#DCE9FB")).apply{typeface=Typeface.DEFAULT_BOLD},LinearLayout.LayoutParams(-1,dp(26)))}
        fun line(items:List<View>,weight:Float=1f){
            val row=LinearLayout(this)
            for(v in items)row.addView(v,LinearLayout.LayoutParams(0,-1,1f).apply{setMargins(dp(4),dp(4),dp(4),dp(4))})
            right.addView(row,LinearLayout.LayoutParams(-1,0,weight))
        }
        heading("Аудио · AirPlay")
        val lamp=tile("Lampan TV","Проверяем подключение…","♫"){LampanControlDialog(this){controls()}.show()}
        line(listOf(lamp.first),1.2f)
        heading("Недавние приложения")
        val history=taskHistory.recent()
        val recent=apps().filter{history.containsKey(it.pkg)}.sortedByDescending{history[it.pkg]?:0L}.take(3)
        val recentViews=recent.map{app->tile(displayTitle(app),"Открыть"){launchTaskApp(app)}.first}.toMutableList()
        recentViews.add(tile("Все","Диспетчер задач","▦"){taskManager()}.first)
        line(recentViews)
        heading("Умный дом")
        line(listOf(tile("Устройства","Все категории","⌂"){startActivity(Intent(this,SmartHomeActivity::class.java))}.first,
            tile("Избранное","Быстрый доступ","♡"){startActivity(Intent(this,SmartHomeActivity::class.java).putExtra("favorites",true))}.first,
            tile("Сценарии","Smart Life","▷"){startActivity(Intent(this,TuyaActivity::class.java).putExtra("scenes",true))}.first))
        heading("Настройки")
        line(listOf(tile("AirTV","Пульт · обновление","⚙"){launcherSettings()}.first,
            tile("Android","Системные настройки"){openSettings(Intent(android.provider.Settings.ACTION_SETTINGS))}.first))
        dialog.setContentView(root)
        dialog.setOnDismissListener{if(quickPanel===dialog)quickPanel=null}
        dialog.setOnKeyListener{_,_,event->if(remoteBindings.isTaskKey(event)){if(event.action==KeyEvent.ACTION_UP&&!event.isCanceled){dialog.dismiss();taskManager()};true}else false}
        dialog.show()
        dialog.window?.apply{
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            setLayout((resources.displayMetrics.widthPixels*.96f).toInt(),(resources.displayMetrics.heightPixels*.94f).toInt())
            setGravity(Gravity.CENTER);setDimAmount(.5f)
            decorView.systemUiVisibility=5894
        }
        wifi.requestFocus()
        Thread{
            val b=runCatching{contentResolver.call(android.net.Uri.parse("content://com.egron.lampan.tv.control"),"state",null,null)}.getOrNull()
            runOnUiThread{
                if(dialog.isShowing&&!isDestroyed){
                    lamp.second.text=when{
                        b==null||b.getInt("version")!=1->"Открыть настройки AirPlay"
                        b.getBoolean("busy")->"Подключение / восстановление…"
                        b.getBoolean("active")->b.getStringArrayList("receivers").orEmpty().joinToString(", ").ifBlank{"AirPlay"}+" · "+b.getInt("volume")+"%"
                        else->"Трансляция выключена"
                    }
                }
            }
        }.start()
    }
    private fun launcherSettings(){
        showPanel("Настройки AirTV","Управление лаунчером",listOf(
            PanelAction("⌘","Пульт",serviceStatus()){remoteSettings()},
            PanelAction("⌂","Основной экран","Выбор лаунчера"){chooseHome()},
            PanelAction("◫","Скрытые приложения","Восстановить все"){
                AlertDialog.Builder(this).setTitle("Показать все скрытые приложения?").setPositiveButton("Показать"){_,_->prefs.edit().remove("hidden").apply();refreshGrid();launcherSettings()}.setNegativeButton("Отмена"){_,_->launcherSettings()}.show()
            },
            PanelAction("↻","Обновление","Проверить версию"){updater.check(true)},
            PanelAction("ⓘ","Сведения","Разрешения AirTV"){appInfo()},
            PanelAction("←","Назад","Центр управления"){controls()}
        ),{controls()})
    }
    private fun remoteSettings(){
        val actions=mutableListOf(
            PanelAction("+","Добавить кнопку","Нажмите на пульте"){captureRemoteKey()},
            PanelAction("▦","Кнопка диспетчера задач","Назначить кнопку"){captureTaskKey()},
            PanelAction("⚙","Служба пульта",serviceStatus()){openSettings(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS))},
            PanelAction("ⓘ","Разрешения","Сведения об AirTV"){appInfo()},
            PanelAction("↺","Сброс","Все назначения"){
                AlertDialog.Builder(this).setTitle("Сбросить назначения?")
                    .setPositiveButton("Сбросить"){_,_->remoteBindings.clear();remoteSettings()}
                    .setNegativeButton("Отмена"){_,_->remoteSettings()}.show()
            })
        for((index,key) in remoteBindings.keys().withIndex()){
            actions.add(PanelAction("▣",remoteBindings.name(key,index+1),remoteAppName(remoteBindings.get(key,false))+" / "+remoteAppName(remoteBindings.get(key,true))){editRemoteKey(key)})
        }
        actions.add(PanelAction("←","Назад"){launcherSettings()})
        showPanel("Настройка пульта",if(HomeKeyService.isActive())"Служба подключена • работает в других приложениях" else "Служба не подключена • проверка только в AirTV",actions,{launcherSettings()})
    }
    private fun captureTaskKey(){
        val dialog=AlertDialog.Builder(this).setTitle("Кнопка диспетчера задач")
            .setMessage("Нажмите и отпустите кнопку с квадратиками. Если событие не поступает, проверьте службу AirTV. Кнопки Home, Назад, OK, громкости и питания не назначаются.")
            .setNegativeButton("Отмена"){_,_->remoteSettings()}.create()
        captureDialog=dialog
        fun captured(key:String){
            if(dialog.isShowing&&!isFinishing&&!isDestroyed){
                remoteBindings.setTaskKey(key)
                dialog.dismiss()
                Toast.makeText(this,"Кнопка диспетчера назначена",Toast.LENGTH_SHORT).show()
                taskManager()
            }
        }
        dialog.setOnDismissListener{HomeKeyService.endCapture();if(captureDialog===dialog)captureDialog=null}
        dialog.setOnKeyListener{_,_,event->
            if(!RemoteBindings.taskKeyCandidate(event))false
            else{if(event.action==KeyEvent.ACTION_UP&&!event.isCanceled)captured(RemoteBindings.id(event));true}
        }
        dialog.show()
        HomeKeyService.beginCapture(true){key->captured(key)}
    }
    private fun launchTaskApp(app:App){
        try{startActivity(app.intent);if(app.pkg!=vacuumTileId)taskHistory.record(app.pkg)}
        catch(_:Exception){Toast.makeText(this,"Не удалось открыть приложение",Toast.LENGTH_SHORT).show()}
    }
    private fun taskManager(all:Boolean=false){
        val installed=apps().filter{it.title.isNotBlank() && !it.title.startsWith("com.") && !it.title.startsWith("android.")}
        val recent=taskHistory.recent()
        val current=if(all)installed.sortedBy{displayTitle(it).lowercase(Locale.ROOT)}
            else installed.filter{recent.containsKey(it.pkg)}.sortedByDescending{recent[it.pkg]?:0L}
        val mem=android.app.ActivityManager.MemoryInfo()
        getSystemService(android.app.ActivityManager::class.java)?.getMemoryInfo(mem)
        val memory="Доступно "+(mem.availMem/1048576)+" из "+(mem.totalMem/1048576)+" МБ"
        val actions=mutableListOf<PanelAction>()
        for(app in current.take(40)){
            val icon=try{packageManager.getApplicationIcon(app.pkg)}catch(_:Exception){null}
            val detail=if(app.pkg in protectedTaskPackages)"Фоновая служба • защищена" else if(all)"" else "Недавно использовано"
            actions.add(PanelAction("▶",displayTitle(app),detail,icon){taskOptions(app,all)})
        }
        if(!all)actions.add(PanelAction("▦","Все приложения","В том числе не в истории"){taskManager(true)})
        else actions.add(PanelAction("↶","Недавние","История запусков"){taskManager()})
        actions.add(PanelAction("↻","Обновить","Память и список"){taskManager(all)})
        if(!taskHistory.hasUsageAccess())actions.add(PanelAction("ⓘ","Доступ к истории","Для запусков вне AirTV"){
            openSettings(Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS))
        })
        actions.add(PanelAction("×","Закрыть","Вернуться домой"){})
        val note=if(all)"Установленные приложения" else if(current.isEmpty())"История пока пуста" else "Недавние приложения, не список активных процессов"
        showPanel("Диспетчер задач",memory+"  •  "+note,actions,wide=true)
    }
    private val protectedTaskPackages=setOf("com.egron.lampan.tv","ru.yourok.torrserve","com.android.vending","com.google.android.gms","com.android.tv.settings","com.android.systemui","xiaomi.tvservice","com.google.android.tv.remote.service","com.android.bluetooth","com.mi.bluetooth","com.google.android.packageinstaller","com.google.android.permissioncontroller")
    private fun taskOptions(app:App,all:Boolean){
        val actions=mutableListOf(PanelAction("▶","Открыть",displayTitle(app)){launchTaskApp(app)})
        if(app.pkg !in protectedTaskPackages){
            actions.add(PanelAction("■","Закрыть приложение","Системная остановка"){
                AlertDialog.Builder(this).setTitle("Закрыть "+displayTitle(app)+"?")
                    .setMessage("В системных сведениях нажмите «Остановить» и подтвердите. Android 14 не разрешает AirTV напрямую завершать другие приложения.")
                    .setPositiveButton("Продолжить"){_,_->
                        returnToTasks=true
                        try{startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:"+app.pkg)))}
                        catch(_:Exception){returnToTasks=false;Toast.makeText(this,"Системные сведения недоступны",Toast.LENGTH_SHORT).show();taskManager(all)}
                    }
                    .setNegativeButton("Назад"){_,_->taskOptions(app,all)}.show()
            })
        }
        actions.add(PanelAction("←","Назад"){taskManager(all)})
        showPanel(displayTitle(app),if(app.pkg in protectedTaskPackages)"Защищено от случайной остановки" else "Управление приложением",actions,{taskManager(all)},wide=true)
    }
    private fun remoteAppName(pkg:String?):String{
        if(pkg==null)return "Не задано"
        return apps().firstOrNull{it.pkg==pkg}?.let{displayTitle(it)} ?: "Недоступно"
    }
    private fun captureRemoteKey(){
        val global=HomeKeyService.isActive()
        val dialog=AlertDialog.Builder(this).setTitle("Нажмите кнопку пульта")
            .setMessage(if(global)"Нажмите и отпустите нужную кнопку. Home, навигация, звук и питание защищены." else "Служба не подключена. Проверяем только события, доступные в AirTV. Если кнопка не определяется, сначала разрешите службу в системных настройках.")
            .setNegativeButton("Отмена"){_,_->remoteSettings()}.create()
        captureDialog=dialog
        fun captured(key:String){if(dialog.isShowing && !isFinishing && !isDestroyed){dialog.dismiss();editRemoteKey(key)}}
        dialog.setOnDismissListener{HomeKeyService.endCapture();if(captureDialog===dialog)captureDialog=null}
        dialog.setOnKeyListener{_,_,event->
            if(RemoteBindings.protected(event))false
            else {if(event.action==KeyEvent.ACTION_UP && !event.isCanceled)captured(RemoteBindings.id(event));true}
        }
        dialog.show()
        if(global)HomeKeyService.beginCapture{key->captured(key)}
    }
    private fun editRemoteKey(key:String){
        val short=remoteBindings.get(key,false)
        val long=remoteBindings.get(key,true)
        val actions=listOf(
            PanelAction("•","Короткое",remoteAppName(short)){chooseRemoteApp(key,false)},
            PanelAction("••","Длительное",remoteAppName(long)){chooseRemoteApp(key,true)},
            PanelAction("✎","Название","Указать надпись на пульте"){
                val options=arrayOf("Netflix","Prime Video","YouTube","Xiaomi TV+","Disney+","Google Play","Цветная кнопка","Другая кнопка")
                AlertDialog.Builder(this).setTitle("Название кнопки").setItems(options){_,n->remoteBindings.setName(key,options[n]);editRemoteKey(key)}.setNegativeButton("Назад"){_,_->editRemoteKey(key)}.show()
            },
            PanelAction("↺","Сброс"){remoteBindings.remove(key);remoteSettings()},
            PanelAction("←","Назад"){remoteSettings()})
        showPanel(remoteBindings.name(key), "Код: "+key,actions,{remoteSettings()})
    }
    private fun chooseRemoteApp(key:String,long:Boolean){
        val available=apps().filter{it.title.isNotBlank() && !it.title.startsWith("com.") && !it.title.startsWith("android.")}.sortedBy{displayTitle(it).lowercase(Locale.getDefault())}
        val actions=mutableListOf(PanelAction("×","Не назначать"){remoteBindings.set(key,long,null);editRemoteKey(key)})
        for(app in available){
            actions.add(PanelAction("▶",displayTitle(app),if(remoteBindings.get(key,long)==app.pkg)"Выбрано" else ""){remoteBindings.set(key,long,app.pkg);editRemoteKey(key)})
        }
        showPanel(if(long)"Длительное нажатие" else "Короткое нажатие","Выберите приложение",actions,{editRemoteKey(key)})
    }
    override fun onResume(){
        super.onResume()
        refreshGrid()
        if(!checked){checked=true;updater.check(false)}
        handler.removeCallbacks(tick);tick.run()
        if(returnToTasks){returnToTasks=false;handler.post{taskManager()}}
    }
    private fun refreshGrid(){
        if(scroll.width<=0 || scroll.height<=0)return
        grid.removeAllViews()
        tiles.clear()
        val available=homeApps()
        val cols=4
        val edge=dp(9)
        val gap=dp(12)
        val width=((scroll.width-2*edge-(cols-1)*gap)/cols).coerceAtLeast(1)
        rowsOnScreen=4
        while(rowsOnScreen>1&&scroll.height/rowsOnScreen<dp(65)+2*edge)rowsOnScreen--
        rowStride=(scroll.height/rowsOnScreen).coerceAtLeast(1)
        val height=minOf((width*.54f).toInt(),(rowStride-2*edge).coerceAtLeast(1)).coerceAtLeast(1)
        val remainder=scroll.height-rowsOnScreen*rowStride
        scroll.setPadding(0,remainder.coerceAtLeast(0),0,0)
        firstVisibleRow=firstVisibleRow.coerceIn(0,((available.size+cols-1)/cols-rowsOnScreen).coerceAtLeast(0))
        var first:View?=null
        var restore:View?=null
        for(start in available.indices step cols){
            val row=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.START or Gravity.CENTER_VERTICAL;clipChildren=false;clipToPadding=false}
            for((column,app) in available.subList(start,minOf(start+cols,available.size)).withIndex()){
                val view=tile(app,width,height)
                tiles.add(view)
                row.addView(view,LinearLayout.LayoutParams(width,height).apply{leftMargin=if(column==0)edge else gap})
                if(first==null)first=view
                if(app.pkg==selected)restore=view
            }
            grid.addView(row,LinearLayout.LayoutParams(-1,rowStride))
        }
        for((n,v) in tiles.withIndex()){
            v.nextFocusUpId=if(n<cols)settingsButton.id else tiles[n-cols].id
            v.nextFocusDownId=if((n/cols+1)*cols<tiles.size)tiles[minOf(n+cols,tiles.lastIndex)].id else v.id
            v.nextFocusLeftId=if(n%cols>0)tiles[n-1].id else v.id
            v.nextFocusRightId=if(n%cols<cols-1)tiles.getOrNull(n+1)?.id?:v.id else v.id
        }
        settingsButton.nextFocusDownId=tiles.getOrNull(cols-1)?.id?:tiles.lastOrNull()?.id?:settingsButton.id
        settingsButton.nextFocusLeftId=settingsButton.id;settingsButton.nextFocusRightId=settingsButton.id
        val target=restore?:first?:settingsButton
        target.requestFocus()
        if(target!==settingsButton)scroll.post{revealTile(target)} else scroll.scrollTo(0,0)
    }
    override fun onPause(){handler.removeCallbacks(tick);localHeld.clear();captureDialog?.dismiss();HomeKeyService.endCapture();super.onPause()}
}
