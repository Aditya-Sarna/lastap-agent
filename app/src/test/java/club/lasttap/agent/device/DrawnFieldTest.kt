package club.lasttap.agent.device

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DrawnFieldTest {
    private val drop = "Enter Drop location Input Field. Enter at least 4 characters to start searching."
    private val pickup = "Pickup Location is 12, Example Road, Delhi, India. Double tap to edit."

    @Test fun `tells the drop box from the pickup box`() {
        assertTrue(DrawnField.isDrop(drop))
        assertFalse(DrawnField.isDrop(pickup))
        assertFalse(DrawnField.isDrop("DROP location Select on map"))
        assertTrue(DrawnField.isPickup(pickup))
        assertFalse(DrawnField.isPickup(drop))
    }

    @Test fun `types into an empty drop box while the pickup holds an address`() {
        assertTrue(DrawnField.hasCursor("", drop, listOf(pickup)))
        assertTrue(DrawnField.hasCursor("  ", drop, listOf(pickup)))
        assertTrue(DrawnField.hasCursor("", drop, listOf("Pickup Location is #12, Example Road. Double tap to edit.")))
    }

    @Test fun `does not type into an empty box that could be the pickup`() {
        assertFalse(DrawnField.hasCursor("", drop, listOf("Enter Pickup location Input Field.")))
        assertFalse(DrawnField.hasCursor("", drop, listOf("Pickup Location is . Double tap to edit.")))
        assertFalse(DrawnField.hasCursor("", drop, listOf(pickup, "Enter Pickup location Input Field.")))
        assertFalse(DrawnField.hasCursor("", drop, emptyList()))
    }

    @Test fun `does not type while the cursor is in the pickup address`() {
        assertFalse(DrawnField.hasCursor("12, Example Road, Delhi, India", drop, listOf(pickup)))
        assertFalse(DrawnField.hasCursor("Delhi", "$drop Delhi Airport", listOf(pickup)))
    }

    @Test fun `replaces text that only the drop box shows`() {
        assertTrue(DrawnField.hasCursor("Airport", "$drop Airport", listOf(pickup)))
        assertFalse(DrawnField.hasCursor("Airport", "Some other field Airport", listOf(pickup)))
    }
}
