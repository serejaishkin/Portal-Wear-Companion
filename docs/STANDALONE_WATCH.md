# Standalone Galaxy Watch client

## Goal

The Wear OS app must communicate directly with Portal for Windows. An Android phone and Wear Data Layer must not be required for pairing, device discovery, unlock requests, or approval.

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

## Current implementation status

- [x] Add a direct RFCOMM socket transport on Wear OS. It does not call Wear Data Layer.
- [x] Implement the exact length-prefixed JSON framing used by Portal-Windows.
- [x] Add the Portal service UUID and message builders.
- [x] Declare the watch app as standalone-capable and request Bluetooth permissions in the manifest.
- [x] Keep Android `namespace` values aligned with the existing Kotlin package names while retaining the fork's separate `applicationId`.
- [ ] Request Bluetooth runtime permissions in the UI.
- [ ] Add watch-side pairing flow (enter Windows pairing code and persist returned `clientId`).
- [ ] Add secure local storage for paired PC records.
- [ ] Add reconnect/background connection lifecycle and incoming message handling.
- [ ] Connect the existing watch UI to the direct transport and remove phone-dependent repositories from the active flow.
- [ ] Build and test on Galaxy Watch 4 against a real Portal-Windows host.

## Important pairing constraint

The Windows RFCOMM listener uses Bluetooth encryption with authentication. The watch and PC must first be Bluetooth-bonded at the operating-system level. The Portal application pairing code is a second, application-level step sent over RFCOMM. The watch transport currently connects only to already bonded devices; it does not silently bypass Android's system pairing flow.

## Security notes

- Never log the pairing code or client identifiers.
- Persist the Portal client identifier using encrypted local storage.
- Do not persist a Windows account password on the watch. The Portal Bluetooth protocol authorizes the paired client; account credentials remain managed by the Windows host.
- A failed, stale, or mismatched approval response must never be treated as approval.
