package li.gkd.app.subscription

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.encodeToJsonElement

/**
 * Independent on-disk format. The upstream parser is deliberately kept unchanged
 * so selector and rule-engine fixes remain easy to merge.
 */
object AutoAndroidRuleFormat {
    const val format = "AutoAndroid.RuleSet"
    const val version = 1
    const val remoteSubscriptionsAllowed = false

    fun encode(subscription: RawSubscription): String {
        val json = SubscriptionJson.json
        val envelope = JsonObject(
            mapOf(
                "format" to JsonPrimitive(format),
                "version" to JsonPrimitive(version),
                "ruleSet" to json.encodeToJsonElement(subscription),
            ),
        )
        return envelope.toString()
    }

    fun decode(source: String): RawSubscription {
        val envelope =
            try {
                SubscriptionJson.json.parseToJsonElement(source) as? JsonObject
            } catch (e: SerializationException) {
                throw SubscriptionParseException("$", "Invalid AutoAndroid rule file", e)
            }
                ?: throw SubscriptionParseException("$", "Expected an AutoAndroid rule file")
        if (envelope["format"] != JsonPrimitive(format) ||
            envelope["version"] != JsonPrimitive(version)
        ) {
            throw SubscriptionParseException("$", "Unsupported rule format; expected AutoAndroid.RuleSet v1")
        }
        val ruleSet = envelope["ruleSet"] as? JsonObject
            ?: throw SubscriptionParseException("$.ruleSet", "Expected a rule set")
        return RawSubscriptionParser.parse(ruleSet.toString(), json5 = false)
    }
}
