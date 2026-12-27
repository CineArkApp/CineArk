package app.cineark.tv.feature.player.audio

import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Iec61937RoutingGuardTest {

    private val dtsHdSpec = Iec61937FormatResolver.resolveIec61937Spec(MimeTypes.AUDIO_DTS_HD, 48_000, 8)!!
    private val ac3Spec = Iec61937FormatResolver.resolveIec61937Spec(MimeTypes.AUDIO_AC3, 48_000, 6)!!

    @Test
    fun allowsHbr8ChOnHdmiAdvertisingIec61937() {
        val hdmi = AudioRouteDeviceInfo(
            type = Iec61937RoutePolicy.TYPE_HDMI,
            encodings = setOf(Iec61937FormatResolver.ENCODING_IEC61937, 2),
            channelCounts = setOf(2, 6, 8),
            sampleRates = setOf(48_000, 96_000, 192_000),
        )
        val decision = Iec61937RoutePolicy.evaluateIec61937Route(
            activeDevices = listOf(hdmi),
            allOutputDevices = listOf(hdmi),
        )
        assertTrue(decision.allowed)
        assertTrue(decision.allowHbr8Ch)
        assertTrue(Iec61937RoutePolicy.isSpecAllowedOnRoute(dtsHdSpec, decision))
        assertTrue(Iec61937RoutePolicy.isSpecAllowedOnRoute(ac3Spec, decision))
    }

    @Test
    fun allowsOnlyAdvertisedCodecWhenIecFlagAbsent() {
        val hdmi = AudioRouteDeviceInfo(
            type = Iec61937RoutePolicy.TYPE_HDMI,
            encodings = setOf(C.ENCODING_DTS_HD, 2),
            channelCounts = setOf(2, 8),
            sampleRates = setOf(48_000, 192_000),
        )
        val decision = Iec61937RoutePolicy.evaluateIec61937Route(listOf(hdmi), listOf(hdmi))
        assertTrue(Iec61937RoutePolicy.isSpecAllowedOnRoute(dtsHdSpec, decision))
        assertFalse(Iec61937RoutePolicy.isSpecAllowedOnRoute(ac3Spec, decision))
    }

    @Test
    fun blocksPcmOnlyHdmiMonitor() {
        val monitor = AudioRouteDeviceInfo(
            type = Iec61937RoutePolicy.TYPE_HDMI,
            encodings = setOf(2), // PCM 16-bit only
            channelCounts = setOf(2),
            sampleRates = setOf(48_000),
        )
        val decision = Iec61937RoutePolicy.evaluateIec61937Route(listOf(monitor), listOf(monitor))
        assertTrue(decision.allowed)
        assertFalse(Iec61937RoutePolicy.isSpecAllowedOnRoute(ac3Spec, decision))
        assertFalse(Iec61937RoutePolicy.isSpecAllowedOnRoute(dtsHdSpec, decision))
    }

    @Test
    fun hardBlocksBluetoothHeadphonesAndBuiltInSpeaker() {
        val hdmi = AudioRouteDeviceInfo(
            type = Iec61937RoutePolicy.TYPE_HDMI,
            encodings = setOf(Iec61937FormatResolver.ENCODING_IEC61937),
        )
        val btA2dp = AudioRouteDeviceInfo(type = Iec61937RoutePolicy.TYPE_BLUETOOTH_A2DP)
        val speaker = AudioRouteDeviceInfo(type = 2) // TYPE_BUILTIN_SPEAKER
        val wiredHeadset = AudioRouteDeviceInfo(type = Iec61937RoutePolicy.TYPE_WIRED_HEADSET)
        val usbHeadset = AudioRouteDeviceInfo(type = Iec61937RoutePolicy.TYPE_USB_HEADSET)
        val bleHeadset = AudioRouteDeviceInfo(type = Iec61937RoutePolicy.TYPE_BLE_HEADSET)

        assertFalse(Iec61937RoutePolicy.evaluateIec61937Route(listOf(hdmi, btA2dp), listOf(hdmi, btA2dp)).allowed)
        assertFalse(Iec61937RoutePolicy.evaluateIec61937Route(listOf(hdmi), listOf(hdmi), hasActiveBluetoothOrHeadsetFlag = true).allowed)
        assertFalse(Iec61937RoutePolicy.evaluateIec61937Route(listOf(speaker), listOf(speaker)).allowed)
        assertFalse(Iec61937RoutePolicy.evaluateIec61937Route(listOf(wiredHeadset), listOf(hdmi, wiredHeadset)).allowed)
        assertFalse(Iec61937RoutePolicy.evaluateIec61937Route(listOf(usbHeadset), listOf(hdmi, usbHeadset)).allowed)
        assertFalse(Iec61937RoutePolicy.evaluateIec61937Route(listOf(bleHeadset), listOf(hdmi, bleHeadset)).allowed)
    }

    @Test
    fun spdifOpticalAllows2ChButBlocks8ChHbr() {
        val spdif = AudioRouteDeviceInfo(
            type = Iec61937RoutePolicy.TYPE_LINE_DIGITAL,
            encodings = setOf(Iec61937FormatResolver.ENCODING_IEC61937),
            channelCounts = setOf(2, 6, 8),
            sampleRates = setOf(48_000, 192_000),
        )
        val decision = Iec61937RoutePolicy.evaluateIec61937Route(listOf(spdif), listOf(spdif))
        assertTrue(decision.allowed)
        assertFalse(decision.allowHbr8Ch)
        assertTrue(Iec61937RoutePolicy.isSpecAllowedOnRoute(ac3Spec, decision))
        assertFalse(Iec61937RoutePolicy.isSpecAllowedOnRoute(dtsHdSpec, decision))
    }

    @Test
    fun hdmiArcVsEarcHbrCapability() {
        val arc = AudioRouteDeviceInfo(
            type = Iec61937RoutePolicy.TYPE_HDMI_ARC,
            encodings = setOf(Iec61937FormatResolver.ENCODING_IEC61937),
            channelCounts = setOf(2, 6),
            sampleRates = setOf(48_000, 192_000),
        )
        val arcDecision = Iec61937RoutePolicy.evaluateIec61937Route(listOf(arc), listOf(arc))
        assertTrue(Iec61937RoutePolicy.isSpecAllowedOnRoute(ac3Spec, arcDecision))
        assertFalse(Iec61937RoutePolicy.isSpecAllowedOnRoute(dtsHdSpec, arcDecision))

        val earc = AudioRouteDeviceInfo(
            type = Iec61937RoutePolicy.TYPE_HDMI_EARC,
            encodings = setOf(Iec61937FormatResolver.ENCODING_IEC61937),
            channelCounts = setOf(2, 6, 8),
            sampleRates = setOf(48_000, 192_000),
        )
        val earcDecision = Iec61937RoutePolicy.evaluateIec61937Route(listOf(earc), listOf(earc))
        assertTrue(Iec61937RoutePolicy.isSpecAllowedOnRoute(dtsHdSpec, earcDecision))
    }

    @Test
    fun isUnsafeForActiveIecTrackBlocksNonDigitalOutputsAndAllowsHdmiOrSpdif() {
        assertTrue(Iec61937RoutePolicy.isUnsafeForActiveIecTrack(Iec61937RoutePolicy.TYPE_BUILTIN_SPEAKER))
        assertTrue(Iec61937RoutePolicy.isUnsafeForActiveIecTrack(Iec61937RoutePolicy.TYPE_BUILTIN_SPEAKER_SAFE))
        assertTrue(Iec61937RoutePolicy.isUnsafeForActiveIecTrack(Iec61937RoutePolicy.TYPE_LINE_ANALOG))
        assertTrue(Iec61937RoutePolicy.isUnsafeForActiveIecTrack(Iec61937RoutePolicy.TYPE_USB_DEVICE))
        assertTrue(Iec61937RoutePolicy.isUnsafeForActiveIecTrack(Iec61937RoutePolicy.TYPE_BLUETOOTH_A2DP))
        assertTrue(Iec61937RoutePolicy.isUnsafeForActiveIecTrack(Iec61937RoutePolicy.TYPE_WIRED_HEADPHONES))

        assertFalse(Iec61937RoutePolicy.isUnsafeForActiveIecTrack(Iec61937RoutePolicy.TYPE_HDMI))
        assertFalse(Iec61937RoutePolicy.isUnsafeForActiveIecTrack(Iec61937RoutePolicy.TYPE_HDMI_ARC))
        assertFalse(Iec61937RoutePolicy.isUnsafeForActiveIecTrack(Iec61937RoutePolicy.TYPE_HDMI_EARC))
        assertFalse(Iec61937RoutePolicy.isUnsafeForActiveIecTrack(Iec61937RoutePolicy.TYPE_LINE_DIGITAL))
        assertFalse(Iec61937RoutePolicy.isUnsafeForActiveIecTrack(0))
    }

    @Test
    fun isSpecAllowedOnRoutedDeviceChecksDeviceTypeAndHbrCapability() {
        val hdmiHbr = Iec61937RouteDecision(
            allowed = true,
            allowHbr8Ch = true,
            advertisedEncodings = setOf(Iec61937FormatResolver.ENCODING_IEC61937),
            reason = "HDMI ready",
        )
        val opticalDecision = Iec61937RouteDecision(
            allowed = true,
            allowHbr8Ch = false,
            advertisedEncodings = setOf(Iec61937FormatResolver.ENCODING_IEC61937),
            reason = "Optical ready",
        )
        val pcmOnlyMonitor = Iec61937RouteDecision(
            allowed = true,
            allowHbr8Ch = false,
            advertisedEncodings = setOf(2),
            reason = "PCM only",
        )

        // Speaker / BT / analog block both AC-3 and DTS-HD
        assertFalse(Iec61937RoutePolicy.isSpecAllowedOnRoutedDevice(ac3Spec, Iec61937RoutePolicy.TYPE_BUILTIN_SPEAKER, hdmiHbr))
        assertFalse(Iec61937RoutePolicy.isSpecAllowedOnRoutedDevice(dtsHdSpec, Iec61937RoutePolicy.TYPE_BLUETOOTH_A2DP, hdmiHbr))
        assertFalse(Iec61937RoutePolicy.isSpecAllowedOnRoutedDevice(ac3Spec, Iec61937RoutePolicy.TYPE_LINE_ANALOG, null))

        // Optical allows ordinary AC-3 but hard-blocks 8ch HBR even if routeDecision is null or stale HDMI
        assertTrue(Iec61937RoutePolicy.isSpecAllowedOnRoutedDevice(ac3Spec, Iec61937RoutePolicy.TYPE_LINE_DIGITAL, opticalDecision))
        assertTrue(Iec61937RoutePolicy.isSpecAllowedOnRoutedDevice(ac3Spec, Iec61937RoutePolicy.TYPE_LINE_DIGITAL, null))
        assertFalse(Iec61937RoutePolicy.isSpecAllowedOnRoutedDevice(dtsHdSpec, Iec61937RoutePolicy.TYPE_LINE_DIGITAL, null))
        assertFalse(Iec61937RoutePolicy.isSpecAllowedOnRoutedDevice(dtsHdSpec, Iec61937RoutePolicy.TYPE_LINE_DIGITAL, hdmiHbr))

        // ARC blocks HBR unless routeDecision explicitly exposes 8ch @ 192kHz
        assertTrue(Iec61937RoutePolicy.isSpecAllowedOnRoutedDevice(ac3Spec, Iec61937RoutePolicy.TYPE_HDMI_ARC, null))
        assertFalse(Iec61937RoutePolicy.isSpecAllowedOnRoutedDevice(dtsHdSpec, Iec61937RoutePolicy.TYPE_HDMI_ARC, null))
        assertFalse(Iec61937RoutePolicy.isSpecAllowedOnRoutedDevice(dtsHdSpec, Iec61937RoutePolicy.TYPE_HDMI_ARC, opticalDecision))
        assertTrue(Iec61937RoutePolicy.isSpecAllowedOnRoutedDevice(dtsHdSpec, Iec61937RoutePolicy.TYPE_HDMI_ARC, hdmiHbr))

        // HDMI/eARC allow DTS-HD when decision allows, block on PCM-only monitor
        assertTrue(Iec61937RoutePolicy.isSpecAllowedOnRoutedDevice(dtsHdSpec, Iec61937RoutePolicy.TYPE_HDMI_EARC, hdmiHbr))
        assertFalse(Iec61937RoutePolicy.isSpecAllowedOnRoutedDevice(ac3Spec, Iec61937RoutePolicy.TYPE_HDMI, pcmOnlyMonitor))
    }

    @Test
    fun dualActiveOutputWithSpeakerOrUsbDeviceIsBlockedOnApi33Plus() {
        val hdmi = AudioRouteDeviceInfo(
            type = Iec61937RoutePolicy.TYPE_HDMI,
            encodings = setOf(Iec61937FormatResolver.ENCODING_IEC61937),
            channelCounts = setOf(2, 6, 8),
            sampleRates = setOf(48_000, 192_000),
        )
        val speaker = AudioRouteDeviceInfo(type = Iec61937RoutePolicy.TYPE_BUILTIN_SPEAKER)
        val usbDac = AudioRouteDeviceInfo(type = Iec61937RoutePolicy.TYPE_USB_DEVICE)

        // API 33+ activeDevices containing speaker or USB DAC alongside HDMI must reject IEC61937
        assertFalse(Iec61937RoutePolicy.evaluateIec61937Route(listOf(hdmi, speaker), listOf(hdmi, speaker)).allowed)
        assertFalse(Iec61937RoutePolicy.evaluateIec61937Route(listOf(hdmi, usbDac), listOf(hdmi, usbDac)).allowed)
        // API < 33 fallback (activeDevices empty) still evaluates HDMI when built-in speaker is merely present in allOutputs
        assertTrue(Iec61937RoutePolicy.evaluateIec61937Route(emptyList(), listOf(hdmi, speaker)).allowed)
    }
}
