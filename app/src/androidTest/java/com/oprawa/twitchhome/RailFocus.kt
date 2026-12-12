package com.oprawa.twitchhome

import android.os.SystemClock
import androidx.test.uiautomator.By
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import java.util.regex.Pattern

// The emulator can keep a mixture of expanded and collapsed Compose nodes in the
// accessibility cache while the rail animates. Re-read the current window without moving focus.
internal fun refreshAccessibility() {
    if (android.os.Build.VERSION.SDK_INT >= 34) {
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation.clearCache()
    }
}

// Shortcuts for followed channels are inserted before Settings when signed in.
internal val railDestinations = listOf(
    "Поиск", "Главная", "Каналы", "Записи", "Категории", "Рекомендации", "Настройки",
)

private val railLabel = Pattern.compile(
    railDestinations.joinToString("|") { Pattern.quote(it) } + "|[^,]+, (?:в эфире, .+|офлайн)"
)

// Compose can put the description on a child of the unnamed focused control.
// The identically worded title in the overlapping catalog has no button semantics.
internal fun ownsRemoteFocus(target: UiObject2): Boolean {
    var node: UiObject2? = target
    while (node != null) {
        if (node.isFocusable) return node.isFocused
        node = node.parent
    }
    return false
}

internal fun focusedRailItem(device: UiDevice): UiObject2? {
    // The expand transition can replace the accessibility node between discovery and the focus read.
    repeat(3) {
        try {
            refreshAccessibility()
            return device.findObject(By.focused(true).desc(railLabel))
                ?: device.findObjects(By.desc(railLabel)).firstOrNull(::ownsRemoteFocus)
        } catch (_: StaleObjectException) {
            SystemClock.sleep(30)
        }
    }
    return null
}

internal fun UiDevice.awaitNode(selector: androidx.test.uiautomator.BySelector, timeoutMs: Long, present: Boolean = true): Boolean {
    val deadline = SystemClock.elapsedRealtime() + timeoutMs
    do {
        refreshAccessibility()
        if (hasObject(selector) == present) return true
        SystemClock.sleep(70)
    } while (SystemClock.elapsedRealtime() < deadline)
    return false
}
