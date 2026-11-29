package dev.airtv.launcher

import android.content.Context
import android.view.KeyEvent

/** Stores only explicit key-to-package assignments locally. */
class RemoteBindings(context:Context) {
    private val prefs=context.getSharedPreferences("remote_bindings",Context.MODE_PRIVATE)
    companion object {
        const val HOLD_MS=550L
        fun protected(event:KeyEvent):Boolean {
            return (event.isPrintingKey && event.device?.supportsSource(android.view.InputDevice.SOURCE_DPAD)!=true) || event.keyCode in setOf(
                KeyEvent.KEYCODE_HOME,KeyEvent.KEYCODE_BACK,KeyEvent.KEYCODE_DPAD_UP,
                KeyEvent.KEYCODE_DPAD_DOWN,KeyEvent.KEYCODE_DPAD_LEFT,KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_DPAD_CENTER,KeyEvent.KEYCODE_ENTER,KeyEvent.KEYCODE_NUMPAD_ENTER,
                KeyEvent.KEYCODE_VOLUME_UP,KeyEvent.KEYCODE_VOLUME_DOWN,KeyEvent.KEYCODE_VOLUME_MUTE,
                KeyEvent.KEYCODE_MUTE,KeyEvent.KEYCODE_POWER,KeyEvent.KEYCODE_TV_POWER,
                KeyEvent.KEYCODE_SLEEP,KeyEvent.KEYCODE_WAKEUP,KeyEvent.KEYCODE_ASSIST,
                KeyEvent.KEYCODE_VOICE_ASSIST,KeyEvent.KEYCODE_ESCAPE,KeyEvent.KEYCODE_TAB,
                KeyEvent.KEYCODE_DEL,KeyEvent.KEYCODE_APP_SWITCH
            ) || (event.keyCode==KeyEvent.KEYCODE_UNKNOWN && event.scanCode==0)
        }
        fun standardTaskKey(event:KeyEvent)=event.keyCode==KeyEvent.KEYCODE_APP_SWITCH || event.keyCode==KeyEvent.KEYCODE_ALL_APPS
        fun taskKeyCandidate(event:KeyEvent)=standardTaskKey(event)||!protected(event)
        fun id(event:KeyEvent) = "${event.keyCode}:${event.scanCode}"
        fun label(id:String):String {
            val parts=id.split(":")
            val code=parts.firstOrNull()?.toIntOrNull()?:0
            val scan=parts.getOrNull(1)?.toIntOrNull()?:0
            val name=KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_")
            return "Кнопка $name"+if(scan!=0)" ($scan)" else ""
        }
    }
    fun isTaskKey(event:KeyEvent):Boolean{
        val custom=prefs.getString("task_key",null)
        return if(custom==null)standardTaskKey(event) else custom==id(event)
    }
    fun setTaskKey(id:String){prefs.edit().putString("task_key",id).apply()}
    private fun field(id:String,long:Boolean)=id+if(long)":long" else ":short"
    fun get(id:String,long:Boolean)=prefs.getString(field(id,long),null)
    fun has(id:String)=get(id,false)!=null || get(id,true)!=null
    fun set(id:String,long:Boolean,pkg:String?){
        val edit=prefs.edit()
        if(pkg==null)edit.remove(field(id,long)) else edit.putString(field(id,long),pkg)
        edit.apply()
    }
    fun keys():List<String> = prefs.all.keys.mapNotNull {
        when {
            it.endsWith(":short") -> it.removeSuffix(":short")
            it.endsWith(":long") -> it.removeSuffix(":long")
            else -> null
        }
    }.distinct().sorted()
    fun name(id:String,index:Int=0):String = prefs.getString(id+":name",null) ?: if(index>0)"Кнопка $index" else "Кнопка пульта"
    fun setName(id:String,name:String){prefs.edit().putString(id+":name",name).apply()}
    fun remove(id:String){prefs.edit().remove(field(id,false)).remove(field(id,true)).remove(id+":name").apply()}
    fun clear(){prefs.edit().clear().apply()}
}
