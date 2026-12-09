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
import android.nfc.tech.Ndef
import android.os.Bundle
import android.util.Log
import java.io.ByteArrayOutputStream

/**
 * Android 8–16 compatible NFC Tap-to-Pair Host Card Emulation (HCE) service.
 * Replaces deprecated Android Beam by emulating BOTH:
 *  1. Private LumaSync AID (`F04C554D4153594E43`) -> single-APDU <40ms handshake when peer is in Sync Hub.
 *  2. Standard NFC Forum Type 4 NDEF Tag AID (`D2760000850101`) -> lets any unlocked Android phone tap
 *     back-to-back and auto-launch LumaLedger via `luma://sync?...` NDEF URI deep link!
 */
class LumaNfcHceService : HostApduService() {

    private var selectedFile: Int = FILE_NONE

    override fun processCommandApdu(commandApdu: ByteArray?, extras: Bundle?): ByteArray {
        val apdu = commandApdu ?: return SW_ERROR
        val activeUri = activeTicketUri
        if (activeUri.isBlank()) return SW_FILE_NOT_FOUND

        // 1. Private LumaSync AID select -> return URI payload immediately in 1 roundtrip!
        if (matchesSelectAid(apdu, LUMA_AID_BYTES)) {
            selectedFile = FILE_PRIVATE
            val payload = activeUri.toByteArray(Charsets.UTF_8)
            Log.d(TAG, "Served private NFC handshake (${payload.size}B)")
            return payload + SW_OK
        }

        // 2. Standard NFC Forum Type 4 Tag NDEF Application select
        if (matchesSelectAid(apdu, NDEF_APP_AID_BYTES)) {
            selectedFile = FILE_NONE
            return SW_OK
        }

        // 3. SELECT FILE (CC = E103, NDEF = E104)
        if (apdu.size >= 7 && apdu[0] == 0x00.toByte() && apdu[1] == 0xA4.toByte() && apdu[2] == 0x00.toByte()) {
            val f1 = apdu[5]
            val f2 = apdu[6]
            return when {
                f1 == 0xE1.toByte() && f2 == 0x03.toByte() -> {
                    selectedFile = FILE_CC
                    SW_OK
                }
                f1 == 0xE1.toByte() && f2 == 0x04.toByte() -> {
                    selectedFile = FILE_NDEF
                    SW_OK
                }
                else -> SW_FILE_NOT_FOUND
            }
        }

        // 4. READ BINARY (00 B0 P1 P2 Le)
        if (apdu.size >= 5 && apdu[0] == 0x00.toByte() && apdu[1] == 0xB0.toByte()) {
            val offset = ((apdu[2].toInt() and 0xFF) shl 8) or (apdu[3].toInt() and 0xFF)
            val le = apdu[4].toInt() and 0xFF
            val data = when (selectedFile) {
                FILE_CC -> CC_FILE
                FILE_NDEF -> buildType4NdefFile(activeUri)
                else -> return SW_FILE_NOT_FOUND
            }
            if (offset >= data.size) return SW_OK
            val end = minOf(data.size, offset + if (le == 0) 256 else le)
            return data.copyOfRange(offset, end) + SW_OK
        }

        return SW_ERROR
    }

    override fun onDeactivated(reason: Int) {
        selectedFile = FILE_NONE
    }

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

    private fun buildType4NdefFile(uri: String): ByteArray {
        val uriBytes = uri.toByteArray(Charsets.UTF_8)
        // Single NDEF URI record: MB=1, ME=1, SR=1, TNF=0x01 (Well-Known), Type="U" (0x55), Payload=[0x00, uriBytes...]
        val payloadLen = 1 + uriBytes.size
        val rec = ByteArrayOutputStream(payloadLen + 6)
        if (payloadLen <= 255) {
            rec.write(0xD1) // MB|ME|SR|TNF=1
            rec.write(0x01) // TYPE_LENGTH = 1
            rec.write(payloadLen)
            rec.write(0x55) // 'U'
            rec.write(0x00) // No URI abbreviation prefix
            rec.write(uriBytes)
        } else {
            rec.write(0xC1) // MB|ME|TNF=1 (non-SR)
            rec.write(0x01)
            rec.write((payloadLen ushr 24) and 0xFF)
            rec.write((payloadLen ushr 16) and 0xFF)
            rec.write((payloadLen ushr 8) and 0xFF)
            rec.write(payloadLen and 0xFF)
            rec.write(0x55)
            rec.write(0x00)
            rec.write(uriBytes)
        }
        val ndefMsg = rec.toByteArray()
        val nlen = ndefMsg.size
        return byteArrayOf(((nlen ushr 8) and 0xFF).toByte(), (nlen and 0xFF).toByte()) + ndefMsg
    }

    companion object {
        private const val TAG = "LumaNfcHceService"
        private const val FILE_NONE = 0
        private const val FILE_CC = 1
        private const val FILE_NDEF = 2
        private const val FILE_PRIVATE = 3

        val LUMA_AID_BYTES = byteArrayOf(
            0xF0.toByte(), 0x4C, 0x55, 0x4D, 0x41, 0x53, 0x59, 0x4E, 0x43
        )
        private val NDEF_APP_AID_BYTES = byteArrayOf(
            0xD2.toByte(), 0x76, 0x00, 0x00, 0x85.toByte(), 0x01, 0x01
        )
        private val SW_OK = byteArrayOf(0x90.toByte(), 0x00)
        private val SW_FILE_NOT_FOUND = byteArrayOf(0x6A, 0x82.toByte())
        private val SW_ERROR = byteArrayOf(0x6F, 0x00)

        // Standard 15-byte Type 4 Tag Capability Container (max R-APDU 0xFF, NDEF file E104, 2048B read-only)
        private val CC_FILE = byteArrayOf(
            0x00, 0x0F, // CCLEN
            0x20,       // Mapping version 2.0
            0x00, 0xFF.toByte(), // MLe
            0x00, 0xFF.toByte(), // MLc
            0x04, 0x06, // NDEF File Control TLV (T=04, L=06)
            0xE1.toByte(), 0x04, // File ID E104
            0x08, 0x00, // Max NDEF size 2048 bytes
            0x00,       // Read access granted without security
            0xFF.toByte() // Write access denied
        )

        @Volatile
        var activeTicketUri: String = ""
    }
}

/**
 * Foreground Activity controller for NFC HCE Preferred Service + ReaderMode tap-to-pair.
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
     * Host phone calls this while waiting for a tap: prioritizes our HCE service over default payment wallet.
     */
    fun enableHostTapBroadcast(activity: Activity, ticketUri: String) {
        LumaNfcHceService.activeTicketUri = ticketUri
        val adapter = runCatching { NfcAdapter.getDefaultAdapter(activity) }.getOrNull() ?: return
        runCatching {
            val ce = CardEmulation.getInstance(adapter)
            ce?.setPreferredService(activity, ComponentName(activity, LumaNfcHceService::class.java))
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
     * Joiner/Reader phone enables ReaderMode while in Sync Hub: touching the host phone reads
     * `luma://sync?...` in <40ms via private AID ISO-DEP with zero system chooser interruption.
     */
    fun enableReaderMode(activity: Activity, onTicketReceived: (SyncPairingTicket) -> Unit) {
        val adapter = runCatching { NfcAdapter.getDefaultAdapter(activity) }.getOrNull() ?: return
        if (!adapter.isEnabled) return
        val flags = NfcAdapter.FLAG_READER_NFC_A or
            NfcAdapter.FLAG_READER_NFC_B or
            NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK
        runCatching {
            adapter.enableReaderMode(activity, { tag ->
                val rawUri = readLumaUriFromTag(tag)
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

    private fun readLumaUriFromTag(tag: Tag): String? {
        // 1. Try fast private LumaSync AID over IsoDep
        IsoDep.get(tag)?.let { iso ->
            try {
                iso.connect()
                iso.timeout = 2500
                val aid = LumaNfcHceService.LUMA_AID_BYTES
                val selectCmd = byteArrayOf(
                    0x00, 0xA4.toByte(), 0x04, 0x00, aid.size.toByte()
                ) + aid + byteArrayOf(0x00)
                val resp = iso.transceive(selectCmd)
                if (resp != null && resp.size >= 2 &&
                    resp[resp.size - 2] == 0x90.toByte() && resp[resp.size - 1] == 0x00.toByte()
                ) {
                    val uriStr = String(resp, 0, resp.size - 2, Charsets.UTF_8)
                    if (uriStr.startsWith("luma://sync", ignoreCase = true)) {
                        return uriStr
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "IsoDep read failed: ${e.message}")
            } finally {
                runCatching { iso.close() }
            }
        }
        // 2. Fallback to standard NDEF tag read
        Ndef.get(tag)?.let { ndef ->
            try {
                ndef.connect()
                val msg = ndef.ndefMessage ?: return null
                for (rec in msg.records) {
                    val uri = rec.toUri()?.toString()
                    if (uri != null && uri.startsWith("luma://sync", ignoreCase = true)) {
                        return uri
                    }
                }
            } catch (_: Exception) {
            } finally {
                runCatching { ndef.close() }
            }
        }
        return null
    }
}
