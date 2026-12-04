package io.asherman.enlight.wear.data

import com.google.gson.JsonNull
import com.google.gson.JsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WearJsonTest {
    @Test
    fun parseControls_deserializesPhoneLayoutAndDropsInvalidEntries() {
        val json = """
            [
              {"path":"Bedroom.light","name":"Bedroom","type":"toggle"},
              {"path":"Office.dim","name":"Office","type":"slider"},
              {"path":"Garage.open","name":"Garage","type":"button","argument":"open_door"},
              {"path":"Desk.rgb","name":"Desk Color","type":"color"},
              {"path":"","name":"Broken","type":"toggle"},
              {"path":"Future.x","name":"Unknown","type":"future_widget"}
            ]
        """.trimIndent()

        val items = WearJson.parseControls(json)
        assertEquals(4, items.size)
        assertEquals(ControlType.toggle, items[0].type)
        assertEquals("Bedroom", items[0].name)
        assertEquals(ControlType.slider, items[1].type)
        assertEquals("open door", items[2].formattedArgument())
        assertEquals(ControlType.color, items[3].type)
    }

    @Test
    fun stateParsing_handlesBooleansNumbersAndRgbArrays() {
        assertEquals(true, WearJson.asBooleanState(JsonPrimitive(true)))
        assertEquals(false, WearJson.asBooleanState(JsonPrimitive(false)))
        assertEquals(true, WearJson.asBooleanState(JsonPrimitive(1)))
        assertNull(WearJson.asBooleanState(JsonNull.INSTANCE))

        assertEquals(0.75f, WearJson.asFloatState(JsonPrimitive(0.75f))!!, 0.0001f)
        assertEquals(1.0f, WearJson.asFloatState(JsonPrimitive(1.5f))!!, 0.0001f)
        assertEquals(0.0f, WearJson.asFloatState(JsonPrimitive(-0.2f))!!, 0.0001f)
        assertNull(WearJson.asFloatState(JsonPrimitive("bad")))

        val rgb = WearJson.asRgbState(WearJson.toRgbJson(floatArrayOf(0.2f, 0.8f, 0.4f)))
        assertArrayEquals(floatArrayOf(0.2f, 0.8f, 0.4f), rgb, 0.0001f)
    }

    @Test
    fun rpcModels_roundTripWithGson() {
        val reqJson = WearJson.gson.toJson(
            RpcRequest(path = "Office.dim", value = WearJson.toFloatJson(0.5f), resend = false)
        )
        assertTrue(reqJson.contains("\"path\":\"Office.dim\""))
        assertTrue(reqJson.contains("\"resend\":false"))

        val resp = WearJson.gson.fromJson(
            """{"ok":true,"path":"Office.dim","state":0.5}""",
            RpcResponse::class.java
        )
        assertTrue(resp.ok)
        assertEquals("Office.dim", resp.path)
        assertEquals(0.5f, WearJson.asFloatState(resp.state)!!, 0.0001f)
    }
}
