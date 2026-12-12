package dev.airtv.launcher

import android.content.Context

/** User layout and last confirmed readings, never credentials. */
internal class HomeDashboard(context:Context){
    private val p=context.getSharedPreferences("airtv_home_layout_v1",Context.MODE_PRIVATE)
    fun favorite(key:String)=p.getBoolean("fav:"+key,false)
    fun setFavorite(key:String,value:Boolean){p.edit().putBoolean("fav:"+key,value).apply()}
    fun room(key:String)=p.getString("room:"+key,"").orEmpty()
    fun setRoom(key:String,value:String){p.edit().putString("room:"+key,value).apply()}
    fun setSummary(key:String,value:String){p.edit().putString("summary:"+key,value.take(160)).apply()}
    fun summary(key:String):String?=p.getString("summary:"+key,null)
}
