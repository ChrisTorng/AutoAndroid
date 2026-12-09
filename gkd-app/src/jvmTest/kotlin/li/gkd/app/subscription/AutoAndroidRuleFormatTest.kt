package li.gkd.app.subscription

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AutoAndroidRuleFormatTest {
    @Test
    fun ownFormatRoundTrips() {
        val ruleSet = RawSubscription(id = -2, name = "Local", version = 0)
        assertEquals(ruleSet, AutoAndroidRuleFormat.decode(AutoAndroidRuleFormat.encode(ruleSet)))
    }

    @Test
    fun upstreamFileIsRejected() {
        assertFailsWith<SubscriptionParseException> {
            AutoAndroidRuleFormat.decode("""{"id":-2,"name":"Local","version":0}""")
        }
    }

    @Test
    fun unknownVersionIsRejected() {
        val source = AutoAndroidRuleFormat.encode(RawSubscription(id = -2, name = "Local", version = 0))
            .replace("\"version\":1", "\"version\":2")
        assertFailsWith<SubscriptionParseException> {
            AutoAndroidRuleFormat.decode(source)
        }
    }
}
