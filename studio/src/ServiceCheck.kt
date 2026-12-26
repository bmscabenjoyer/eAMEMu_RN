package dev.nulldori.eamemu.studio

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.nfc.cardemulation.HostNfcFService
import android.os.Process
import org.xmlpull.v1.XmlPullParser

// Check our own package only. PackageManager visibility and NFC's internal
// service list are separate, so a successful local check is not activation.
@Suppress("DEPRECATION")
internal fun Activity.serviceCheck(component: ComponentName): String {
    val pm = packageManager
    if (checkSelfPermission(Manifest.permission.NFC) != PackageManager.PERMISSION_GRANTED)
        return "앱 NFC 권한 없음"
    val intent = Intent(HostNfcFService.SERVICE_INTERFACE).setPackage(packageName)
    val info = pm.queryIntentServices(intent, PackageManager.GET_META_DATA)
        .map { it.serviceInfo }
        .firstOrNull { it.name == component.className && it.packageName == component.packageName }
        ?: return "앱 서비스 검색 실패"
    if (!info.exported || info.permission != Manifest.permission.BIND_NFC_SERVICE ||
        info.applicationInfo.uid != Process.myUid()) return "서비스 권한 또는 UID 불일치"
    val config = info.loadXmlMetaData(pm, HostNfcFService.SERVICE_META_DATA)
        ?: return "서비스 설정 누락"
    config.use {
        val ns = "http://schemas.android.com/apk/res/android"
        var root = false
        var system = false
        var random = false
        while (it.next() != XmlPullParser.END_DOCUMENT) {
            if (it.eventType != XmlPullParser.START_TAG) continue
            when (it.name) {
                "host-nfcf-service" -> root = it.depth == 1
                "system-code-filter" -> system = it.getAttributeValue(ns, "name") == "4000"
                "nfcid2-filter" -> random = it.getAttributeValue(ns, "name").equals("random", true)
            }
        }
        if (!root || !system || !random) return "서비스 설정 불일치"
    }
    return "앱 권한·서비스·설정 정상"
}

// Request a package change without ever disabling the service. Restore
// the manifest default on the next repair if it was explicitly enabled.
internal fun Activity.refreshService(component: ComponentName) {
    val pm = packageManager
    val next = when (pm.getComponentEnabledSetting(component)) {
        PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        else -> return
    }
    pm.setComponentEnabledSetting(component, next, PackageManager.DONT_KILL_APP)
}
