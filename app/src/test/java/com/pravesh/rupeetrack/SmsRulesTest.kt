package com.pravesh.rupeetrack

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SmsRulesTest {
    @Test fun parsesDebitsAndIndianCurrency() {
        assertEquals(1234.50, SmsRules.debitAmount("INR 1,234.50 debited from your account", "sms-1", emptySet())!!, 0.001)
        assertEquals(30.0, SmsRules.debitAmount("Sent Rs.30.00 from account", "sms-2", emptySet())!!, 0.001)
    }
    @Test fun skipsDuplicateAndUncertainMessages() {
        assertNull(SmsRules.debitAmount("Rs 500 debited", "sms-1", setOf("sms-1")))
        assertNull(SmsRules.debitAmount("UPI mandate for INR 250 payment scheduled", "sms-2", emptySet()))
        assertNull(SmsRules.debitAmount("INR 500 will be debited tomorrow", "sms-3", emptySet()))
    }
    @Test fun skipsNonDebitsAndInvalidAmounts() {
        assertNull(SmsRules.debitAmount("INR 500 credited", "sms-4", emptySet()))
        assertNull(SmsRules.debitAmount("Rs 0 debited", "sms-5", emptySet()))
        assertNull(SmsRules.debitAmount("A payment was made", "sms-6", emptySet()))
    }
}
