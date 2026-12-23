package tribixbite.cleverkeys.popover

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class VariantsAlignTest {
    @Test
    fun readsTheThreeWordsIgnoringCaseAndBlanks() {
        assertThat(VariantsAlign.parse("left")).isEqualTo(VariantsAlign.LEFT)
        assertThat(VariantsAlign.parse(" RIGHT ")).isEqualTo(VariantsAlign.RIGHT)
        assertThat(VariantsAlign.parse("Center")).isEqualTo(VariantsAlign.CENTER)
    }

    @Test
    fun noAttributeOrAnUnknownWordIsNull() {
        assertThat(VariantsAlign.parse(null)).isNull()
        assertThat(VariantsAlign.parse("")).isNull()
        assertThat(VariantsAlign.parse("middle")).isNull()
    }

    @Test
    fun theWordsRoundTrip() {
        for (a in VariantsAlign.values()) assertThat(VariantsAlign.parse(a.xmlValue)).isEqualTo(a)
    }
}
