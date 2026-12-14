package club.lasttap.agent.ui

import android.content.Context
import club.lasttap.agent.R
import club.lasttap.agent.core.DealState
import club.lasttap.agent.core.ErrorReason
import java.text.NumberFormat
import java.util.Locale

/** Shared wording for the screen and the voice. */
object Words {
    private val rupees: NumberFormat = NumberFormat.getCurrencyInstance(Locale("en", "IN")).apply {
        maximumFractionDigits = 0
    }

    fun price(value: Double): String = rupees.format(value)

    fun error(context: Context, state: DealState.Error): String = when (state.reason) {
        ErrorReason.SERVICE_OFF -> context.getString(R.string.error_service_off)
        ErrorReason.NO_API_KEY -> context.getString(R.string.error_no_key)
        ErrorReason.NOTHING_FOUND -> state.detail.ifBlank { context.getString(R.string.error_nothing_found) }
        ErrorReason.NEEDS_USER -> state.detail
        ErrorReason.FAILED -> context.getString(R.string.error_failed, state.detail)
    }
}
