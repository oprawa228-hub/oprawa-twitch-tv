package com.oprawa.twitchhome

import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LauncherArtworkTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val pm = context.packageManager
    private fun Drawable.render(w: Int, h: Int) = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
        setBounds(0, 0, w, h)
        draw(Canvas(it))
    }

    @Test fun applicationAndLeanbackActivityExposeTheSameTextFreeBanner() {
        val app = context.applicationInfo
        val entry = pm.getActivityInfo(ComponentName(context, MainActivity::class.java), 0)
        assertEquals("Twitch · Oprawa TV", app.loadLabel(pm).toString())
        assertEquals(app.loadLabel(pm).toString(), entry.loadLabel(pm).toString())
        assertNotNull(pm.getLeanbackLaunchIntentForPackage(context.packageName))
        val banner = requireNotNull(entry.loadBanner(pm))
        assertEquals(16 * banner.intrinsicHeight, 9 * banner.intrinsicWidth)
        val actual = banner.render(320,180)
        assertTrue(actual.sameAs(requireNotNull(app.loadBanner(pm)).render(320,180)))
        for (y in 0 until 180) for (x in 0 until 320) {
            val pixel = actual.getPixel(x,y)
            assertEquals(255, Color.alpha(pixel))
            if (Color.green(pixel) > 160) assertTrue(x in 112..207 && y in 38..145)
        }
        assertTrue(Color.green(actual.getPixel(160,88)) > 240)
        for (x in listOf(152,177)) assertTrue(Color.green(actual.getPixel(x,78)) < 120)
    }

    @SdkSuppress(minSdkVersion = 26)
    @Test fun adaptiveAndRoundIconsPreserveBothCutoutsAndTheTail() {
        val icon = context.applicationInfo.loadIcon(pm) as AdaptiveIconDrawable
        val round = requireNotNull(context.getDrawable(R.mipmap.ic_launcher_round)) as AdaptiveIconDrawable
        val bitmap = icon.render(256,256)
        assertTrue(bitmap.sameAs(round.render(256,256)))
        for (x in listOf(116,155)) assertTrue(Color.green(bitmap.getPixel(x,105)) < 125)
        assertTrue(Color.green(bitmap.getPixel(135,105)) > 235)
        assertTrue(Color.green(bitmap.getPixel(93,201)) > 235)
        if (Build.VERSION.SDK_INT >= 33) {
            val mask = requireNotNull(icon.monochrome).render(384,384)
            var white = 0
            for (y in 0 until 384) for (x in 0 until 384) {
                if (Color.alpha(mask.getPixel(x,y)) < 128) continue
                assertTrue(Math.hypot(x-191.5,y-191.5) <= 33.0 * 384 / 108)
                assertTrue(Color.green(bitmap.getPixel(x-64,y-64)) > 125)
                white++
            }
            assertTrue(white in 16_000..24_000)
        }
    }
}
