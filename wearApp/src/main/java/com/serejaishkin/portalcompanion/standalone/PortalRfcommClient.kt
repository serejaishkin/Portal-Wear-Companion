package com.serejaishkin.portalcompanion.standalone

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.os.Build
import androidx.core.content.getSystemService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Direct Portal Windows RFCOMM transport.
 *
 * This deliberately does not use Wear Data Layer or a phone-side relay.
 * Windows Portal advertises the PortalWin RFCOMM service with this UUID and
 * exchanges 4-byte big-endian length-prefixed UTF-8 JSON messages.
 */
class PortalRfcommClient private constructor(
    private val socket: BluetoothSocket
) : Closeable {
    private val input = DataInputStream(socket.inputStream)
    private val output = DataOutputStream(socket.outputStream)
    private val closed = AtomicBoolean(false)
    private val writeLock = Any()

    suspend fun send(message: JSONObject) = withContext(Dispatchers.IO) {
        checkOpen()
        val payload = message.toString().toByteArray(Charsets.UTF_8)
        require(payload.isNotEmpty() && payload.size <= MAX_MESSAGE_SIZE) {
            "Portal message size is invalid: ${payload.size}"
        }
        synchronized(writeLock) {
            output.writeInt(payload.size) // DataOutputStream uses big-endian
            output.write(payload)
            output.flush()
        }
    }

    suspend fun receive(): JSONObject = withContext(Dispatchers.IO) {
        checkOpen()
        val length = try {
            input.readInt()
        } catch (e: IOException) {
            close()
            throw e
        }
        if (length !in 1..MAX_MESSAGE_SIZE) {
            close()
            throw IOException("Invalid Portal message length: $length")
        }
        val payload = ByteArray(length)
        input.readFully(payload)
        try {
            JSONObject(payload.toString(Charsets.UTF_8))
        } catch (e: Exception) {
            throw IOException("Invalid Portal JSON message", e)
        }
    }

    private fun checkOpen() {
        check(!closed.get() && socket.isConnected) { "Portal Bluetooth connection is closed" }
    }

    override fun close() {
        if (closed.compareAndSet(false, true)) {
            try { socket.close() } catch (_: IOException) { }
        }
    }

    companion object {
        const val SERVICE_UUID = "E0CBF06C-CD8B-4647-BB8A-263B43F0F974"
        const val SERVICE_NAME = "PortalWin"
        const val MAX_MESSAGE_SIZE = 64 * 1024

        /**
         * Connects to an already bonded Windows Bluetooth device.
         * Pair/bond the watch and PC in Wear OS / Windows Bluetooth settings first.
         */
        @SuppressLint("MissingPermission")
        suspend fun connect(context: Context, macAddress: String): PortalRfcommClient =
            withContext(Dispatchers.IO) {
                val manager = context.getSystemService<BluetoothManager>()
                    ?: throw IllegalStateException("Bluetooth is not supported on this watch")
                val adapter: BluetoothAdapter = manager.adapter
                    ?: throw IllegalStateException("Bluetooth adapter is unavailable")

                if (!adapter.isEnabled) {
                    throw IllegalStateException("Enable Bluetooth on the watch")
                }

                val normalizedAddress = macAddress.trim()
                require(BluetoothAdapter.checkBluetoothAddress(normalizedAddress)) {
                    "Invalid Bluetooth MAC address"
                }

                val device: BluetoothDevice = adapter.bondedDevices
                    .firstOrNull { it.address.equals(normalizedAddress, ignoreCase = true) }
                    ?: throw IllegalArgumentException(
                        "PC is not paired with this watch. Pair it in Bluetooth settings first."
                    )

                adapter.cancelDiscovery()
                val socket = device.createRfcommSocketToServiceRecord(UUID.fromString(SERVICE_UUID))
                try {
                    socket.connect()
                    PortalRfcommClient(socket)
                } catch (error: Exception) {
                    try { socket.close() } catch (_: IOException) { }
                    throw error
                }
            }
    }
}

/** Message names and fields implemented by Portal-Windows BtMessages.cs. */
object PortalBtMessages {
    fun pairRequest(code: String) = JSONObject()
        .put("type", "pair_request")
        .put("code", code)

    // Match the original Android Portal BluetoothDriver exactly:
    // registration identifies the connected client by the paired Bluetooth device;
    // the original client sends only the type discriminator.
    fun register() = JSONObject()
        .put("type", "register")

    fun unlockRequest(clientId: String) = JSONObject()
        .put("type", "unlock_request")
        .put("clientId", clientId)

    fun hostUnlockResponse(clientId: String, approved: Boolean, requestId: String?) = JSONObject()
        .put("type", "host_unlock_response")
        .put("clientId", clientId)
        .put("status", if (approved) "ok" else "rejected")
        // The original Android Portal client serializes nullable requestId as JSON null.
        .put("requestId", requestId ?: JSONObject.NULL)

    fun hostUnlockCancel(clientId: String, requestId: String?) = JSONObject()
        .put("type", "host_unlock_cancel")
        .put("clientId", clientId)
        .apply { if (!requestId.isNullOrBlank()) put("requestId", requestId) }
}
