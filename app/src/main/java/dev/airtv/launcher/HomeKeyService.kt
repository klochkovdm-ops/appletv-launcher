package dev.airtv.launcher

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast

/** Optional key filter. No window content is requested or read. */
class HomeKeyService : AccessibilityService() {
    companion object {
        const val OPEN_PANEL="dev.airtv.launcher.OPEN_PANEL"
        const val OPEN_TASKS="dev.airtv.launcher.OPEN_TASKS"
        private var active:HomeKeyService?=null
        fun isActive()=active!=null
        fun showPowerDialog()=active?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_POWER_DIALOG)?:false
        fun beginCapture(taskKey:Boolean=false,callback:(String)->Unit):Boolean{
            val service=active?:return false
            service.capture=callback
            service.captureTask=taskKey
            return true
        }
        fun endCapture(){active?.capture=null;active?.captureTask=false}
    }
    private val handler=Handler(Looper.getMainLooper())
    private val bindings by lazy { RemoteBindings(this) }
    private var capture:((String)->Unit)?=null
    private var captureTask=false
    private val taskHistory by lazy{TaskHistory(this)}
    private val capturingKeys=mutableSetOf<String>()
    private val heldKeys=mutableMapOf<String,Long>()
    private var pressed=false
    private var opened=false
    private val longPress=Runnable{
        if(pressed && !opened){
            opened=true
            launchPanel()
        }
    }
    override fun onServiceConnected(){super.onServiceConnected();serviceInfo=serviceInfo.apply{flags=flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS};active=this}
    private fun launchPanel(action:String=OPEN_PANEL){
        try{
            startActivity(Intent(this,MainActivity::class.java).setAction(action)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }catch(_:Exception){}
    }
    private fun launchPackage(pkg:String){
        try{
            val intent=packageManager.getLeanbackLaunchIntentForPackage(pkg)
                ?:packageManager.getLaunchIntentForPackage(pkg)
            if(intent==null){Toast.makeText(this,"Приложение недоступно",Toast.LENGTH_SHORT).show();return}
            startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            taskHistory.record(pkg)
        }catch(_:Exception){Toast.makeText(this,"Не удалось открыть приложение",Toast.LENGTH_SHORT).show()}
    }
    private fun handleHome(event:KeyEvent):Boolean{
        when(event.action){
            KeyEvent.ACTION_DOWN -> {
                if(!pressed){pressed=true;opened=false;handler.postDelayed(longPress,RemoteBindings.HOLD_MS)}
                return true
            }
            KeyEvent.ACTION_UP -> {
                handler.removeCallbacks(longPress)
                val wasPressed=pressed
                pressed=false
                if(wasPressed && !opened && !event.isCanceled){
                    if(event.eventTime-event.downTime>=RemoteBindings.HOLD_MS)launchPanel()
                    else performGlobalAction(GLOBAL_ACTION_HOME)
                }
                opened=false
                return wasPressed
            }
        }
        return false
    }
    override fun onKeyEvent(event:KeyEvent):Boolean{
        if(event.keyCode==KeyEvent.KEYCODE_HOME)return handleHome(event)
        val key=RemoteBindings.id(event)
        val capturing=capture!=null && captureTask
        if(!capturing && key !in capturingKeys && bindings.isTaskKey(event)){
            if(event.action==KeyEvent.ACTION_UP && !event.isCanceled)launchPanel(OPEN_TASKS)
            return true
        }
        if(RemoteBindings.protected(event) && !(capturing && RemoteBindings.taskKeyCandidate(event)) && key !in capturingKeys)return false
        when(event.action){
            KeyEvent.ACTION_DOWN -> {
                if(key in capturingKeys || key in heldKeys)return true
                if(capture!=null){
                    if(event.repeatCount==0)capturingKeys.add(key)
                    return true
                }
                if(!bindings.has(key))return false
                if(event.repeatCount==0)heldKeys[key]=event.downTime
                return true
            }
            KeyEvent.ACTION_UP -> {
                if(capturingKeys.remove(key)){
                    val callback=capture
                    if(callback!=null && !event.isCanceled){
                        capture=null;captureTask=false
                        handler.post{callback(key)}
                    }
                    return true
                }
                val start=heldKeys.remove(key)?:return false
                if(!event.isCanceled){
                    val short=bindings.get(key,false)
                    val long=bindings.get(key,true)
                    val target=if(event.eventTime-start>=RemoteBindings.HOLD_MS)long?:short else short
                    if(target!=null)launchPackage(target)
                }
                return true
            }
        }
        return false
    }
    override fun onAccessibilityEvent(event:AccessibilityEvent?){}
    override fun onInterrupt(){handler.removeCallbacksAndMessages(null);pressed=false;opened=false;capture=null;captureTask=false;capturingKeys.clear();heldKeys.clear()}
    override fun onDestroy(){onInterrupt();if(active===this)active=null;super.onDestroy()}
}
