package app.aaps.plugins.sync.wear.wearintegration

import app.aaps.core.data.iob.InMemoryGlucoseValue
import app.aaps.core.data.model.GV
import app.aaps.core.data.model.GlucoseUnit
import app.aaps.core.data.model.SourceSensor
import app.aaps.core.data.model.TrendArrow
import app.aaps.core.interfaces.aps.AutosensDataStore
import app.aaps.core.interfaces.aps.Loop
import app.aaps.core.interfaces.bolus.BatchExecutor
import app.aaps.core.interfaces.bolus.MasterActionExecutor
import app.aaps.core.interfaces.bolus.WizardExecutor
import app.aaps.core.interfaces.db.PersistenceLayer
import app.aaps.core.interfaces.maintenance.ImportExportPrefs
import app.aaps.core.interfaces.nsclient.ProcessedDeviceStatusData
import app.aaps.core.interfaces.pump.PumpStatusProvider
import app.aaps.core.interfaces.queue.CommandQueue
import app.aaps.core.interfaces.receivers.ReceiverStatusStore
import app.aaps.core.interfaces.rx.events.EventMobileToWear
import app.aaps.core.interfaces.rx.weardata.EventData
import app.aaps.core.interfaces.ui.UiInteraction
import app.aaps.core.interfaces.utils.TrendCalculator
import app.aaps.core.objects.runningMode.RunningModeGuard
import app.aaps.core.objects.wizard.QuickWizard
import app.aaps.plugins.sync.SyncStringsValues
import app.aaps.shared.tests.TestBaseWithProfile
import app.aaps.shared.tests.generatedTextResolver
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.Mock
import org.mockito.kotlin.whenever

/**
 * The early send of the current reading, ahead of the full resend.
 *
 * It runs on the bucketed data event, which comes once per calculation - and also from the history
 * browser, whose store is not the live one. So it must send each reading once, at the reading's own
 * time, and nothing until the app has started.
 */
class DataHandlerMobileCurrentBgTest : TestBaseWithProfile() {

    @Mock private lateinit var loop: Loop
    @Mock private lateinit var processedDeviceStatusData: ProcessedDeviceStatusData
    @Mock private lateinit var receiverStatusStore: ReceiverStatusStore
    @Mock private lateinit var quickWizard: QuickWizard
    @Mock private lateinit var trendCalculator: TrendCalculator
    @Mock private lateinit var commandQueue: CommandQueue
    @Mock private lateinit var uiInteraction: UiInteraction
    @Mock private lateinit var persistenceLayer: PersistenceLayer
    @Mock private lateinit var importExportPrefs: ImportExportPrefs
    @Mock private lateinit var pumpStatusProvider: PumpStatusProvider
    @Mock private lateinit var runningModeGuard: RunningModeGuard
    @Mock private lateinit var masterActionExecutor: MasterActionExecutor
    @Mock private lateinit var batchExecutor: BatchExecutor
    @Mock private lateinit var wizardExecutor: WizardExecutor
    @Mock private lateinit var ads: AutosensDataStore

    private lateinit var sut: DataHandlerMobile

    private val readingTime = 1_793_935_612_759L

    @BeforeEach
    fun prepare() {
        val text = generatedTextResolver("sync" to SyncStringsValues::textOf)
        sut = DataHandlerMobile(
            context, rxBus, aapsLogger, text, preferences, config,
            iobCobCalculator, processedTbrEbData, smbGlucoseStatusProvider, profileFunction, profileUtil,
            loop, processedDeviceStatusData, receiverStatusStore, quickWizard, trendCalculator, dateUtil,
            constraintsChecker, activePlugin, commandQueue, fabricPrivacy, uiInteraction,
            persistenceLayer, importExportPrefs, decimalFormatter, pumpStatusProvider,
            ch, runningModeGuard, masterActionExecutor, batchExecutor, wizardExecutor
        )
        whenever(config.appInitialized).thenReturn(true)
        whenever(iobCobCalculator.ads).thenReturn(ads)
        whenever(profileFunction.getUnits()).thenReturn(GlucoseUnit.MGDL)
        newestReading(timestamp = readingTime, value = 149.0)
    }

    /** The live store holding [value] at [timestamp], bucketed on the grid 20 s later. */
    private fun newestReading(timestamp: Long, value: Double) {
        val reading = GV(raw = 0.0, noise = 0.0, value = value, timestamp = timestamp, sourceSensor = SourceSensor.UNKNOWN, trendArrow = TrendArrow.FLAT)
        whenever(ads.bgReadings).thenReturn(listOf(reading))
        whenever(ads.lastBg()).thenReturn(InMemoryGlucoseValue(timestamp = timestamp + 20_000L, value = value))
    }

    /** The glucose values the handler sends to the watch while [block] runs. */
    private fun sentGlucose(block: () -> Unit): List<EventData.SingleBg> {
        val sent = mutableListOf<EventData.SingleBg>()
        val job = CoroutineScope(Dispatchers.Unconfined).launch(start = CoroutineStart.UNDISPATCHED) {
            rxBus.toFlow(EventMobileToWear::class).collect { (it.payload as? EventData.SingleBg)?.let(sent::add) }
        }
        block()
        job.cancel()
        return sent
    }

    @Test
    fun `sends the newest reading at its own time`() {
        val sent = sentGlucose { sut.sendCurrentBg("test") }

        assertThat(sent).hasSize(1)
        assertThat(sent[0].timeStamp).isEqualTo(readingTime)
        assertThat(sent[0].sgv).isEqualTo(149.0)
    }

    @Test
    fun `the same reading is sent once`() {
        // A second bucketed data event for the same reading, from the history browser for example
        val sent = sentGlucose {
            sut.sendCurrentBg("test")
            sut.sendCurrentBg("test")
        }

        assertThat(sent).hasSize(1)
    }

    @Test
    fun `the next reading is sent again`() {
        val sent = sentGlucose {
            sut.sendCurrentBg("test")
            newestReading(timestamp = readingTime + 300_000L, value = 152.0)
            sut.sendCurrentBg("test")
        }

        assertThat(sent.map { it.timeStamp }).containsExactly(readingTime, readingTime + 300_000L).inOrder()
    }

    @Test
    fun `nothing before the app has started`() {
        whenever(config.appInitialized).thenReturn(false)

        assertThat(sentGlucose { sut.sendCurrentBg("test") }).isEmpty()
    }

    @Test
    fun `nothing without a reading`() {
        whenever(ads.bgReadings).thenReturn(emptyList())
        whenever(ads.lastBg()).thenReturn(null)

        assertThat(sentGlucose { sut.sendCurrentBg("test") }).isEmpty()
    }
}
