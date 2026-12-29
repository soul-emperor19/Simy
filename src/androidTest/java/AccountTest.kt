package app.simy.study

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class AccountTest {
    @Test fun sessionAndProfileIsolation() {
        val app=InstrumentationRegistry.getInstrumentation().targetContext
        val prefix="test-"+UUID.randomUUID()
        val files=mutableSetOf<String>()
        val context=object:android.content.ContextWrapper(app){
            override fun getSharedPreferences(name:String,mode:Int):android.content.SharedPreferences {
                files.add(prefix+name)
                return app.getSharedPreferences(prefix+name,mode)
            }
        }
        val store=LocalAccounts(context)
        val email="${UUID.randomUUID()}@example.test"
        val password=UUID.randomUUID().toString()
        val guest=store.profile("").all
        try { runBlocking {
            assertNull(store.authenticate(email,password,true,"Alex",3,2,1))
            assertNotNull(store.authenticate(email,password,true,"Other",0,0,0))
            store.select(email)
            assertEquals(email,LocalAccounts(context).current)
            store.profile(email).edit().putInt("total",25).commit()
            store.select("")
            assertEquals("",LocalAccounts(context).current)
            assertEquals(guest,store.profile("").all)
            assertNotNull(store.authenticate(email,password+"x",false,"",0,0,0))
            assertNull(store.authenticate(email,password,false,"",0,0,0))
            store.select(email)
            val p=store.profile(store.current)
            assertEquals("Alex",p.getString("name",""))
            assertEquals(3,p.getInt("avatar",-1))
            assertEquals(2,p.getInt("theme",-1))
            assertEquals(1,p.getInt("wall",-1))
            assertEquals(25,p.getInt("total",0))
            store.select("")
            store.deleteInactive(email)
            assertTrue(store.profile(email).all.isEmpty())
            assertNotNull(store.authenticate(email,password,false,"",0,0,0))
            assertEquals(guest,store.profile("").all)
        } } finally { files.forEach { app.deleteSharedPreferences(it) } }
    }
}
