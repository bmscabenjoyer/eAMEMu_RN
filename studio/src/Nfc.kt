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

class StudioNfcFService : HostNfcFService() {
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
    private val component = ComponentName(host, StudioNfcFService::class.java)
    private var manager: NfcFCardEmulation? = null
    private val delays = longArrayOf(150, 350, 750, 1500)
    private val keepOn = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON

    var failure = ""
        private set

    var detail = ""
        private set

    fun repair(sid: String) {
        stop()
        try {
            host.refreshService(component)
        } catch (e: RuntimeException) {
            failure = "N2-S · 서비스 갱신"
            detail = e.javaClass.simpleName
            report(State.FAILED)
            return
        }
        report(State.WAITING)
        // Android batches package change notifications. stop() cancels this
        // callback on pause, card switch, or deactivation.
        handler.postDelayed({ start(sid) }, 10500L)
    }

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
        failure = ""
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
                detail = ""
                failure = "N1 · NFC 초기화"
                val adapter = NfcAdapter.getDefaultAdapter(host)
                if (adapter == null || !adapter.isEnabled) {
                    report(State.OFF)
                    return@postDelayed
                }
                val api = NfcFCardEmulation.getInstance(adapter)
                manager = api
                if (activate(api, sid)) {
                    host.window.addFlags(keepOn)
                    failure = ""
                    report(State.ACTIVE)
                    return@postDelayed
                }
            } catch (e: RuntimeException) {
                failure += when (e) {
                    is SecurityException -> " (권한)"
                    is IllegalArgumentException -> " (요청 오류)"
                    is UnsupportedOperationException -> " (미지원)"
                    else -> " (시스템 오류)"
                }
                detail += " · ${e.javaClass.simpleName}"
                Log.w("Studio", "$failure ${e.javaClass.simpleName}")
            }
            if (step < delays.lastIndex) {
                attempt(sid, step + 1)
            } else {
                if (failure.startsWith("N2-S")) {
                    val check = try { host.serviceCheck(component) }
                        catch (e: Exception) { "앱 설정 확인 실패 (${e.javaClass.simpleName})" }
                    detail = "$check\n$detail"
                }
                report(State.FAILED)
            }
        }, delays[step])
    }

    private fun activate(api: NfcFCardEmulation, sid: String): Boolean {
        // The APK already declares 4000. Match the original registration order.
        failure = "N2-R · 코드 등록"
        val registered = api.registerSystemCodeForService(component, "4000")
        if (!registered) {
            failure = "N2-Q · 코드 조회"
            val code = api.getSystemCodeForService(component)
            if (code != null && code != "4000") {
                failure = "N2-C · 코드 불일치"
                detail = "Android가 다른 시스템 코드를 반환했습니다."
                return false
            }
            // A missing response is not proof of registration. Require the
            // card ID and foreground service to succeed independently below.
            if (code == null) detail = "시스템 코드 응답 없음"
        }

        // Android may refuse writes while the phone is in a reader's field.
        // Never enable a different card if changing NFCID2 was rejected.
        failure = "N3 · 카드 ID"
        fun matches() = sid.equals(api.getNfcid2ForService(component), ignoreCase = true)
        if (!matches() && !api.setNfcid2ForService(component, sid) && !matches()) {
            if (detail.isNotEmpty()) {
                failure = "N2-S · 서비스 응답"
                detail += " · 카드 ID 등록도 실패했습니다."
            }
            return false
        }

        failure = "N4 · 서비스 활성화"
        return api.enableService(host, component)
    }
}
