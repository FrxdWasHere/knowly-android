package io.github.frxdwashere.knowly.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QuestionTypeTest {
    @Test fun nineTypesRoundTripWireNames() {
        assertEquals(9, QuestionType.entries.size)
        for (type in QuestionType.entries) {
            assertEquals(type, QuestionType.fromWireName(type.wireName))
        }
        assertNull(QuestionType.fromWireName("essay"))
    }
}
