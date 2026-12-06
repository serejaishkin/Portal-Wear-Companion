package com.xxmrk888ytxx.portal.presentation.standalone

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.OutlinedButton
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TextButton
import androidx.wear.compose.material3.TimeText
import com.serejaishkin.portalcompanion.standalone.PortalPairingStore
import com.serejaishkin.portalcompanion.standalone.PortalStandaloneSession
import com.serejaishkin.portalcompanion.standalone.PortalWatchEvent
import com.xxmrk888ytxx.portal.presentation.theme.PortalTheme
import kotlinx.coroutines.launch

private data class BondedPc(val name: String, val address: String)

@SuppressLint("MissingPermission")
@Composable
fun StandaloneWatchScreen(
    permissionGranted: Boolean,
    onRequestPermission: () -> Unit
) {
    val context = LocalContext.current
    val session = remember { PortalStandaloneSession(context.applicationContext) }
    val store = remember { PortalPairingStore(context.applicationContext) }
    val scope = rememberCoroutineScope()

    var bondedPcs by remember { mutableStateOf<List<BondedPc>>(emptyList()) }
    var selectedPc by remember { mutableStateOf<BondedPc?>(null) }
    var savedPair by remember { mutableStateOf<PortalPairingStore.SavedPair?>(null) }
    var pairingLoaded by remember { mutableStateOf(false) }
    var connected by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var pendingRequest by remember { mutableStateOf(false) }
    var pendingRequestId by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf("Подключите часы к ПК через Bluetooth в настройках Wear OS и Windows.") }

    fun refreshBondedDevices() {
        try {
            val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val adapter = manager?.adapter
            bondedPcs = adapter?.bondedDevices
                ?.map { BondedPc(it.name?.takeIf(String::isNotBlank) ?: "Windows PC", it.address) }
                ?.sortedBy { it.name.lowercase() }
                ?: emptyList()
            if (selectedPc == null) {
                val saved = savedPair
                selectedPc = bondedPcs.firstOrNull { it.address.equals(saved?.macAddress, true) }
                    ?: bondedPcs.firstOrNull()
            }
        } catch (error: Exception) {
            message = error.message ?: "Не удалось получить список Bluetooth-устройств"
        }
    }

    LaunchedEffect(Unit) {
        savedPair = store.load()
        pairingLoaded = true
    }

    LaunchedEffect(permissionGranted, pairingLoaded) {
        if (permissionGranted && pairingLoaded) {
            refreshBondedDevices()
            val saved = savedPair
            if (saved != null) {
                val bonded = bondedPcs.firstOrNull { it.address.equals(saved.macAddress, true) }
                if (bonded != null) {
                    selectedPc = bonded
                    busy = true
                    runCatching { session.connect(saved.macAddress, saved.clientId) }
                        .onSuccess {
                            connected = true
                            message = "Подключено к ${saved.deviceName}"
                        }
                        .onFailure { message = it.message ?: "Не удалось подключиться" }
                    busy = false
                } else {
                    message = "Сохранённый ПК не сопряжён с часами. Сначала выполните Bluetooth-сопряжение в настройках."
                }
            }
        }
    }

    LaunchedEffect(session) {
        session.events.collect { event ->
            when (event) {
                is PortalWatchEvent.ConnectionChanged -> connected = event.connected
                is PortalWatchEvent.UnlockRequested -> {
                    pendingRequest = true
                    pendingRequestId = event.requestId
                    message = "Запрос на разблокировку от Windows"
                }
                is PortalWatchEvent.RequestCancelled -> {
                    pendingRequest = false
                    pendingRequestId = null
                    message = "Запрос на разблокировку отменён"
                }
                is PortalWatchEvent.UnlockResult -> message =
                    if (event.success) "Компьютер разблокирован" else event.reason ?: "Разблокировка не выполнена"
                is PortalWatchEvent.ProtocolError -> message = event.reason
                is PortalWatchEvent.PairingFailed -> message = event.reason
                is PortalWatchEvent.PairingSucceeded -> message = "Сопряжение Portal выполнено"
            }
        }
    }

    DisposableEffect(session) {
        onDispose { session.close() }
    }

    PortalTheme {
        AppScaffold(timeText = { TimeText() }) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Portal", style = MaterialTheme.typography.titleLarge)
                Text(
                    if (connected) "● Подключено" else "○ Не подключено",
                    color = if (connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                )
                Text(message, style = MaterialTheme.typography.bodySmall)

                if (!permissionGranted) {
                    Button(onClick = onRequestPermission, modifier = Modifier.fillMaxWidth()) {
                        Text("Разрешить Bluetooth")
                    }
                } else {
                    Text("Сопряжённые Bluetooth-ПК", style = MaterialTheme.typography.titleSmall)
                    if (bondedPcs.isEmpty()) {
                        Text("ПК не найден. Сначала сопрягите часы и Windows в системных настройках Bluetooth.")
                    } else {
                        bondedPcs.forEach { pc ->
                            Card(
                                onClick = { selectedPc = pc },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(Modifier.padding(10.dp)) {
                                    Text(pc.name)
                                    Text(pc.address, style = MaterialTheme.typography.labelSmall)
                                    if (selectedPc?.address == pc.address) {
                                        Text("Выбрано", color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                        }
                    }

                    TextButton(onClick = { refreshBondedDevices() }, modifier = Modifier.fillMaxWidth()) {
                        Text("Обновить список")
                    }

                    if (!connected) {
                        PairingCodeEntry(
                            enabled = !busy && selectedPc != null,
                            busy = busy,
                            resetKey = connected
                        ) { code ->
                            val pc = selectedPc ?: return@PairingCodeEntry
                            scope.launch {
                                busy = true
                                runCatching {
                                    val clientId = session.pair(pc.address, code)
                                    store.save(PortalPairingStore.SavedPair(pc.address, pc.name, clientId))
                                    savedPair = store.load()
                                    session.connect(pc.address, clientId)
                                }.onSuccess {
                                    connected = true
                                    message = "Сопряжено и подключено к ${pc.name}"
                                }.onFailure {
                                    message = it.message ?: "Ошибка сопряжения"
                                }
                                busy = false
                            }
                        }

                        savedPair?.let { saved ->
                            OutlinedButton(
                                enabled = !busy && selectedPc?.address.equals(saved.macAddress, true),
                                onClick = {
                                    scope.launch {
                                        busy = true
                                        runCatching { session.connect(saved.macAddress, saved.clientId) }
                                            .onSuccess {
                                                connected = true
                                                message = "Подключено к ${saved.deviceName}"
                                            }
                                            .onFailure { message = it.message ?: "Ошибка подключения" }
                                        busy = false
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Подключить сохранённый ПК") }
                        }
                    } else {
                        Button(
                            onClick = {
                                scope.launch {
                                    busy = true
                                    runCatching { session.requestUnlock() }
                                        .onFailure { message = it.message ?: "Не удалось отправить запрос" }
                                    busy = false
                                }
                            },
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Разблокировать ПК") }

                        if (pendingRequest) {
                            val requestId = pendingRequestId
                            Text("Разрешить разблокировку?")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = {
                                    scope.launch {
                                        runCatching { session.respondToUnlock(requestId, true) }
                                            .onFailure { message = it.message ?: "Ошибка ответа" }
                                        pendingRequest = false
                                        pendingRequestId = null
                                    }
                                }) { Text("Да") }
                                OutlinedButton(onClick = {
                                    scope.launch {
                                        runCatching { session.respondToUnlock(requestId, false) }
                                            .onFailure { message = it.message ?: "Ошибка ответа" }
                                        pendingRequest = false
                                        pendingRequestId = null
                                    }
                                }) { Text("Нет") }
                            }
                        }

                        TextButton(
                            onClick = {
                                scope.launch {
                                    session.disconnect()
                                    connected = false
                                    message = "Соединение закрыто"
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Отключиться") }
                    }

                    if (busy) {
                        Spacer(Modifier.height(4.dp))
                        Text("Выполняется…")
                    }
                }
            }
        }
    }
}

@Composable
private fun PairingCodeEntry(
    enabled: Boolean,
    busy: Boolean,
    resetKey: Boolean,
    onPair: (String) -> Unit
) {
    var code by remember { mutableStateOf("") }
    val fieldShape = RoundedCornerShape(12.dp)

    LaunchedEffect(resetKey) {
        if (resetKey) code = ""
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("КОД СОПРЯЖЕНИЯ", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        BasicTextField(
            value = code,
            onValueChange = { input -> code = input },
            modifier = Modifier
                .fillMaxWidth()
                .border(2.dp, MaterialTheme.colorScheme.primary, fieldShape)
                .background(MaterialTheme.colorScheme.primaryContainer, fieldShape)
                .padding(horizontal = 14.dp, vertical = 14.dp),
            textStyle = MaterialTheme.typography.titleMedium.copy(color = MaterialTheme.colorScheme.onPrimaryContainer),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            singleLine = true,
            decorationBox = { inner ->
                if (code.isEmpty()) {
                    Text(
                        "Нажмите и введите код Windows",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
                inner()
            }
        )
        Button(
            enabled = enabled && code.any(Char::isDigit),
            onClick = { onPair(code.filter(Char::isDigit).take(12)) },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (busy) "Подключение…" else "Сопрячь и подключить")
        }
    }
}
