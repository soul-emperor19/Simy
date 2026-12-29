package app.simy.study

import android.content.Context
import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class LocalAccounts(private val context:Context) {
    private val index=context.getSharedPreferences("accounts",0)
    val current get()=index.getString("active","").orEmpty()
    fun profile(email:String)=context.getSharedPreferences(if(email.isEmpty()) "study" else "user_"+encode(MessageDigest.getInstance("SHA-256").digest(email.toByteArray())),0)
    private fun encode(bytes:ByteArray)=Base64.encodeToString(bytes,Base64.URL_SAFE or Base64.NO_WRAP)
    private fun decode(text:String)=Base64.decode(text,Base64.URL_SAFE or Base64.NO_WRAP)
    fun select(email:String){ index.edit().putString("active",email).apply() }

    fun deleteInactive(email:String){
        require(email.isNotBlank() && email!=current)
        profile(email).edit().clear().apply()
        index.edit().remove("login:$email").apply()
    }

    suspend fun authenticate(email:String,password:String,create:Boolean,name:String,avatar:Int,theme:Int,wall:Int):String? =
        withContext(Dispatchers.Default){
            val record=index.getString("login:$email",null)
            if(create && record!=null) return@withContext "This email already has a profile. Sign in instead."
            val salt=record?.substringBefore(':')?.let(::decode) ?: ByteArray(16).also{SecureRandom().nextBytes(it)}
            val spec=PBEKeySpec(password.toCharArray(),salt,600000,256)
            val hash=try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded }
                finally { spec.clearPassword() }
            if(create){
                val saved=profile(email).edit().putString("name",name).putInt("avatar",avatar)
                    .putInt("theme",theme).putInt("wall",wall).commit()
                if(!saved || !index.edit().putString("login:$email",encode(salt)+":"+encode(hash)).commit())
                    return@withContext "Couldn't save your profile. Please try again."
            } else if(record==null || !MessageDigest.isEqual(hash,decode(record.substringAfter(':')))){
                return@withContext "Check your email and password."
            }
            null
        }
}
