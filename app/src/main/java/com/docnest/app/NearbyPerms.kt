package com.docnest.app

import android.Manifest
import android.app.Activity
import android.os.Build
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

object NearbyPerms {

    fun hasAll(a: Activity): Boolean {
        val perms = required()
        return perms.all { p -> ContextCompat.checkSelfPermission(a, p) == android.content.pm.PackageManager.PERMISSION_GRANTED }
    }

    fun requestAll(a: Activity, reqCode: Int) {
        ActivityCompat.requestPermissions(a, required(), reqCode)
    }

    private fun required(): Array<String> {
        return if (Build.VERSION.SDK_INT >= 32) {
            arrayOf(
                Manifest.permission.BLUETOOTH_ADVERTISE,
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.NEARBY_WIFI_DEVICES
            )
        } else if (Build.VERSION.SDK_INT >= 31) {
            arrayOf(
                Manifest.permission.BLUETOOTH_ADVERTISE,
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.BLUETOOTH_SCAN
            )
        } else if (Build.VERSION.SDK_INT >= 29) {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        } else {
            arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
    }
}
