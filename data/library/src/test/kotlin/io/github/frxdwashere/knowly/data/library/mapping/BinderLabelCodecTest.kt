package io.github.frxdwashere.knowly.data.library.mapping

import io.github.frxdwashere.knowly.core.model.BinderLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class BinderLabelCodecTest {
    @Test fun roundTripKeepsWebShape() {
        val labels = listOf(
            BinderLabel("l1", "Term 1", "blue", "📌"),
            BinderLabel("l2", "Needs practice", "rose"),
        )
        val json = BinderLabelCodec.encode(labels)
        assertEquals(labels, BinderLabelCodec.decode(json))
        // Absent emoji stays absent on the wire, never "".
        assertFalse(json.contains("\"emoji\":\"\""))
    }

    @Test fun decodeRepairsLikeWebNormalize() {
        val json = """
            [
              {"id":"a","name":"Ok","color":"violet","emoji":"⭐"},
              {"id":"b","name":"Bad colour","color":"pink"},
              {"id":"","name":"No id"},
              {"name":"Missing id"},
              {"id":"c"},
              {"id":"d","name":42},
              {"id":"a","name":"Duplicate shadow"},
              "junk",
              null
            ]
        """.trimIndent()
        assertEquals(
            listOf(
                BinderLabel("a", "Ok", "violet", "⭐"),
                BinderLabel("b", "Bad colour", "blue"),
            ),
            BinderLabelCodec.decode(json),
        )
    }

    @Test fun decodeFailSoftOnGarbage() {
        assertEquals(emptyList<BinderLabel>(), BinderLabelCodec.decode(null))
        assertEquals(emptyList<BinderLabel>(), BinderLabelCodec.decode(""))
        assertEquals(
            emptyList<BinderLabel>(),
            BinderLabelCodec.decode("{nope"),
        )
        assertEquals(
            emptyList<BinderLabel>(),
            BinderLabelCodec.decode("{}"),
        )
    }
}
