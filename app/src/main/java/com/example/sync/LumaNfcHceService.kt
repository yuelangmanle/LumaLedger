package com.example.sync

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.cardemulation.CardEmulation
import android.nfc.cardemulation.HostApduService
import android.nfc.tech.IsoDep
import android.os.Bundle
import android.util.Log

/**
 * Strictly In-App Private-AID NFC Tap-to-Pair Host Card Emulation (HCE) Service.
 *
 * Security & Anti-Mis-Trigger Design:
 *  - Emulates ONLY LumaLedger's exclusive private AID (`F04C554D4153594E43`).
 *  - Does NOT claim public Type 4 NDEF (`D2760000850101`) or payment/transit AIDs, so subway gates,
 *    smart door locks, bank POS terminals, and Xiaomi/Huawei/Samsung Pay wallets NEVER collide with it.
 *  - Active ONLY while the user is inside the Dual-Phone Sync Hub (`activeTicketUri` non-blank &
 *    foreground preferred service bound). Returns `6A82` immediately whenever outside the Sync Hub.
 */
class LumaNfcHceService : HostApduService() {

    override fun processCommandApdu(commandApdu: ByteArray?, extras: Bundle?): ByteArray {
        val apdu = commandApdu ?: return SW_ERROR
        val activeUri = activeTicketUri
        if (activeUri.isBlank()) return SW_FILE_NOT_FOUND

        if (matchesSelectAid(apdu, LUMA_AID_BYTES)) {
            val payload = activeUri.toByteArray(Charsets.UTF_8)
            Log.d(TAG, "Served in-app private NFC handshake (${payload.size}B)")
            return payload + SW_OK
        }
        return SW_FILE_NOT_FOUND
    }

    override fun onDeactivated(reason: Int) = Unit

    private fun matchesSelectAid(apdu: ByteArray, aid: ByteArray): Boolean {
        if (apdu.size < 5 + aid.size) return false
        if (apdu[0] != 0x00.toByte() || apdu[1] != 0xA4.toByte() || apdu[2] != 0x04.toByte()) return false
        val lc = apdu[4].toInt() and 0xFF
        if (lc != aid.size) return false
        for (i in aid.indices) {
            if (apdu[5 + i] != aid[i]) return false
        }
        return true
    }

    companion object {
        private const val TAG = "LumaNfcHceService"

        val LUMA_AID_BYTES = byteArrayOf(
            0xF0.toByte(), 0x4C, 0x55, 0x4D, 0x41, 0x53, 0x59, 0x4E, 0x43
        )
        private val SW_OK = byteArrayOf(0x90.toByte(), 0x00)
        private val SW_FILE_NOT_FOUND = byteArrayOf(0x6A, 0x82.toByte())
        private val SW_ERROR = byteArrayOf(0x6F, 0x00)

        @Volatile
        var activeTicketUri: String = ""
    }
}

/**
 * Strictly Foreground-Scoped In-App NFC Controller.
 * Both HCE broadcast and ReaderMode are bound ONLY while DualPhoneSyncScreen is visible on screen,
 * and completely released in `onDispose` so normal phone NFC (transit/access cards) is never affected.
 */
object LumaNfcController {
    private const val TAG = "LumaNfcController"

    data class NfcHardwareStatus(
        val hasNfcHardware: Boolean,
        val isNfcEnabled: Boolean,
        val supportsHce: Boolean
    )

    fun checkStatus(context: Context): NfcHardwareStatus {
        val pm = context.packageManager
        val hasNfc = pm.hasSystemFeature(PackageManager.FEATURE_NFC)
        val hasHce = pm.hasSystemFeature(PackageManager.FEATURE_NFC_HOST_CARD_EMULATION)
        val adapter = runCatching { NfcAdapter.getDefaultAdapter(context) }.getOrNull()
        return NfcHardwareStatus(
            hasNfcHardware = hasNfc && adapter != null,
            isNfcEnabled = adapter?.isEnabled == true,
            supportsHce = hasHce
        )
    }

    /**
     * Host phone calls this ONLY while actively waiting in Sync Hub:
     * foreground-prioritizes our private AID HCE service without affecting background wallet defaults.
     */
    fun enableHostTapBroadcast(activity: Activity, ticketUri: String) {
        LumaNfcHceService.activeTicketUri = ticketUri
        val adapter = runCatching { NfcAdapter.getDefaultAdapter(activity) }.getOrNull() ?: return
        runCatching {
            CardEmulation.getInstance(adapter)
                ?.setPreferredService(activity, ComponentName(activity, LumaNfcHceService::class.java))
        }.onFailure { Log.w(TAG, "setPreferredService failed: ${it.message}") }
    }

    fun disableHostTapBroadcast(activity: Activity) {
        LumaNfcHceService.activeTicketUri = ""
        val adapter = runCatching { NfcAdapter.getDefaultAdapter(activity) }.getOrNull() ?: return
        runCatching {
            CardEmulation.getInstance(adapter)?.unsetPreferredService(activity)
        }
    }

    /**
     * Reader/Joiner phone enables silent ReaderMode ONLY while inside Sync Hub:
     *  - Uses `FLAG_READER_SKIP_NDEF_CHECK | FLAG_READER_NO_PLATFORM_SOUNDS` so accidentally brushing
     *    a subway card, access card, or bank card makes ZERO noise and triggers ZERO system popups!
     *  - Only accepts tags that answer LumaLedger's exclusive private AID with a valid `luma://sync` URI.
     */
    fun enableReaderMode(activity: Activity, onTicketReceived: (SyncPairingTicket) -> Unit) {
        val adapter = runCatching { NfcAdapter.getDefaultAdapter(activity) }.getOrNull() ?: return
        if (!adapter.isEnabled) return
        val flags = NfcAdapter.FLAG_READER_NFC_A or
            NfcAdapter.FLAG_READER_NFC_B or
            NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK or
            NfcAdapter.FLAG_READER_NO_PLATFORM_SOUNDS
        runCatching {
            adapter.enableReaderMode(activity, { tag ->
                val rawUri = readPrivateLumaUriFromTag(tag)
                val ticket = SyncPairingTicket.parseFromUriOrText(rawUri)
                if (ticket != null) {
                    activity.runOnUiThread { onTicketReceived(ticket) }
                }
            }, flags, null)
        }.onFailure { Log.w(TAG, "enableReaderMode failed: ${it.message}") }
    }

    fun disableReaderMode(activity: Activity) {
        val adapter = runCatching { NfcAdapter.getDefaultAdapter(activity) }.getOrNull() ?: return
        runCatching { adapter.disableReaderMode(activity) }
    }

    private fun readPrivateLumaUriFromTag(tag: Tag): String? {
        val iso = IsoDep.get(tag) ?: return null
        return try {
            iso.connect()
            iso.timeout = 2200
            val aid = LumaNfcHceService.LUMA_AID_BYTES
            val selectPrivate = byteArrayOf(
                0x00, 0xA4.toByte(), 0x04, 0x00, aid.size.toByte()
            ) + aid + byteArrayOf(0x00)
            val resp = iso.transceive(selectPrivate)
            if (resp != null && resp.size > 2 &&
                resp[resp.size - 2] == 0x90.toByte() && resp[resp.size - 1] == 0x00.toByte()
            ) {
                val uriStr = String(resp, 0, resp.size - 2, Charsets.UTF_8)
                if (uriStr.startsWith("luma://sync", ignoreCase = true)) uriStr else null
            } else {
                null
            }
        } catch (e: Exception) {
            Log.d(TAG, "Non-Luma NFC tag ignored silently: ${e.message}")
            null
        } finally {
            runCatching { iso.close() }
        }
    }
}
