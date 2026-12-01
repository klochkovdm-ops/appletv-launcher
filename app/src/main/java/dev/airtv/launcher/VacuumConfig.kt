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

internal class VacuumConfig(context:Context){
    private val prefs=context.getSharedPreferences("vacuum_local",Context.MODE_PRIVATE)
    private val alias="airtv.vacuum.token.v1"
    private fun key():SecretKey{
        val ks=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        (ks.getKey(alias,null) as? SecretKey)?.let{return it}
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply{
            init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    val host:String get()=prefs.getString("host","").orEmpty()
    fun token():String?{
        val blob=prefs.getString("secret",null)?:return null
        return try{
            val data=Base64.decode(blob,Base64.NO_WRAP)
            val cipher=Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,data.copyOfRange(0,12)))
            String(cipher.doFinal(data.copyOfRange(12,data.size)),Charsets.UTF_8)
        }catch(_:Exception){null}
    }
    fun save(ip:String,token:String){
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,key())
        check(cipher.iv.size==12)
        val blob=Base64.encodeToString(cipher.iv+cipher.doFinal(token.toByteArray(Charsets.UTF_8)),Base64.NO_WRAP)
        check(prefs.edit().putString("host",ip).putString("secret",blob).commit())
    }
    fun cloud():XiaomiQrLogin.Session?{
        val blob=prefs.getString("cloud",null)?:return null
        return try{
            val data=Base64.decode(blob,Base64.NO_WRAP)
            val cipher=Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,data.copyOfRange(0,12)))
            val j=org.json.JSONObject(String(cipher.doFinal(data.copyOfRange(12,data.size)),Charsets.UTF_8))
            val region=j.getString("region")
            if(region !in listOf("ru","de","sg","cn","us","tw","in","i2"))return null
            XiaomiQrLogin.Session(j.getString("uid"),j.getString("security"),j.getString("serviceToken"),region,j.getString("did"))
        }catch(_:Exception){null}
    }
    fun saveCloud(s:XiaomiQrLogin.Session){
        val j=org.json.JSONObject().put("uid",s.uid).put("security",s.security).put("serviceToken",s.serviceToken).put("region",s.region).put("did",s.did)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,key())
        check(cipher.iv.size==12)
        val blob=Base64.encodeToString(cipher.iv+cipher.doFinal(j.toString().toByteArray(Charsets.UTF_8)),Base64.NO_WRAP)
        check(prefs.edit().putString("cloud",blob).commit())
    }
    fun clearCloud(){prefs.edit().remove("cloud").apply()}
    fun clear(){prefs.edit().clear().apply()}
}
