package com.tvlyric.stage

import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity

class BluetoothHandoffActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Log.i(
            "KTV-BtHandoff",
            "launched: action=${intent?.action} type=${intent?.type} extras=${intent?.extras?.keySet()}"
        )
        val launch = Intent(this, MainActivity::class.java).apply {
            putExtra(EXTRA_MODE, MODE_BLUETOOTH)
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
        }
        startActivity(launch)
        finish()
    }

    companion object {
        const val EXTRA_MODE = "mode"
        const val MODE_BLUETOOTH = "bluetooth"
    }
}
