package cl.duoc.syncpass.ui.screens

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import cl.duoc.syncpass.data.AuthSession
import cl.duoc.syncpass.data.FakeSyncPassApi
import cl.duoc.syncpass.data.InscripcionDto
import cl.duoc.syncpass.data.PendingRecord
import cl.duoc.syncpass.data.RecordingStatus
import cl.duoc.syncpass.data.SyncPassRepository
import cl.duoc.syncpass.data.SyncResult
import cl.duoc.syncpass.data.fakeJwt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Sin red disponible (comportamiento por defecto de Robolectric), HomeViewModel
 * debe quedarse con el catalogo de Room y avisar que trabaja fuera de linea.
 *
 * El Main dispatcher real se reemplaza por uno de prueba para no depender del
 * Looper (pausado por defecto en Robolectric) al retomar una corrutina
 * despues de una consulta suspendida a Room.
 */
@RunWith(RobolectricTestRunner::class)
class HomeViewModelTest {
    private lateinit var context: Context
    private lateinit var repository: SyncPassRepository
    private lateinit var viewModel: HomeViewModel

    @Before fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase("syncpass.db")
        context.getSharedPreferences("syncpass_guest", Context.MODE_PRIVATE).edit().clear().commit()
        repository = SyncPassRepository(context)
        viewModel = HomeViewModel(repository)
    }

    @After fun cleanup() {
        context.deleteDatabase("syncpass.db")
        Dispatchers.resetMain()
    }

    @Test fun refreshCatalogFallsBackToCacheWithoutNetwork() = runBlocking {
        viewModel.refreshCatalog()
        val estado = withTimeout(5_000) {
            viewModel.state.first { it.offline && it.message.isNotBlank() }
        }
        assertTrue(estado.offline)
        assertTrue(estado.message.isNotBlank())
    }

    @Test fun refreshPendingReportsZeroWhenQueueIsEmpty() = runBlocking {
        viewModel.refreshPending(null)
        val estado = withTimeout(5_000) {
            viewModel.state.first { true }
        }
        assertEquals(0, estado.pending)
    }

    @Test fun syncWithoutNetworkKeepsWaitingMessage() = runBlocking {
        viewModel.sync()
        val estado = withTimeout(5_000) {
            viewModel.state.first { it.waiting }
        }
        assertTrue(estado.waiting)
        assertTrue(estado.message.contains("Sin conexi"))
    }

    @Test fun refreshPendingCountsQueuedRecordsForOwner() = runBlocking {
        repository.queue(cl.duoc.syncpass.data.PendingRecord(
            owner = "ana", tipo = "encuesta", tallerId = 1, rating = 5))
        viewModel.refreshPending("ana")
        val estado = withTimeout(5_000) { viewModel.state.first { it.pending == 1 } }
        assertEquals(1, estado.pending)
    }
}

/**
 * Cobertura de las ramas EN LINEA de HomeViewModel (sincronizarAlReconectar,
 * refreshInscripciones, refreshResumen) usando el repositorio inyectable con
 * [FakeSyncPassApi]. HomeViewModelTest cubre las ramas sin conexion; esta
 * clase llama a [HomeViewModel.sync] directamente (en vez de depender del
 * Flow real de ConnectivityManager) para forzar el camino en linea.
 */
@RunWith(RobolectricTestRunner::class)
class HomeViewModelOnlineTest {
    private lateinit var context: Context
    private lateinit var api: FakeSyncPassApi
    private lateinit var repository: SyncPassRepository
    private lateinit var viewModel: HomeViewModel

    @Before fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase("syncpass.db")
        context.getSharedPreferences("syncpass_guest", Context.MODE_PRIVATE).edit().clear().commit()
        AuthSession.signOut()
        api = FakeSyncPassApi()
        repository = SyncPassRepository(context, api, { true })
        viewModel = HomeViewModel(repository)
    }

    @After fun cleanup() {
        context.deleteDatabase("syncpass.db")
        AuthSession.signOut()
        Dispatchers.resetMain()
    }

    @Test fun syncOnlineWithNothingPendingJustRefreshesCounts() = runBlocking {
        viewModel.sync()
        val estado = withTimeout(5_000) { viewModel.state.first { !it.waiting } }
        assertEquals(0, estado.pending)
        assertEquals(0, estado.entries)
    }

    @Test fun syncOnlineSendsQueuedBatchAndMarksTicketEnviado() = runBlocking {
        AuthSession.signedIn(fakeJwt("coord-1", listOf("coordinador")), null)
        val aceptado = PendingRecord(owner = "coord-1", tipo = "encuesta", tallerId = 1, rating = 5)
        repository.queue(aceptado)
        api.syncResult = SyncResult(acceptedIds = listOf(aceptado.id))

        viewModel.sync()

        val estado = withTimeout(5_000) { viewModel.state.first { it.ticket == TicketEstado.ENVIADO } }
        assertTrue(estado.message.contains("sincronizado"))
        assertEquals(0, estado.pending)
    }

    @Test fun syncOnlineReportsErrorTicketWhenServerRejectsBatch() = runBlocking {
        AuthSession.signedIn(fakeJwt("coord-2", listOf("coordinador")), null)
        repository.queue(PendingRecord(owner = "coord-2", tipo = "encuesta", tallerId = 1, rating = 5))
        api.syncResult = SyncResult(emptyList())

        viewModel.sync()

        val estado = withTimeout(5_000) { viewModel.state.first { it.ticket != TicketEstado.NINGUNO } }
        assertEquals(TicketEstado.GUARDADO_LOCAL, estado.ticket)
        assertEquals(1, estado.pending)
    }

    @Test fun refreshInscripcionesWithoutTokenIsNoOp() = runBlocking {
        viewModel.refreshInscripciones(null)
        val estado = withTimeout(5_000) { viewModel.state.first { true } }
        assertTrue(estado.inscripcionesPendientes.isEmpty())
        assertTrue(estado.inscripcionesAsistidas.isEmpty())
    }

    @Test fun refreshInscripcionesSplitsPendientesYAsistidasByEstado() = runBlocking {
        api.misInscripcionesResult = listOf(
            InscripcionDto(1, 10, "pendiente"),
            InscripcionDto(2, 20, "asistio"),
        )
        viewModel.refreshInscripciones("token-demo")
        val estado = withTimeout(5_000) { viewModel.state.first { it.inscripcionesPendientes.isNotEmpty() } }
        assertEquals(setOf(10L), estado.inscripcionesPendientes)
        assertEquals(setOf(20L), estado.inscripcionesAsistidas)
    }

    @Test fun refreshResumenTracksAvailabilityPerTaller() = runBlocking {
        api.recordingStatusResult = RecordingStatus(grabado = true, resumenDisponible = true, mensaje = "ok")
        viewModel.refreshResumen(5)
        var estado = withTimeout(5_000) { viewModel.state.first { it.resumenesDisponibles.contains(5L) } }
        assertTrue(estado.resumenesDisponibles.contains(5L))

        api.recordingStatusResult = RecordingStatus(grabado = true, resumenDisponible = false, mensaje = "")
        viewModel.refreshResumen(5)
        estado = withTimeout(5_000) { viewModel.state.first { !it.resumenesDisponibles.contains(5L) } }
        assertFalse(estado.resumenesDisponibles.contains(5L))
    }

    @Test fun descartarTicketClearsConfirmationWithoutTouchingTheMessage() = runBlocking {
        AuthSession.signedIn(fakeJwt("coord-3", listOf("coordinador")), null)
        repository.queue(PendingRecord(owner = "coord-3", tipo = "encuesta", tallerId = 1, rating = 5))
        api.syncResult = SyncResult(acceptedIds = emptyList())
        viewModel.sync()
        withTimeout(5_000) { viewModel.state.first { it.ticket != TicketEstado.NINGUNO } }

        viewModel.descartarTicket()

        val estado = withTimeout(5_000) { viewModel.state.first { it.ticket == TicketEstado.NINGUNO } }
        assertEquals(TicketEstado.NINGUNO, estado.ticket)
    }
}
