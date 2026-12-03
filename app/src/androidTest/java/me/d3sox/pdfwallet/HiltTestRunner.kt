package me.d3sox.pdfwallet

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import androidx.test.runner.AndroidJUnitRunner
import dagger.hilt.android.testing.HiltTestApplication

@Suppress("unused") // referenced as testInstrumentationRunner
class HiltTestRunner : AndroidJUnitRunner() {
    override fun newApplication(cl: ClassLoader?, className: String?, context: Context?): Application =
        super.newApplication(cl, HiltTestApplication::class.java.name, context)

    /**
     * Since Android 15, an app that was just installed gets BOOT_COMPLETED once it starts, which reaches
     * the receivers before a test has created the Hilt component they are injected from.
     */
    override fun onException(obj: Any?, e: Throwable): Boolean {
        if (obj is BroadcastReceiver && e is IllegalStateException && e.message?.startsWith(NO_COMPONENT) == true) {
            // the broadcast is already finished, this keeps it from being finished again
            obj.goAsync()
            return true
        }
        return super.onException(obj, e)
    }

    private companion object {
        const val NO_COMPONENT = "The component was not created."
    }
}
