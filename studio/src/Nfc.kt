package dev.nulldori.eamemu.studio

import android.app.Activity
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Intent
import android.nfc.NfcAdapter
import android.nfc.cardemulation.HostNfcFService
import android.nfc.cardemulation.NfcFCardEmulation
import android.os.*
import android.service.quicksettings.TileService
import android.util.Log
import android.view.WindowManager

class CardService : HostNfcFService() {
    override fun processNfcFPacket(packet: ByteArray, extras: Bundle?): ByteArray? = null
    override fun onDeactivated(reason: Int) {}
}

class WalletTile : TileService() {
    @Suppress("DEPRECATION")
    override fun onClick() {
        val intent = Intent(this, Wallet::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else startActivityAndCollapse(intent)
    }
}

enum class State { IDLE, WAITING, ACTIVE, FAILED, OFF, UNSUPPORTED }

class Reader(private val host: Activity, private val report: (State) -> Unit) {
    private val handler = Handler(Looper.getMainLooper())
    private val component = ComponentName(host, CardService::class.java)
    private var manager: NfcFCardEmulation? = null
    private val delays = longArrayOf(150, 350, 750, 1500)
    private val keepOn = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON

    fun stop() {
        handler.removeCallbacksAndMessages(null)
        host.window.clearFlags(keepOn)
        try {
            manager?.disableService(host)
        } catch (e: RuntimeException) {
            Log.w("Studio", "NFC pause failed", e)
        }
        manager = null
        report(State.IDLE)
    }

    fun start(sid: String?) {
        stop()
        if (sid == null) return
        report(State.WAITING)
        attempt(sid, 0)
    }

    private fun attempt(sid: String, step: Int) {
        handler.postDelayed({
            if (!host.packageManager.hasSystemFeature("android.hardware.nfc.hcef")) {
                report(State.UNSUPPORTED)
                return@postDelayed
            }
            try {
                val adapter = NfcAdapter.getDefaultAdapter(host)
                if (adapter == null || !adapter.isEnabled) {
                    report(State.OFF)
                    return@postDelayed
                }
                val api = NfcFCardEmulation.getInstance(adapter)
                manager = api
                if ((api.getSystemCodeForService(component) == "4000" ||
                        api.registerSystemCodeForService(component, "4000")) &&
                    api.setNfcid2ForService(component, sid) && api.enableService(host, component)) {
                    host.window.addFlags(keepOn)
                    report(State.ACTIVE)
                    return@postDelayed
                }
            } catch (e: RuntimeException) {
                Log.w("Studio", "NFC registration failed", e)
            }
            if (step < delays.lastIndex) attempt(sid, step + 1) else report(State.FAILED)
        }, delays[step])
    }
}
