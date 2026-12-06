# Standalone Galaxy Watch client

## Goal

The Wear OS app communicates directly with Portal for Windows. An Android phone and Wear Data Layer are not required for pairing, connection, unlock requests, or approval.

## Confirmed Windows protocol

The current Portal-Windows source exposes a Bluetooth RFCOMM service:

- SDP service name: `PortalWin`
- RFCOMM UUID: `E0CBF06C-CD8B-4647-BB8A-263B43F0F974`
- Framing: 4-byte big-endian signed integer payload length, followed by UTF-8 JSON.
- Maximum accepted payload: 64 KiB.
- JSON uses camelCase fields and a `type` discriminator.

Messages defined by Portal-Windows `BtMessages.cs` include:

- `pair_request`: `code`
- `pair_response`: `success`, `clientId`, optional `error`
- `register`: `clientId`
- `unlock_request`: `clientId`
- `unlock_response`: `success`, optional `error`
- `host_unlock_request`: `clientId`, optional `requestId`
- `host_unlock_response`: `status`, optional `requestId`
- `host_unlock_cancel`: `clientId`, optional `requestId`

## Implementation status

- [x] Direct RFCOMM transport; no Wear Data Layer is used by the active UI.
- [x] Exact length-prefixed JSON framing and Portal service UUID.
- [x] Standalone Wear app declaration and Bluetooth runtime permission prompt.
- [x] List already bonded Bluetooth devices on the watch.
- [x] Portal pairing-code entry and application-level pairing.
- [x] Store PC MAC, display name, and Portal client ID encrypted with Android Keystore AES-GCM.
- [x] Restore the saved pairing and attempt a direct connection when the app opens.
- [x] Initiate unlock requests from the watch.
- [x] Receive Windows-originated unlock prompts and send approve/reject responses.
- [ ] Background service / persistent connection while the UI is closed.
- [ ] Automatic retry after an unexpected disconnect.
- [ ] Build verification and real Galaxy Watch 4 ↔ Portal-Windows testing.

## First-time setup

1. Pair the Galaxy Watch and Windows PC in the operating system's Bluetooth settings. The current RFCOMM client only connects to already bonded devices.
2. Open Portal on Windows and display its Bluetooth pairing code.
3. Open this app on the watch, grant Bluetooth permission, select the bonded PC, enter the Portal code, and tap **Pair and connect**.
4. Once connected, use **Unlock PC** to initiate an unlock request. Windows-originated requests are shown in the watch UI with approve/reject actions.

System Bluetooth bonding and Portal application pairing are separate steps. The app does not silently bypass Android's system pairing flow.

## Security and limitations

- The pairing code is not persisted.
- The Portal client ID and PC details are encrypted with an Android Keystore AES-GCM key.
- No Windows account password is stored on the watch.
- The connection currently lives only while the app process/session remains active. Background operation and automatic reconnect are not implemented yet.
- Do not consider the feature verified until the APK builds and a real connection is tested against Portal for Windows.
