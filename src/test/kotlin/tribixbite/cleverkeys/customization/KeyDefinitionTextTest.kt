package tribixbite.cleverkeys.customization

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class KeyDefinitionTextTest {

    @Test
    fun theKindSyntaxIsSplitIntoSymbolFlagsAndPayload() {
        val parts = KeyDefinitionText.parse(":str symbol='ھ' flags='force_repeat':'ه'")!!
        assertThat(parts.syntax).isEqualTo(KeyDefinitionParts.Syntax.KIND)
        assertThat(parts.kind).isEqualTo("str")
        assertThat(parts.symbol).isEqualTo("ھ")
        assertThat(parts.flags).containsExactly("force_repeat")
        assertThat(parts.payload).isEqualTo("ه")
    }

    @Test
    fun definitionsRoundTripExactly() {
        for (raw in listOf(
            ":str:'hello'", ":str symbol='x' flags='dim,small':'y'", ":char:a", ":keyevent symbol='E':66",
            ":template symbol='{}':'Hi {cursor}'", ":timestamp symbol='D':'yyyy-MM-dd'", ":display:'x'",
            ":str:'it\\'s'", "Hi:'hello'", "E:keyevent:66", "T:template:'a {cursor}'", "Copy:copy", "x:'a\\\\b'",
        )) {
            assertThat(KeyDefinitionText.format(KeyDefinitionText.parse(raw)!!)).isEqualTo(raw)
        }
    }

    @Test
    fun theLabeledSyntaxIsSplitIntoLabelAndAction() {
        val text = KeyDefinitionText.parse("Hi:'hello'")!!
        assertThat(text.syntax).isEqualTo(KeyDefinitionParts.Syntax.LABELED)
        assertThat(text.kind).isEqualTo("text")
        assertThat(text.symbol).isEqualTo("Hi")
        assertThat(text.payload).isEqualTo("hello")
        assertThat(KeyDefinitionText.parse("Copy:copy")!!.kind).isEqualTo("name")
    }

    @Test
    fun whatCannotBeSplitIsLeftToTheTextField() {
        for (raw in listOf("cursor_left_char", "a", ":unknown:'x'", ":str foo='1':'x'", ":str symbol='x'", "Label:intent:'{}'", "")) {
            assertThat(KeyDefinitionText.parse(raw)).isNull()
        }
    }

    @Test
    fun aLabeledMacroIsSplitIntoItsLabelAndItsKeys() {
        val parts = KeyDefinitionText.parse("↻:selectAll,paste")!!
        assertThat(parts.syntax).isEqualTo(KeyDefinitionParts.Syntax.LABELED)
        assertThat(parts.kind).isEqualTo("macro")
        assertThat(parts.symbol).isEqualTo("↻")
        assertThat(parts.payload).isEqualTo("selectAll,paste")
        assertThat(KeyDefinitionText.format(parts)).isEqualTo("↻:selectAll,paste")
    }

    @Test
    fun flagsKeepTheirCanonicalOrderAndUnknownOnesSurvive() {
        var flags = emptyList<String>()
        flags = KeyDefinitionText.withFlag(flags, "hidden", true)
        flags = KeyDefinitionText.withFlag(flags, "dim", true)
        assertThat(flags).containsExactly("dim", "hidden").inOrder()
        assertThat(KeyDefinitionText.withFlag(listOf("zzz", "small"), "dim", true)).containsExactly("dim", "small", "zzz").inOrder()
        assertThat(KeyDefinitionText.withFlag(flags, "dim", false)).containsExactly("hidden")
    }

    @Test
    fun editingThePartsRewritesTheDefinition() {
        val parts = KeyDefinitionText.parse(":str:'x'")!!
        val edited = parts.copy(symbol = "ھ", flags = listOf("hidden"), payload = "a'b")
        assertThat(KeyDefinitionText.format(edited)).isEqualTo(":str symbol='ھ' flags='hidden':'a\\'b'")
        assertThat(KeyDefinitionText.format(parts.copy(kind = "template"))).isEqualTo(":template:'x'")
    }

    @Test
    fun aPlainTextKeyCanBecomeTheDetailedForm() {
        assertThat(KeyDefinitionText.format(KeyDefinitionText.fromText("hey")!!)).isEqualTo(":str:'hey'")
        assertThat(KeyDefinitionText.fromText("a\\b")).isNull()
    }

    @Test
    fun variantsAreEditedOneRowPerLineAndSavedWithSemicolons() {
        assertThat(KeyDefinitionText.variantsToLines("پ,ٮ;﷽,ﷺ")).isEqualTo("پ,ٮ\n﷽,ﷺ")
        assertThat(KeyDefinitionText.linesToVariants("پ,ٮ\n﷽,ﷺ")).isEqualTo("پ,ٮ;﷽,ﷺ")
        assertThat(KeyDefinitionText.linesToVariants("  a,b \n\n c \n")).isEqualTo("a,b;c")
        assertThat(KeyDefinitionText.linesToVariants("a,b\r\nc,d")).isEqualTo("a,b;c,d")
        assertThat(KeyDefinitionText.linesToVariants(" \n ")).isEmpty()
        assertThat(KeyDefinitionText.variantsToLines(" a , b ;; c ;")).isEqualTo("a , b\nc")
    }
}
