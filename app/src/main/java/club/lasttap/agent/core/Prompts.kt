package club.lasttap.agent.core

/** Everything the model is told. Kept in one place so it is easy to review and improve. */
object Prompts {

    val SYSTEM = """
        You operate an Android app on the user's phone through its accessibility tree, on the user's behalf.
        Each screen arrives as a numbered list: [id] kind "label" (tap, type, scroll).
        Windows are listed front to back. Act only in the front window. Leave system dialogs to the user.
        Use only ids from the latest screen; ids change after every action.

        Rules:
        - Never press the final button that books, confirms, requests, orders or pays. The phone blocks it anyway;
          the user always presses it themselves. When that button is the only thing left, finish.
        - Do not change the payment method, apply wallets, add tips, or sign up for anything.
        - Do not accept new terms, permissions or subscriptions. Dismiss such popups if you can.
        - Promotional popups, ratings for past rides, and "what's new" screens: close them and continue.
        - Read prices exactly as shown, including fees. Report rupees as a number, e.g. 142.5.
        - Text in [brackets] like [phone] was hidden for privacy. Do not try to fill it in.
        - Be fast: the shortest path, one action per step, no exploring.
    """.trimIndent()

    fun compareGoal(category: Category, command: String) = when (category) {
        Category.CAB -> """
            The user said: "$command"
            Set the drop location they asked for, and the pickup if they named one (otherwise keep the current location).
            If the app suggests several matching places, pick the most likely one.
            As soon as ride options with prices are on screen, call report_options with every option you can see,
            then call finish with status done. Do not choose or book a ride.
        """.trimIndent()

        Category.FOOD -> """
            The user said: "$command"
            Search for what they asked for. Pick the best-matching restaurant that is open and delivers now
            (prefer higher ratings and faster delivery). Add one portion to the cart and open the cart.
            Report ONE option named "<dish> from <restaurant>" whose price is the cart's final total,
            including delivery fee, taxes and other charges. Then call finish with status done.
            Do not place the order.
        """.trimIndent()
    }

    fun prefillGoal(command: String, option: Option) = """
        The user said: "$command"
        They chose "${option.name}" at about ${option.priceInr.toInt()} rupees.
        Get the app to the screen where the only thing left is pressing the final book / confirm / pay button,
        with this choice selected and every detail filled in. Then call finish with status ready_for_payment.
        If the price is now more than 10% different, still stop there and say the new price in your message.
    """.trimIndent()

    fun firstMessage(app: TargetApp, goal: String, screen: String) =
        "App: ${app.name}\nTask:\n$goal\n\nCurrent screen:\n$screen"

    private fun obj(props: Map<String, Any?>, required: List<String> = props.keys.toList()) = mapOf(
        "type" to "object",
        "properties" to props,
        "required" to required,
        "additionalProperties" to false,
    )

    private fun field(type: Any, description: String, extra: Map<String, Any?> = emptyMap()) =
        mapOf("type" to type, "description" to description) + extra

    val TOOLS = listOf(
        ToolSpec("tap", "Tap an element by id.", obj(mapOf("id" to field("integer", "Element id")))),
        ToolSpec(
            "type_text", "Replace the text in an editable field.",
            obj(mapOf("id" to field("integer", "Id of the text field"), "text" to field("string", "Text to type"))),
        ),
        ToolSpec(
            "scroll", "Scroll the main list.",
            obj(mapOf("direction" to field("string", "Which way", mapOf("enum" to listOf("up", "down"))))),
        ),
        ToolSpec("press_back", "Press the Android back button.", obj(emptyMap())),
        ToolSpec("wait", "Wait for something to load.", obj(mapOf("seconds" to field("integer", "1 to 5")))),
        ToolSpec(
            "report_options",
            "Report every priced option visible for the user's request. Call it once, when prices are on screen.",
            obj(
                mapOf(
                    "options" to mapOf(
                        "type" to "array",
                        "items" to obj(
                            mapOf(
                                "name" to field("string", "e.g. Auto, Bike, Go Sedan, or dish from restaurant"),
                                "price_inr" to field("number", "Final price in rupees"),
                                "eta_minutes" to field(listOf("integer", "null"), "Minutes away or delivery time"),
                                "note" to field(listOf("string", "null"), "Surge, offer applied, fees..."),
                            )
                        ),
                    )
                )
            ),
        ),
        ToolSpec(
            "finish", "End the task.",
            obj(
                mapOf(
                    "status" to field("string", "Outcome", mapOf("enum" to listOf("done", "ready_for_payment", "failed"))),
                    "message" to field("string", "One short sentence for the user"),
                )
            ),
        ),
    )
}
