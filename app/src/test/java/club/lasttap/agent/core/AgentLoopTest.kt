package club.lasttap.agent.core

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentLoopTest {
    @Test
    fun `only the front window can dismiss a popup with duplicate labels`() = runTest {
        val close = Element(0, "button", "Close", canTap = true, windowId = 9)
        val behind = close.copy(id = 1, canTap = false, windowId = 4)
        val popup = Screen(RAPIDO.packageName, listOf(close, behind))
        val device = FakeDevice(mutableListOf(popup, popup, screen("Where to?")))
        val brain = ScriptedBrain(listOf(listOf(call("tap", "id" to 1)), listOf(call("tap", "id" to 0))))

        AgentLoop(device, brain).run(RAPIDO, "close the popup")

        assertTrue(brain.received[1].single().isError)
        assertEquals(listOf(Action.Tap(0)), device.actions)
        assertTrue(brain.received[2].single().text.contains("Where to?"))
    }

    @Test
    fun `a covered payment button does not prompt a payment handoff`() = runTest {
        val close = Element(0, "button", "Close", canTap = true, windowId = 9)
        val pay = Element(1, "button", "Pay now", windowId = 4)
        val device = FakeDevice(mutableListOf(Screen(RAPIDO.packageName, listOf(close, pay))))
        val brain = ScriptedBrain(listOf(listOf(call("tap", "id" to 1))))

        AgentLoop(device, brain).run(RAPIDO, "close the popup")

        val reply = brain.received[1].single()
        assertTrue(reply.isError && "behind" in reply.text)
        assertTrue(device.actions.isEmpty())
    }

    @Test
    fun `a front label without a click action can still reach the device`() = runTest {
        val label = Element(0, "text", "Close", canTap = false, windowId = 9)
        val device = FakeDevice(mutableListOf(Screen(RAPIDO.packageName, listOf(label))))
        val brain = ScriptedBrain(listOf(listOf(call("tap", "id" to 0))))

        AgentLoop(device, brain).run(RAPIDO, "close the popup")

        assertEquals(listOf(Action.Tap(0)), device.actions)
    }

    @Test
    fun `blocked dialog taps never echo a private label to the model`() = runTest {
        val pay = Element(0, "text", "a@example.com", canTap = true, tapTargetText = "Pay now", windowId = 9)
        val device = FakeDevice(mutableListOf(Screen(RAPIDO.packageName, listOf(pay))))
        val brain = ScriptedBrain(listOf(listOf(call("tap", "id" to 0))))
        val log = mutableListOf<String>()

        AgentLoop(device, brain, log = log::add).run(RAPIDO, "close the popup")

        val reply = brain.received[1].single()
        assertTrue(reply.text.startsWith(AgentLoop.BLOCKED))
        assertTrue("a@example.com" !in reply.text)
        assertTrue(log.none { "a@example.com" in it })
        assertTrue(device.actions.isEmpty())
    }

    @Test
    fun `collects options and finishes`() = runTest {
        val device = FakeDevice(
            mutableListOf(
                screen("Where to?", typeable = setOf(0)),
                screen("Airport T1", "Auto ₹142", "Bike ₹88"),
            )
        )
        val brain = ScriptedBrain(
            listOf(
                listOf(call("type_text", "id" to 0, "text" to "Airport")),
                listOf(
                    call(
                        "report_options",
                        "options" to listOf(
                            mapOf("name" to "Auto", "price_inr" to 142, "eta_minutes" to 4, "note" to null),
                            mapOf("name" to "Bike", "price_inr" to 88.0, "eta_minutes" to null, "note" to ""),
                        ),
                    ),
                    call("finish", "status" to "done", "message" to "Found 2"),
                ),
            )
        )

        val outcome = AgentLoop(device, brain).run(RAPIDO, "go to airport")

        assertEquals(AgentLoop.Status.DONE, outcome.status)
        assertEquals(listOf(142.0, 88.0), outcome.options.map { it.priceInr })
        assertEquals(4, outcome.options.first().etaMinutes)
        assertEquals(null, outcome.options.last().note)
        assertEquals(listOf<Action>(Action.TypeText(0, "Airport")), device.actions)
        assertTrue(brain.received[1].last().text.contains("Auto ₹142"))
    }

    @Test
    fun `never taps a payment button even when the model insists`() = runTest {
        val device = FakeDevice(mutableListOf(screen("Auto ₹142", "Book Auto")))
        val brain = ScriptedBrain(List(5) { listOf(call("tap", "id" to 1)) })

        val outcome = AgentLoop(device, brain).run(RAPIDO, "book it")

        assertTrue(device.actions.isEmpty())
        assertEquals(AgentLoop.Status.FAILED, outcome.status)
        assertTrue(brain.received[1].single().text.startsWith(AgentLoop.BLOCKED))
        assertTrue(brain.received[1].single().isError)
    }

    @Test
    fun `checks the whole clickable card, not just the tapped label`() = runTest {
        val card = Element(0, "text", "₹142", canTap = true, tapTargetText = "₹142 Confirm & Book")
        val device = FakeDevice(mutableListOf(Screen("com.olacabs.customer", listOf(card))))
        val brain = ScriptedBrain(listOf(listOf(call("tap", "id" to 0)), listOf(call("finish", "status" to "failed", "message" to "x"))))

        AgentLoop(device, brain).run(Apps.byName("Ola")!!, "x")

        assertTrue(device.actions.isEmpty())
    }

    @Test
    fun `hands over to the user on an OTP screen`() = runTest {
        val device = FakeDevice(mutableListOf(screen("Enter the OTP sent to [phone]", "Verify", typeable = setOf(0))))
        val brain = ScriptedBrain(emptyList())

        val outcome = AgentLoop(device, brain).run(RAPIDO, "x")

        assertEquals(AgentLoop.Status.NEEDS_USER, outcome.status)
        assertEquals(Blocker.OTP, outcome.blocker)
        assertTrue("the model is never asked", brain.firstMessages.isEmpty())
    }

    @Test
    fun `stops after too many steps`() = runTest {
        val device = FakeDevice(mutableListOf(screen("List")))
        val brain = ScriptedBrain(List(50) { listOf(call("scroll", "direction" to "down")) })

        val outcome = AgentLoop(device, brain, maxSteps = 5).run(RAPIDO, "x")

        assertEquals(AgentLoop.Status.FAILED, outcome.status)
        assertEquals(5, device.actions.size)
    }

    @Test
    fun `tells the model when nothing changed`() = runTest {
        val device = FakeDevice(mutableListOf(screen("A"), screen("A")))
        val brain = ScriptedBrain(listOf(listOf(call("press_back")), listOf(call("finish", "status" to "failed", "message" to ""))))

        AgentLoop(device, brain).run(RAPIDO, "x")

        assertTrue(brain.received[1].single().text.contains("did not change"))
    }

    @Test
    fun `unknown element ids are reported, not acted on`() = runTest {
        val device = FakeDevice(mutableListOf(screen("A")))
        val brain = ScriptedBrain(listOf(listOf(call("tap", "id" to 99)), listOf(call("finish", "status" to "failed", "message" to ""))))

        AgentLoop(device, brain).run(RAPIDO, "x")

        assertTrue(device.actions.isEmpty())
        assertTrue(brain.received[1].single().isError)
    }

    @Test
    fun `personal data never reaches the model`() = runTest {
        val device = FakeDevice(mutableListOf(screen("Rahul +91 98765 43210", "rahul@example.com", "Auto ₹142")))
        val brain = ScriptedBrain(listOf(listOf(call("finish", "status" to "done", "message" to ""))))

        AgentLoop(device, brain).run(RAPIDO, "x")

        val sent = brain.firstMessages.single()
        assertTrue(sent.contains("[phone]") && sent.contains("[email]") && sent.contains("₹142"))
        assertTrue(!sent.contains("98765") && !sent.contains("rahul@"))
    }

    @Test
    fun `missing app is reported without launching`() = runTest {
        val device = FakeDevice(mutableListOf(), installed = emptySet())
        val outcome = AgentLoop(device, ScriptedBrain(emptyList())).run(RAPIDO, "x")
        assertEquals(AgentLoop.Status.NOT_INSTALLED, outcome.status)
        assertTrue(device.launched.isEmpty())
    }

    @Test
    fun `parses messy option payloads`() {
        val parsed = AgentLoop.parseOptions(
            "Uber",
            listOf(
                mapOf("name" to "Go", "price_inr" to "₹1,240.50"),
                mapOf("name" to "Free?", "price_inr" to 0),
                "garbage",
                mapOf("name" to "Auto"),
            ),
        )
        assertEquals(1, parsed.size)
        assertEquals(1240.5, parsed.single().priceInr, 0.001)
    }
}
