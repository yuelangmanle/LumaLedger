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
import java.io.ByteArrayOutputStream

/**
 * Strictly In-App Private-AID Chunked NFC HCE Service for Dual-Phone Sync.
 *
 * Key real-device reliability fixes (v4.2.2):
 *  1. Every APDU response is strictly <= 125 bytes (120B chunk + header + SW 9000), preventing
 *     silent short-APDU (>255B) truncation on NXP/ST/Broadcom NFC controllers when multi-channel
 *     pairing tickets carry LAN + Wi-Fi Direct SSID/Pass + Bluetooth identity.
 *  2. Exclusive private AID `F04C554D4153594E43` only: never collides with subway cards, door locks,
 *     or bank/wallet payment AIDs.
 *  3. Responds ONLY while `activeTicketUri` is set inside `DualPhoneSyncScreen`.
 */
class LumaNfcHceService : HostApduService() {

    override fun processCommandApdu(commandApdu: ByteArray?, extras: Bundle?): ByteArray {
        val apdu = commandApdu ?: return SW_ERROR
        val activeUri = activeTicketUri
        if (activeUri.isBlank()) return SW_FILE_NOT_FOUND
        return handleCommandApduBytes(apdu, activeUri)
    }

    override fun onDeactivated(reason: Int) = Unit

    companion object {
        private const val TAG = "LumaNfcHceService"
        private const val CHUNK_SIZE = 120
        const val AID_HEX = "F04C554D4153594E43"

        val LUMA_AID_BYTES = byteArrayOf(
            0xF0.toByte(), 0x4C, 0x55, 0x4D, 0x41, 0x53, 0x59, 0x4E, 0x43
        )
        private val MAGIC_LU = byteArrayOf(0x4C, 0x55) // "LU"
        private val SW_OK = byteArrayOf(0x90.toByte(), 0x00)
        private val SW_FILE_NOT_FOUND = byteArrayOf(0x6A, 0x82.toByte())
        private val SW_WRONG_P1P2 = byteArrayOf(0x6A, 0x86.toByte())
        private val SW_ERROR = byteArrayOf(0x6F, 0x00)

        @Volatile
        var activeTicketUri: String = ""

        fun buildSelectAidCommand(): ByteArray =
            byteArrayOf(0x00, 0xA4.toByte(), 0x04, 0x00, LUMA_AID_BYTES.size.toByte()) +
                LUMA_AID_BYTES +
                byteArrayOf(0x00)

        fun buildGetChunkCommand(chunkIndex: Int): ByteArray =
            byteArrayOf(0x80.toByte(), 0xB0.toByte(), chunkIndex.toByte(), 0x00, 0x00)

        /**
         * Pure, unit-testable APDU state machine for chunked HCE payload delivery.
         */
        fun handleCommandApduBytes(apdu: ByteArray, activeUri: String): ByteArray {
            if (activeUri.isBlank()) return SW_FILE_NOT_FOUND
            val fullBytes = activeUri.toByteArray(Charsets.UTF_8)
            val totalChunks = ((fullBytes.size + CHUNK_SIZE - 1) / CHUNK_SIZE).coerceAtLeast(1).coerceAtMost(32)

            if (matchesSelectAid(apdu, LUMA_AID_BYTES)) {
                val end = minOf(CHUNK_SIZE, fullBytes.size)
                val out = ByteArrayOutputStream(end + 5)
                out.write(MAGIC_LU)
                out.write(totalChunks)
                out.write(fullBytes, 0, end)
                out.write(SW_OK)
                Log.d(TAG, "Served NFC SELECT chunk 0/$totalChunks (${fullBytes.size}B total)")
                return out.toByteArray()
            }

            if (apdu.size >= 4 && apdu[0] == 0x80.toByte() && apdu[1] == 0xB0.toByte()) {
                val idx = apdu[2].toInt() and 0xFF
                if (idx !in 0 until totalChunks) return SW_WRONG_P1P2
                val start = idx * CHUNK_SIZE
                val end = minOf(start + CHUNK_SIZE, fullBytes.size)
                val out = ByteArrayOutputStream((end - start) + 3)
                out.write(idx)
                out.write(fullBytes, start, end - start)
                out.write(SW_OK)
                return out.toByteArray()
            }

            return SW_FILE_NOT_FOUND
        }

        /**
         * Pure, unit-testable Reader-side reassembler using an arbitrary [transceive] transport.
         */
        fun readChunkedUriViaTransceive(transceive: (ByteArray) -> ByteArray?): ReadOutcome {
            val first = transceive(buildSelectAidCommand()) ?: return ReadOutcome.SilentIgnore
            if (!endsWithOk(first)) {
                // Another phone's HCE answered 6A82 (AID not active / not in Host mode)
                return if (first.size >= 2 && first[first.size - 2] == 0x6A.toByte() && first[first.size - 1] == 0x82.toByte()) {
                    ReadOutcome.PeerNotBroadcasting
                } else {
                    ReadOutcome.SilentIgnore
                }
            }
            val bodyLen = first.size - 2
            if (bodyLen <= 0) return ReadOutcome.SilentIgnore

            // Backward compatibility with v4.2.1 single-APDU hosts ("luma://sync..." directly)
            if (bodyLen >= 11 && String(first, 0, 11, Charsets.UTF_8).equals("luma://sync", ignoreCase = true)) {
                val uri = String(first, 0, bodyLen, Charsets.UTF_8)
                return ReadOutcome.TicketUri(uri)
            }

            // v4.2.2 chunked protocol: [0x4C, 0x55, totalChunks, chunk0...]
            if (bodyLen < 3 || first[0] != MAGIC_LU[0] || first[1] != MAGIC_LU[1]) {
                return ReadOutcome.SilentIgnore
            }
            val totalChunks = first[2].toInt() and 0xFF
            if (totalChunks !in 1..32) return ReadOutcome.SilentIgnore

            val assembled = ByteArrayOutputStream(totalChunks * CHUNK_SIZE)
            assembled.write(first, 3, bodyLen - 3)

            for (idx in 1 until totalChunks) {
                val chunkResp = transceive(buildGetChunkCommand(idx)) ?: return ReadOutcome.ReadInterrupted
                if (!endsWithOk(chunkResp) || chunkResp.size < 3) return ReadOutcome.ReadInterrupted
                val respIdx = chunkResp[0].toInt() and 0xFF
                if (respIdx != idx) return ReadOutcome.ReadInterrupted
                assembled.write(chunkResp, 1, chunkResp.size - 3)
            }

            val uri = assembled.toString(Charsets.UTF_8.name())
            return if (uri.startsWith("luma://sync", ignoreCase = true)) {
                ReadOutcome.TicketUri(uri)
            } else {
                ReadOutcome.SilentIgnore
            }
        }

        private fun endsWithOk(resp: ByteArray): Boolean =
            resp.size >= 2 && resp[resp.size - 2] == 0x90.toByte() && resp[resp.size - 1] == 0x00.toByte()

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
    }

    sealed class ReadOutcome {
        data class TicketUri(val uri: String) : ReadOutcome()
        data object PeerNotBroadcasting : ReadOutcome()
        data object ReadInterrupted : ReadOutcome()
        data object SilentIgnore : ReadOutcome()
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
     * Updates the active HCE payload in place WITHOUT tearing down or re-binding preferred service.
     */
    fun updateHostTicketUri(ticketUri: String) {
        LumaNfcHceService.activeTicketUri = ticketUri
    }

    /**
     * Host phone enables private-AID HCE broadcast:
     *  - Explicitly disables ReaderMode FIRST so the NFC controller enters pure Card Emulation mode.
     *  - On Android 15+ (API 35+, including Xiaomi HyperOS 2/3), invokes `setDiscoveryTechnology`
     *    with `FLAG_READER_DISABLE` + `FLAG_LISTEN_NFC_PASSIVE_A` so the chip stops polling and
     *    routes Type-A SELECT straight to our foreground HCE service instead of eSE transit cards.
     *  - Uses static XML AID registration + `setPreferredService` without redundant `registerAidsForService`
     *    (which can reset the AID routing table on HyperOS/MIUI).
     */
    fun enableHostTapBroadcast(activity: Activity, ticketUri: String) {
        LumaNfcHceService.activeTicketUri = ticketUri
        val adapter = runCatching { NfcAdapter.getDefaultAdapter(activity) }.getOrNull() ?: return
        runCatching { adapter.disableReaderMode(activity) }
        if (android.os.Build.VERSION.SDK_INT >= 35) {
            runCatching {
                adapter.setDiscoveryTechnology(
                    activity,
                    NfcAdapter.FLAG_READER_DISABLE,
                    NfcAdapter.FLAG_LISTEN_NFC_PASSIVE_A
                )
            }.onFailure { Log.d(TAG, "setDiscoveryTechnology(listen) skipped: ${it.message}") }
        }
        val component = ComponentName(activity, LumaNfcHceService::class.java)
        runCatching {
            CardEmulation.getInstance(adapter)?.setPreferredService(activity, component)
        }.onFailure { Log.w(TAG, "setPreferredService failed: ${it.message}") }
    }

    fun disableHostTapBroadcast(activity: Activity) {
        LumaNfcHceService.activeTicketUri = ""
        val adapter = runCatching { NfcAdapter.getDefaultAdapter(activity) }.getOrNull() ?: return
        runCatching {
            CardEmulation.getInstance(adapter)?.unsetPreferredService(activity)
        }
        if (android.os.Build.VERSION.SDK_INT >= 35) {
            runCatching { adapter.resetDiscoveryTechnology(activity) }
        }
    }

    /**
     * Reader/Receiver phone enables in-app ReaderMode ONLY while inside Sync Hub:
     *  - Uses `EXTRA_READER_PRESENCE_CHECK_DELAY = 2500ms` so multi-chunk IsoDep APDU transfers never drop mid-flight.
     *  - Uses `FLAG_READER_SKIP_NDEF_CHECK | FLAG_READER_NO_PLATFORM_SOUNDS` so stray transit/door cards stay silent.
     *  - Emits [onProximityNotice] when another Android phone is felt but isn't yet broadcasting as Host.
     */
    fun enableReaderMode(
        activity: Activity,
        onTicketReceived: (SyncPairingTicket) -> Unit,
        onProximityNotice: (String) -> Unit = {}
    ) {
        val adapter = runCatching { NfcAdapter.getDefaultAdapter(activity) }.getOrNull() ?: return
        if (!adapter.isEnabled) return
        if (android.os.Build.VERSION.SDK_INT >= 35) {
            runCatching { adapter.resetDiscoveryTechnology(activity) }
        }
        val flags = NfcAdapter.FLAG_READER_NFC_A or
            NfcAdapter.FLAG_READER_NFC_B or
            NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK or
            NfcAdapter.FLAG_READER_NO_PLATFORM_SOUNDS
        val extras = Bundle().apply {
            putInt(NfcAdapter.EXTRA_READER_PRESENCE_CHECK_DELAY, 2500)
        }
        runCatching {
            adapter.enableReaderMode(activity, { tag ->
                handleDiscoveredTag(activity, tag, onTicketReceived, onProximityNotice)
            }, flags, extras)
        }.onFailure { Log.w(TAG, "enableReaderMode failed: ${it.message}") }
    }

    fun disableReaderMode(activity: Activity) {
        val adapter = runCatching { NfcAdapter.getDefaultAdapter(activity) }.getOrNull() ?: return
        runCatching { adapter.disableReaderMode(activity) }
    }

    private fun handleDiscoveredTag(
        activity: Activity,
        tag: Tag,
        onTicketReceived: (SyncPairingTicket) -> Unit,
        onProximityNotice: (String) -> Unit
    ) {
        val iso = IsoDep.get(tag) ?: return
        try {
            iso.connect()
            iso.timeout = 3500
            when (val outcome = LumaNfcHceService.readChunkedUriViaTransceive { cmd -> iso.transceive(cmd) }) {
                is LumaNfcHceService.ReadOutcome.TicketUri -> {
                    val ticket = SyncPairingTicket.parseFromUriOrText(outcome.uri)
                    if (ticket != null) {
                        activity.runOnUiThread { onTicketReceived(ticket) }
                    }
                }
                LumaNfcHceService.ReadOutcome.PeerNotBroadcasting -> {
                    activity.runOnUiThread {
                        onProximityNotice("已感应到另一台手机靠近！请先在对方手机点击「发起同步（作为主机）」后再轻贴背部")
                    }
                }
                LumaNfcHceService.ReadOutcome.ReadInterrupted -> {
                    activity.runOnUiThread {
                        onProximityNotice("NFC 碰一碰中途移开太快，请背部轻贴保持约 0.5 秒")
                    }
                }
                LumaNfcHceService.ReadOutcome.SilentIgnore -> Unit
            }
        } catch (e: Exception) {
            Log.d(TAG, "NFC IsoDep transceive ignored/interrupted: ${e.message}")
        } finally {
            runCatching { iso.close() }
        }
    }
}
