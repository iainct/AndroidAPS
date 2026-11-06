package app.aaps.wear.complications.cwf

import app.aaps.wear.data.ComplicationData

/**
 * How long the face waits for quiet after the phone's data changed, before it draws again.
 *
 * The wait is a trailing debounce in `CwfComplicationUpdater`: every new write starts it again, and
 * the face is drawn once the data has been still for that long.
 *
 * Pure on purpose, like [CwfCachePolicy], so the rule can be tested without a watch.
 */
internal object CwfDataQuiet {

    /**
     * The wait when the glucose value itself changed.
     *
     * The glucose value is the one thing the wearer looks at the face for, and it is the reason a
     * sync happens at all. Waiting for the whole sync to settle put it on the face 8 to 10 seconds
     * after it reached the watch. Half a second is enough to take the glucose write together with a
     * write that lands with it, and short enough not to be seen. The rest of the sync still follows
     * [OTHER_DATA_MS], so a reading costs one extra picture, once every five minutes.
     */
    const val NEW_GLUCOSE_MS = 500L

    /**
     * The wait for every other change.
     *
     * The phone writes four times per sync - status, glucose, graph and treatments - and the writes
     * land about a second apart, which is just far enough apart to clear a one second gap one after
     * another. Measured: 13 refreshes in under 3 minutes, each redrawing both halves, for data that
     * arrives roughly once a minute. Waiting a few seconds collapses a sync into a single refresh.
     */
    const val OTHER_DATA_MS = 5_000L

    /**
     * The wait asked of the change from [before] to [after].
     *
     * Only the primary glucose value counts as new glucose. The values of the other two datasets,
     * which an AAPSClient can show, follow [OTHER_DATA_MS] like the rest.
     */
    fun after(before: ComplicationData, after: ComplicationData): Long =
        if (before.bgData != after.bgData) NEW_GLUCOSE_MS else OTHER_DATA_MS
}
