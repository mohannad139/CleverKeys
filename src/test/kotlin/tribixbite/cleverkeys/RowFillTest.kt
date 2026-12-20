package tribixbite.cleverkeys

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * A row with fewer keys than the widest row spreads its keys over the whole row instead of
 * keeping their width and leaving a gap (production parser: [KeyboardData.load_string_exn]).
 */
class RowFillTest {

    private fun parse(rows: String, keyboardAttrs: String = ""): KeyboardData =
        KeyboardData.load_string_exn("<keyboard bottom_row=\"false\" $keyboardAttrs>$rows</keyboard>")

    private fun keys(n: Int, extra: String = ""): String =
        (0 until n).joinToString("") { "<key c=\"${'a' + it}\" $extra/>" }

    @Test
    fun shorterRowFillsTheKeyboardWidth() {
        val kb = parse("<row>${keys(11)}</row><row>${keys(10)}</row>")
        assertThat(kb.keysWidth).isEqualTo(11f)
        val short = kb.rows[1]
        assertThat(short.keysWidth).isWithin(0.001f).of(11f)
        for (k in short.keys) assertThat(k.width).isWithin(0.001f).of(1.1f)
    }

    @Test
    fun fullRowIsUnchanged() {
        val kb = parse("<row>${keys(11)}</row><row>${keys(10)}</row>")
        for (k in kb.rows[0].keys) assertThat(k.width).isEqualTo(1f)
    }

    @Test
    fun rowsAreFilledIndependently() {
        val kb = parse("<row>${keys(11)}</row><row>${keys(10)}</row><row>${keys(8)}</row>")
        assertThat(kb.rows[1].keys.first().width).isWithin(0.001f).of(1.1f)
        assertThat(kb.rows[2].keys.first().width).isWithin(0.001f).of(11f / 8f)
    }

    @Test
    fun relativeKeyWidthsInsideARowArePreserved() {
        val kb = parse("<row>${keys(10)}</row><row><key c=\"a\" width=\"2\"/>${keys(4)}</row>")
        val row = kb.rows[1]
        assertThat(row.keysWidth).isWithin(0.001f).of(10f)
        assertThat(row.keys[0].width / row.keys[1].width).isWithin(0.001f).of(2f)
    }

    @Test
    fun rowWithAKeyShiftKeepsItsLayout() {
        val kb = parse("<row>${keys(10)}</row><row><key shift=\"0.5\" c=\"a\"/>${keys(8)}</row>")
        assertThat(kb.rows[1].keys.first().shift).isEqualTo(0.5f)
        for (k in kb.rows[1].keys) assertThat(k.width).isEqualTo(1f)
    }

    @Test
    fun explicitRowScaleIsKept() {
        val kb = parse("<row>${keys(11)}</row><row scale=\"10\">${keys(10)}</row>")
        assertThat(kb.rows[1].keysWidth).isWithin(0.001f).of(10f)
    }

    @Test
    fun keyboardWidthAttributeKeepsRowsAsWritten() {
        val kb = parse("<row>${keys(10)}</row><row>${keys(8)}</row>", "width=\"12\"")
        assertThat(kb.keysWidth).isEqualTo(12f)
        for (k in kb.rows[1].keys) assertThat(k.width).isEqualTo(1f)
    }
}
