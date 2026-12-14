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
