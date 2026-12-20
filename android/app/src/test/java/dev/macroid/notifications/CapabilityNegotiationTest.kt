package dev.macroid.notifications

import dev.macroid.protocol.Capabilities
import dev.macroid.protocol.DeviceHello
import dev.macroid.protocol.Envelope
import dev.macroid.protocol.MacroidJson
import dev.macroid.protocol.MessageTypes
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CapabilityNegotiationTest {
    @Test
    fun localHelloAdvertisesNotificationMirror() {
        assertTrue(DeviceHello.V1_CAPABILITIES.contains(Capabilities.NOTIFICATION_MIRROR))
        assertTrue(DeviceHello.V1_CAPABILITIES.contains(Capabilities.CLIPBOARD_TEXT))
        assertTrue(DeviceHello.V1_CAPABILITIES.contains("action.invoke"))
        assertTrue(DeviceHello.V1_CAPABILITIES.contains(Capabilities.FILE_DROP))
        assertTrue(DeviceHello.V1_CAPABILITIES.contains(Capabilities.SCREEN_VIEW))
        assertTrue(DeviceHello.V1_CAPABILITIES.contains(Capabilities.TERMINAL_SHELL))
        assertTrue(DeviceHello.V1_CAPABILITIES.contains(Capabilities.SCREEN_CONTROL))
    }

    @Test
    fun helloHandlerRecordsPeerCapabilities() = runBlocking {
        var recorded: DeviceHello? = null
        val handler = DeviceHelloHandler { recorded = it }
        val hello = DeviceHello(
            deviceId = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
            deviceName = "My Mac",
            platform = "macos",
            appVersion = "0.1.0",
            capabilities = listOf(
                Capabilities.CLIPBOARD_TEXT,
                Capabilities.NOTIFICATION_MIRROR
            )
        )
        handler.handle(
            Envelope(
                id = "550e8400-e29b-41d4-a716-446655440001",
                type = MessageTypes.DEVICE_HELLO,
                timestamp = "2026-12-19T13:00:00.000Z",
                sourceDeviceId = hello.deviceId,
                payload = MacroidJson.format.encodeToJsonElement(DeviceHello.serializer(), hello).jsonObject
            )
        )
        assertTrue(recorded!!.capabilities.contains(Capabilities.NOTIFICATION_MIRROR))
    }

    @Test
    fun engineRequiresPeerNotificationMirror() {
        val engine = NotificationMirrorEngine(
            ownPackage = "dev.macroid",
            localDeviceId = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
            mirroringEnabled = { true },
            fullTextEnabled = { false },
            peerSupportsMirror = { false },
            send = {},
            access = InMemoryNotificationAccess()
        )
        assertFalse(engine.canSend())
    }
}
