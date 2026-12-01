package dev.airtv.launcher

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONArray
import org.json.JSONObject

internal class SmartHomeStore(context:Context){
    private val prefs=context.getSharedPreferences("smart_home_v1",Context.MODE_PRIVATE)
    private val alias="airtv.smart.home.v1"
    private fun key():SecretKey{
        val ks=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        (ks.getKey(alias,null) as? SecretKey)?.let{return it}
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply{
            init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    fun save(devices:List<XiaomiQrLogin.Device>){
        val rows=JSONArray()
        for(d in devices)rows.put(JSONObject().put("name",d.name).put("ip",d.ip).put("token",d.token).put("model",d.model).put("type",d.type)
            .put("region",d.region).put("did",d.session.did).put("uid",d.session.uid).put("security",d.session.security).put("serviceToken",d.session.serviceToken))
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,key())
        check(cipher.iv.size==12)
        val blob=Base64.encodeToString(cipher.iv+cipher.doFinal(rows.toString().toByteArray(Charsets.UTF_8)),Base64.NO_WRAP)
        check(prefs.edit().putString("devices",blob).commit())
    }
    fun load():List<XiaomiQrLogin.Device>{
        val blob=prefs.getString("devices",null)?:return emptyList()
        return try{
            val data=Base64.decode(blob,Base64.NO_WRAP)
            val cipher=Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,data.copyOfRange(0,12)))
            val rows=JSONArray(String(cipher.doFinal(data.copyOfRange(12,data.size)),Charsets.UTF_8))
            (0 until rows.length()).mapNotNull{n->
                val j=rows.getJSONObject(n);val region=j.getString("region")
                if(region !in listOf("ru","cn","de","sg","us","tw","in","i2"))null
                else XiaomiQrLogin.Device(j.getString("name"),j.getString("ip"),j.getString("token"),region,
                    XiaomiQrLogin.Session(j.getString("uid"),j.getString("security"),j.getString("serviceToken"),region,j.getString("did")),j.getString("model"),j.optString("type"))
            }
        }catch(_:Exception){emptyList()}
    }
    fun clear(){prefs.edit().clear().commit()}
}
