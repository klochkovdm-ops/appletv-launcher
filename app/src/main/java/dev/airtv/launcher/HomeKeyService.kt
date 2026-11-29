package dev.airtv.launcher

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

/**
 * Optional remote helper. Only filters KEYCODE_HOME; never reads window content.
 * Short press retains the system HOME action. Long press opens the AirTV panel.
 * Some firmware consumes HOME before accessibility, so the gear remains available.
 */
class HomeKeyService : AccessibilityService() {
    companion object {
        const val OPEN_PANEL="dev.airtv.launcher.OPEN_PANEL"
        private var active:HomeKeyService?=null
        fun isActive()=active!=null
        fun showPowerDialog()=active?.performGlobalAction(GLOBAL_ACTION_POWER_DIALOG)?:false
    }
    private val handler=Handler(Looper.getMainLooper())
    private var pressed=false
    private var opened=false
    private val longPress=Runnable{
        if(pressed && !opened){
            opened=true
            launchPanel()
        }
    }
    override fun onServiceConnected(){super.onServiceConnected();active=this}
    private fun launchPanel(){
        try{
            startActivity(Intent(this,MainActivity::class.java).setAction(OPEN_PANEL)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }catch(_:Exception){}
    }
    override fun onKeyEvent(event:KeyEvent):Boolean{
        if(event.keyCode!=KeyEvent.KEYCODE_HOME)return false
        when(event.action){
            KeyEvent.ACTION_DOWN -> {
                if(!pressed){pressed=true;opened=false;handler.postDelayed(longPress,550L)}
                return true
            }
            KeyEvent.ACTION_UP -> {
                handler.removeCallbacks(longPress)
                val wasPressed=pressed
                pressed=false
                if(wasPressed && !opened && !event.isCanceled){
                    if(event.eventTime-event.downTime>=550L)launchPanel()
                    else performGlobalAction(GLOBAL_ACTION_HOME)
                }
                opened=false
                return wasPressed
            }
        }
        return false
    }
    override fun onAccessibilityEvent(event:AccessibilityEvent?){}
    override fun onInterrupt(){handler.removeCallbacks(longPress);pressed=false;opened=false}
    override fun onDestroy(){onInterrupt();if(active===this)active=null;super.onDestroy()}
}
