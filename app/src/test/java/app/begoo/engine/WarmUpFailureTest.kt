package app.begoo.engine

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.ServiceConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WarmUpFailureTest {
    @Test fun rejectedBindingDoesNotKillWarmUpOrBlockRetries() = runTest {
        val app = RuntimeEnvironment.getApplication()
        var attempts = 0
        val context = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this
            override fun bindService(service: Intent, conn: ServiceConnection, flags: Int): Boolean {
                attempts++
                throw SecurityException("binding denied")
            }
        }
        // Match AppGraph. A regular parent would be cancelled by the async load before await catches it.
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        try {
            val client = EngineClient(context, Components(app), scope)
            repeat(100) {
                client.warmUp()
                testScheduler.runCurrent()
                assertTrue(client.state.value is EngineClient.State.Failed)
            }
            assertEquals(100, attempts)
        } finally {
            scope.cancel()
        }
    }
}
