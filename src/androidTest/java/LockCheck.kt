package app.simy.study

import android.content.Intent
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import org.junit.Assume.assumeTrue
import org.junit.Assert.assertTrue

class LockCheck {
    @Test fun shortSession(){
        val i=InstrumentationRegistry.getInstrumentation()
        assumeTrue(InstrumentationRegistry.getArguments().getString("lockCheck")=="yes")
        val c=i.targetContext
        val activity=i.startActivitySync(Intent(c,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val model=(c.applicationContext as SimyApp).study
        assumeTrue(model.end==0L && isAppLockEnabled(c) && hasUsageAccess(c) && hasOverlayPermission(c))
        val target="com.google.android.apps.youtube.music"
        assumeTrue(target in getLockedPackages(c))
        val launch=c.packageManager.getLaunchIntentForPackage(target)!!
        Thread.sleep(1500)
        try {
            val ui=i.uiAutomation
            fun covered()=android.os.ParcelFileDescriptor.AutoCloseInputStream(
                ui.executeShellCommand("dumpsys window windows")
            ).bufferedReader().use { reader ->
                reader.readText().contains("Simy Focus")
            }
            fun waitFor(expected:Boolean,timeout:Long=5500){
                val deadline=System.currentTimeMillis()+timeout
                while(covered()!=expected && System.currentTimeMillis()<deadline)Thread.sleep(150)
                assertTrue("Expected covered=$expected",covered()==expected)
            }
            val deadline=System.currentTimeMillis()+18000
            i.runOnMainSync {startAppLock(c,deadline)}
            Thread.sleep(1000)
            i.runOnMainSync {activity.startActivity(launch)}
            waitFor(true)
            ui.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME)
            waitFor(false)
            i.runOnMainSync {activity.startActivity(launch)}
            waitFor(true)
            Thread.sleep((deadline-System.currentTimeMillis()+1200).coerceAtLeast(0L))
            waitFor(false)
        } finally {
            i.runOnMainSync {stopAppLock(c)}
        }
    }
}
