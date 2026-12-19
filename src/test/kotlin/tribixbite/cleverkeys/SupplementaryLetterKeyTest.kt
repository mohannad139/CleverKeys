package tribixbite.cleverkeys

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * A letter outside the BMP (Mathematical Alphanumeric block: 𝕒 𝐱 𝔞) is one glyph but a
 * 2-char UTF-16 string. It must not get FLAG_SMALLER_FONT, which is for multi-letter labels.
 */
class SupplementaryLetterKeyTest {

    @Test
    fun doubleStruckLetterIsNormalSize() {
        for (s in listOf("𝕒", "𝔸", "𝐱", "𝔞", "𝚡", "𝟙")) {
            val kv = KeyValue.makeStringKey(s)
            assertThat(kv.hasFlagsAny(KeyValue.FLAG_SMALLER_FONT)).isFalse()
            assertThat(kv.getString()).isEqualTo(s)
        }
    }

    @Test
    fun multiLetterLabelStaysSmaller() {
        assertThat(KeyValue.makeStringKey("ab").hasFlagsAny(KeyValue.FLAG_SMALLER_FONT)).isTrue()
        assertThat(KeyValue.makeStringKey("𝕒𝕓").hasFlagsAny(KeyValue.FLAG_SMALLER_FONT)).isTrue()
    }

    @Test
    fun emojiBehaviourUnchanged() {
        assertThat(KeyValue.makeStringKey("😀").hasFlagsAny(KeyValue.FLAG_SMALLER_FONT)).isTrue()
    }

    @Test
    fun bmpLetterStillCharKind() {
        assertThat(KeyValue.makeStringKey("ℂ").getKind()).isEqualTo(KeyValue.Kind.Char)
    }
}
