package ro.audiotransfer

import android.widget.FrameLayout
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Verifică ce face launcher-ul: construiește RemoteViews-ul widget-ului și îl „umflă” într-o vedere. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WidgetTest {
    @Test
    fun widgetInflates() {
        val ctx = RuntimeEnvironment.getApplication()
        val rv = StatusWidget.buildViews(ctx)
        val v = rv.apply(ctx, FrameLayout(ctx))
        assertNotNull(v)
    }
}
