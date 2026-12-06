package com.xxmrk888ytxx.portal.presentation.mainActivity

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.xxmrk888ytxx.portal.presentation.standalone.StandaloneWatchScreen
import javax.inject.Inject

/**
 * Standalone Wear OS entry point. All PC pairing and unlock traffic goes directly
 * from the watch to Windows over Bluetooth Classic RFCOMM; no phone app is involved.
 */
class MainActivity @Inject constructor() : ComponentActivity() {

    private var permissionGranted = false

    private val bluetoothPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        permissionGranted = grants.values.all { it }
        render()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        permissionGranted = hasBluetoothPermission()
        render()
    }

    override fun onResume() {
        super.onResume()
        val granted = hasBluetoothPermission()
        if (granted != permissionGranted) {
            permissionGranted = granted
            render()
        }
    }

    private fun hasBluetoothPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            (
                ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.BLUETOOTH_CONNECT
                ) == PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.BLUETOOTH_SCAN
                ) == PackageManager.PERMISSION_GRANTED
            )

    private fun render() {
        setContent {
            StandaloneWatchScreen(
                permissionGranted = permissionGranted,
                onRequestPermission = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        bluetoothPermissionLauncher.launch(
                            arrayOf(
                                Manifest.permission.BLUETOOTH_CONNECT,
                                Manifest.permission.BLUETOOTH_SCAN
                            )
                        )
                    }
                }
            )
        }
    }
}
