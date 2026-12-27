package club.lasttap.agent.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyGuardTest {
    @Test
    fun `blocks money and commitment buttons`() {
        listOf(
            "Book Auto", "Confirm pickup", "Confirm & Book", "Request UberGo", "Proceed to Pay", "PAY ₹142",
            "Place Order", "Slide to book", "Swipe to pay", "Checkout", "Buy now", "Subscribe to One",
            "Cancel ride", "ऑटो बुक करें", "भुगतान करें",
        ).forEach { assertTrue(it, SafetyGuard.isForbidden(it)) }
    }

    @Test
    fun `allows navigation`() {
        listOf(
            "Where to?", "Auto ₹142", "Add", "View Cart", "Search for dishes", "Bookings", "My bookings",
            "Airport Terminal 1", "Choose UberGo", "Paneer Biryani", "Payments history".replace("Payments", "Ride"),
        ).forEach { assertFalse(it, SafetyGuard.isForbidden(it)) }
    }
}

class RedactorTest {
    @Test
    fun `masks personal data and keeps prices`() {
        assertEquals("Call [phone]", Redactor.redact("Call +91 98765 43210"))
        assertEquals("Call [phone]", Redactor.redact("Call 9876543210"))
        assertEquals("Mail [email] now", Redactor.redact("Mail a.b@x.co.in now"))
        assertEquals("Your OTP is [code]", Redactor.redact("Your OTP is 482913"))
        assertEquals("Card [number]", Redactor.redact("Card 4111 1111 1111 1111"))
        assertEquals("Auto ₹142 · Go ₹1,240", Redactor.redact("Auto ₹142 · Go ₹1,240"))
        assertEquals("Arriving in 5 min", Redactor.redact("Arriving in 5 min"))
    }
}

class ScreenRulesTest {
    @Test
    fun `preserves front to back order and masks both windows`() {
        val popup = Element(0, "button", "Close a@example.com", canTap = true, windowId = 8)
        val behind = Element(1, "text", "Call 9876543210", windowId = 3)
        val s = Screen("demo", listOf(popup, behind))

        assertEquals(
            "app: demo\nWindow 8:\n[0] button \"Close [email]\" (tap)\nWindow 3:\n[1] text \"Call [phone]\"",
            ScreenRules.format(s),
        )
    }

    @Test
    fun `a system dialog gets only a note even without app elements`() {
        val dialog = Screen.EMPTY.copy(systemDialog = true)
        assertEquals("A system dialog is open.", ScreenRules.format(dialog))
        assertFalse(dialog.signature == Screen.EMPTY.signature)
    }

    @Test
    fun `moving identical labels to another window changes the screen`() {
        val button = Element(0, "button", "Close", windowId = 1)
        val first = Screen("demo", listOf(button))
        val next = Screen("demo", listOf(button.copy(windowId = 2)))
        assertFalse(first.signature == next.signature)
    }

    @Test
    fun `a small login dialog is still detected above a long list`() {
        val dialog = Element(0, "edittext", "Log in", canType = true, windowId = 2)
        val list = (1..50).map { Element(it, "text", "Ride $it", windowId = 1) }
        assertEquals(Blocker.LOGIN, ScreenRules.blocker(Screen("demo", listOf(dialog) + list)))
    }

    @Test
    fun `a text field and login link in different windows do not form a login screen`() {
        val search = Element(0, "edittext", "Search", canType = true, windowId = 2)
        val link = Element(1, "button", "Log in", windowId = 1)
        assertNull(ScreenRules.blocker(Screen("demo", listOf(search, link))))
    }

    @Test
    fun `spots login, otp and captcha screens`() {
        assertEquals(Blocker.OTP, ScreenRules.blocker(screen("Enter OTP", "Resend")))
        assertEquals(Blocker.CAPTCHA, ScreenRules.blocker(screen("I'm not a robot")))
        assertEquals(Blocker.LOGIN, ScreenRules.blocker(screen("Enter your mobile number", "Continue", typeable = setOf(0))))
    }

    @Test
    fun `a login link on a normal screen is not a login screen`() {
        assertNull(ScreenRules.blocker(screen("Where to?", "Log in for offers")))
    }

    @Test
    fun `formats elements with their actions`() {
        val s = Screen("com.ubercab", listOf(Element(0, "edittext", "Where to?", canTap = true, canType = true)))
        assertEquals("app: com.ubercab\n[0] edittext \"Where to?\" (tap, type)", ScreenRules.format(s))
    }
}

class RequestParserTest {
    @Test
    fun `understands cab and food requests in English and Hindi`() {
        assertEquals(Category.CAB, RequestParser.categoryOf("cheapest cab to the airport"))
        assertEquals(Category.CAB, RequestParser.categoryOf("order a cab to the station"))
        assertEquals(Category.CAB, RequestParser.categoryOf("एयरपोर्ट के लिए ऑटो"))
        assertEquals(Category.FOOD, RequestParser.categoryOf("order a paneer biryani"))
        assertEquals(Category.FOOD, RequestParser.categoryOf("ek pizza mangao"))
        assertEquals(Category.FOOD, RequestParser.categoryOf("एक पनीर बिरयानी मंगाओ"))
        assertEquals(Category.CAB, RequestParser.categoryOf("MG Road please"))
    }
}
