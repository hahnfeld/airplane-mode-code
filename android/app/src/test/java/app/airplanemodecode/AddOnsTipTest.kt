package app.airplanemodecode

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AddOnsTipTest {
    @Test fun `after setup, until Settings is opened, the tip shows`() =
        assertTrue(AddOnsTip.shows(terminal = true, checklist = false, seen = false, onboarded = true))

    @Test fun `never during setup, over a checklist, or once Settings has been opened`() {
        assertFalse(AddOnsTip.shows(terminal = false, checklist = true, seen = false, onboarded = true), "setup: no terminal yet")
        assertFalse(AddOnsTip.shows(terminal = true, checklist = true, seen = false, onboarded = true), "an add-on's checklist covers the terminal")
        assertFalse(AddOnsTip.shows(terminal = true, checklist = false, seen = true, onboarded = true), "seen: never again")
    }

    @Test fun `the tip says where the add-ons are, in a few words`() {
        assertTrue("⋮" in AddOnsTip.BODY && "Settings" in AddOnsTip.BODY, AddOnsTip.BODY)
        assertTrue(AddOnsTip.BODY.length <= 80, "one or two lines on a phone")
    }

    @Test fun `not over Claude Code's own first run, whose welcome screen needs the room`() {
        assertFalse(AddOnsTip.shows(terminal = true, checklist = false, seen = false, onboarded = false))
        assertFalse(AddOnsTip.onboarded(null), "no config yet")
        assertFalse(AddOnsTip.onboarded("""{"firstStartTime": "2026-12-28T02:59:54Z", "migrationVersion": 15}"""), "first run under way")
        assertTrue(AddOnsTip.onboarded("""{"hasCompletedOnboarding": true, "theme": "dark"}"""))
        assertFalse(AddOnsTip.onboarded("not json"))
    }
}
