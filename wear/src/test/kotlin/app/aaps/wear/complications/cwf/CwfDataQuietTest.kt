package app.aaps.wear.complications.cwf

import app.aaps.wear.data.ComplicationData
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

/**
 * How long the face waits after the phone's data changed.
 *
 * Waiting for a whole sync to settle put a new glucose value on the face 8 to 10 seconds after it
 * reached the watch. The glucose value itself now gets a short wait; the rest of a sync keeps the
 * long one that stops it from drawing the face four times.
 */
class CwfDataQuietTest {

    private val before = ComplicationData()

    @Test
    fun `a new glucose value is drawn after a short wait`() {
        val after = before.copy(bgData = before.bgData.copy(timeStamp = 1_000L, sgv = 120.0, sgvString = "120"))

        assertThat(CwfDataQuiet.after(before, after)).isEqualTo(CwfDataQuiet.NEW_GLUCOSE_MS)
    }

    @Test
    fun `the rest of a sync keeps the long wait`() {
        // Status, graph and treatments land in the same sync as the glucose value
        val after = before.copy(statusData = before.statusData.copy(iobSum = "1.23"))

        assertThat(CwfDataQuiet.after(before, after)).isEqualTo(CwfDataQuiet.OTHER_DATA_MS)
    }

    @Test
    fun `the same glucose value sent again keeps the long wait`() {
        // The full resend sends the reading that the early send already delivered
        val glucose = before.bgData.copy(timeStamp = 1_000L, sgv = 120.0, sgvString = "120")
        val first = before.copy(bgData = glucose)
        val again = first.copy(statusData = first.statusData.copy(iobSum = "1.23"), bgData = glucose.copy())

        assertThat(CwfDataQuiet.after(first, again)).isEqualTo(CwfDataQuiet.OTHER_DATA_MS)
    }

    @Test
    fun `the other datasets keep the long wait`() {
        // The values an AAPSClient can show beside the primary one
        val after = before.copy(bgData1 = before.bgData1.copy(timeStamp = 1_000L, sgv = 120.0))

        assertThat(CwfDataQuiet.after(before, after)).isEqualTo(CwfDataQuiet.OTHER_DATA_MS)
    }

    @Test
    fun `the short wait is shorter than one write after another`() {
        // The phone's writes land about a second apart, so the short wait must end between two of them
        assertThat(CwfDataQuiet.NEW_GLUCOSE_MS).isLessThan(1_000L)
        assertThat(CwfDataQuiet.NEW_GLUCOSE_MS).isLessThan(CwfDataQuiet.OTHER_DATA_MS)
    }
}
