package com.serejaishkin.portalcompanion.standalone

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.Closeable
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

sealed interface PortalWatchEvent {
    data class PairingSucceeded(val clientId: String) : PortalWatchEvent
    data class PairingFailed(val reason: String) : PortalWatchEvent
    data class UnlockRequested(val clientId: String, val requestId: String?) : PortalWatchEvent
    data class UnlockResult(val success: Boolean, val reason: String?) : PortalWatchEvent
    data class RequestCancelled(val clientId: String, val requestId: String?) : PortalWatchEvent
    data class ConnectionChanged(val connected: Boolean) : PortalWatchEvent
    data class ProtocolError(val reason: String) : PortalWatchEvent
}

/**
 * Owns a direct watch-to-Windows Portal Bluetooth session.
 *
 * Pairing is a one-shot connection handled by Portal.Host's pairing listener.
 * After pairing succeeds, the caller persists clientId and opens a second,
 * persistent connection to the Windows unlock listener.
 */
class PortalStandaloneSession(
    private val context: Context
) : Closeable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _events = MutableSharedFlow<PortalWatchEvent>(extraBufferCapacity = 32)
    val events = _events.asSharedFlow()

    private var connection: PortalRfcommClient? = null
    private var readJob: Job? = null
    private var activeClientId: String? = null
    private val closed = AtomicBoolean(false)

    /**
     * Pair with a PC while Portal for Windows is showing its Bluetooth pairing code.
     * The Windows PC and watch must already be bonded in system Bluetooth settings.
     */
    suspend fun pair(macAddress: String, pairingCode: String): String {
        require(pairingCode.isNotBlank()) { "Enter the pairing code shown by Portal on Windows" }
        val temporary = PortalRfcommClient.connect(context, macAddress)
        try {
            temporary.send(PortalBtMessages.pairRequest(pairingCode.trim()))
            val response = temporary.receive()
            if (response.optString("type") != "pair_response") {
                throw IOException("Unexpected pairing response: ${response.optString("type")}")
            }
            if (!response.optBoolean("success", false)) {
                val reason = response.optString("error").ifBlank { "Pairing was rejected by Windows" }
                _events.emit(PortalWatchEvent.PairingFailed(reason))
                throw IOException(reason)
            }
            val clientId = response.optString("clientId").trim()
            if (clientId.isBlank()) throw IOException("Windows returned an empty client ID")
            _events.emit(PortalWatchEvent.PairingSucceeded(clientId))
            return clientId
        } finally {
            temporary.close()
        }
    }

    /** Opens the persistent RFCOMM connection for a previously paired Portal client. */
    suspend fun connect(macAddress: String, clientId: String) {
        require(clientId.isNotBlank()) { "Missing Portal client ID" }
        disconnect()
        val socket = PortalRfcommClient.connect(context, macAddress)
        try {
            socket.send(PortalBtMessages.register(clientId))
            connection = socket
            activeClientId = clientId
            _events.emit(PortalWatchEvent.ConnectionChanged(true))
            readJob = scope.launch {
                try {
                    while (!closed.get()) {
                        val message = socket.receive()
                        dispatchIncoming(message, clientId)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    _events.emit(PortalWatchEvent.ProtocolError(error.message ?: "Bluetooth connection failed"))
                } finally {
                    if (connection === socket) {
                        connection = null
                        activeClientId = null
                        _events.emit(PortalWatchEvent.ConnectionChanged(false))
                    }
                    socket.close()
                }
            }
        } catch (error: Exception) {
            socket.close()
            throw error
        }
    }

    /** Client-initiated unlock. Portal for Windows may reject it if host-initiated mode is enforced. */
    suspend fun requestUnlock() {
        val clientId = activeClientId ?: throw IllegalStateException("Not connected to a Portal PC")
        val socket = connection ?: throw IllegalStateException("Not connected to a Portal PC")
        socket.send(PortalBtMessages.unlockRequest(clientId))
    }

    /** Approves or rejects the current Windows-originated unlock prompt. */
    suspend fun respondToUnlock(requestId: String?, approved: Boolean) {
        val clientId = activeClientId ?: throw IllegalStateException("Not connected to a Portal PC")
        val socket = connection ?: throw IllegalStateException("Not connected to a Portal PC")
        socket.send(PortalBtMessages.hostUnlockResponse(clientId, approved, requestId))
    }

    private suspend fun dispatchIncoming(message: JSONObject, expectedClientId: String) {
        when (message.optString("type")) {
            "host_unlock_request" -> {
                val clientId = message.optString("clientId")
                val requestId = message.optString("requestId").takeIf { it.isNotBlank() }
                if (clientId != expectedClientId) {
                    _events.emit(PortalWatchEvent.ProtocolError("Unlock request belongs to another paired client"))
                    return
                }
                _events.emit(PortalWatchEvent.UnlockRequested(clientId, requestId))
            }
            "host_unlock_cancel" -> {
                val clientId = message.optString("clientId")
                if (clientId == expectedClientId) {
                    _events.emit(
                        PortalWatchEvent.RequestCancelled(
                            clientId,
                            message.optString("requestId").takeIf { it.isNotBlank() }
                        )
                    )
                }
            }
            "unlock_response" -> {
                _events.emit(
                    PortalWatchEvent.UnlockResult(
                        success = message.optBoolean("success", false),
                        reason = message.optString("error").takeIf { it.isNotBlank() }
                    )
                )
            }
            else -> _events.emit(
                PortalWatchEvent.ProtocolError("Unknown Portal message: ${message.optString("type")}")
            )
        }
    }

    suspend fun disconnect() {
        readJob?.cancel()
        readJob = null
        connection?.close()
        connection = null
        activeClientId = null
        _events.emit(PortalWatchEvent.ConnectionChanged(false))
    }

    override fun close() {
        if (closed.compareAndSet(false, true)) {
            readJob?.cancel()
            connection?.close()
            connection = null
            scope.cancel()
        }
    }
}
