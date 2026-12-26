package app.airplanemodecode.module.phone

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * The phone screen, letterboxed: at its own shape, as large as fits, in the PiP window and held full size, where
 * Android's bars and the app's own take some of the height. Never squeezed. Sizes from a Pixel 10 Pro (1280 by 2856),
 * whose phone screen is 626 by 1400.
 */
class PhoneScreenSizeTest {
    private fun shape(size: Pair<Int, Int>) = size.first.toDouble() / size.second

    @Test fun `held, below the bars, a little smaller with black at its sides`() {
        val shown = PhoneScreenActivity.within(626 to 1400, 1280, 2500)
        assertEquals(2500, shown.second, "all of the height")
        assertEquals(1117, shown.first)
        assertEquals(shape(626 to 1400), shape(shown), 0.002, "its own shape")
    }

    @Test fun `in the PiP window, which has its shape, all of it`() =
        assertEquals(313 to 700, PhoneScreenActivity.within(626 to 1400, 313, 700))

    @Test fun `a landscape one on an upright phone, across it, black above and below`() {
        val shown = PhoneScreenActivity.within(1400 to 626, 1280, 2500)
        assertEquals(1280, shown.first)
        assertEquals(572, shown.second)
    }
}
