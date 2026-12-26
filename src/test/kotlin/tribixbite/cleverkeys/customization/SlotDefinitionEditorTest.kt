package tribixbite.cleverkeys.customization

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * The cell panel of the visual layout editor edits one slot's definition text through
 * [SlotFields]. Results are checked by parsing them back, so these pin what the edit means rather
 * than how the text happens to be formatted.
 */
class SlotDefinitionEditorTest {

    private fun fields(raw: String?, vararg commands: String) = SlotFields(raw) { it in commands }

    @Test
    fun emptySlotOffersNoLabelOrFlagsUntilItHasAValue() {
        val f = fields(null)
        assertThat(f.isEmpty).isTrue()
        assertThat(f.canEditLabel).isFalse()
        assertThat(f.canEditFlags).isFalse()
        assertThat(f.withValue("x")).isEqualTo("x")
        assertThat(f.withValue("")).isNull()
    }

    @Test
    fun plainValueGainsALabelAsADetailedDefinition() {
        val out = fields("a").withLabel("A")!!
        val parts = KeyDefinitionText.parse(out)!!
        assertThat(parts.kind).isEqualTo("str")
        assertThat(parts.symbol).isEqualTo("A")
        assertThat(parts.payload).isEqualTo("a")
    }

    @Test
    fun labelWithAColonIsRefusedOnAPlainValue() {
        assertThat(fields("a").withLabel("x:y")).isEqualTo("a")
    }

    @Test
    fun flagCanBeSwitchedOnAndOffAgain() {
        val on = fields("a").withFlag("force_repeat", true)!!
        val onFields = fields(on)
        assertThat(onFields.flags).containsExactly("force_repeat")
        assertThat(onFields.value).isEqualTo("a")

        val off = onFields.withFlag("force_repeat", false)!!
        assertThat(fields(off).flags).isEmpty()
        assertThat(fields(off).value).isEqualTo("a")
    }

    @Test
    fun displayOnlyRoundTripKeepsTheText() {
        val on = fields("a").withDisplayOnly(true)!!
        val onFields = fields(on)
        assertThat(onFields.displayOnly).isTrue()
        assertThat(onFields.value).isEqualTo("a")
        // A display-only key has no separate label.
        assertThat(onFields.canEditLabel).isFalse()

        val off = onFields.withDisplayOnly(false)!!
        assertThat(fields(off).displayOnly).isFalse()
        assertThat(fields(off).value).isEqualTo("a")
    }

    @Test
    fun aKeyEventCannotBecomeDisplayOnlyBecauseThatWouldDropItsAction() {
        val f = fields(":keyevent:66")
        assertThat(f.canEditFlags).isTrue()
        assertThat(f.canToggleDisplayOnly).isFalse()
        assertThat(f.withDisplayOnly(true)).isEqualTo(":keyevent:66")
    }

    @Test
    fun aCommandNameKeepsItsNameAndGainsALabelThroughTheLabeledSyntax() {
        val f = fields("cursor_left_char", "cursor_left_char")
        assertThat(f.canEditFlags).isFalse()
        assertThat(f.withFlag("small", true)).isEqualTo("cursor_left_char")

        val out = f.withLabel("L")!!
        assertThat(out).isEqualTo("L:cursor_left_char")
        val parts = KeyDefinitionText.parse(out)!!
        assertThat(parts.syntax).isEqualTo(KeyDefinitionParts.Syntax.LABELED)
        assertThat(parts.kind).isEqualTo("name")
        assertThat(parts.payload).isEqualTo("cursor_left_char")
    }

    @Test
    fun aMacroIsNotRewrittenAsText() {
        val f = fields("a,b")
        assertThat(f.canEditFlags).isFalse()
        assertThat(f.withFlag("small", true)).isEqualTo("a,b")
    }

    @Test
    fun aMacroGainsItsLabelAsAMacroNotAsText() {
        val f = fields("selectAll,paste")
        assertThat(f.canEditLabel).isTrue()
        assertThat(f.withLabel("↻")).isEqualTo("↻:selectAll,paste")
        val labeled = fields("↻:selectAll,paste")
        assertThat(labeled.label).isEqualTo("↻")
        assertThat(labeled.value).isEqualTo("selectAll,paste")
        assertThat(labeled.withLabel("")).isEqualTo("selectAll,paste")
        assertThat(labeled.withValue("selectAll,copy")).isEqualTo("↻:selectAll,copy")
    }

    @Test
    fun aLoneCommaIsStillAnOrdinaryKey() {
        assertThat(fields(",").canEditFlags).isTrue()
    }

    @Test
    fun removingTheLabelOfALabeledTextKeyLeavesPlainText() {
        val f = fields("A:'abc'")
        assertThat(f.label).isEqualTo("A")
        assertThat(f.value).isEqualTo("abc")
        assertThat(f.withLabel("")).isEqualTo("abc")
    }

    @Test
    fun editingTheValueOfADetailedKeyKeepsItsLabelAndFlags() {
        val detailed = fields("a").withFlag("small", true)!!
        val labeled = fields(detailed).withLabel("A")!!
        val out = fields(labeled).withValue("b")!!
        val parts = KeyDefinitionText.parse(out)!!
        assertThat(parts.payload).isEqualTo("b")
        assertThat(parts.symbol).isEqualTo("A")
        assertThat(parts.flags).containsExactly("small")
    }

    private val hold = listOf("force_repeat", "force_popover")

    @Test
    fun holdFlagsExcludeEachOther() {
        val repeat = fields("a").withExclusiveFlag(hold, "force_repeat")!!
        assertThat(fields(repeat).flags).containsExactly("force_repeat")

        val popup = fields(repeat).withExclusiveFlag(hold, "force_popover")!!
        assertThat(fields(popup).flags).containsExactly("force_popover")

        val neither = fields(popup).withExclusiveFlag(hold, null)!!
        assertThat(fields(neither).flags).isEmpty()
        assertThat(fields(neither).value).isEqualTo("a")
    }

    @Test
    fun aConflictingPairIsResolvedToTheChosenOne() {
        val both = fields("a").withFlag("force_repeat", true)!!.let { fields(it).withFlag("force_popover", true)!! }
        assertThat(fields(both).flags).containsExactly("force_repeat", "force_popover")

        val resolved = fields(both).withExclusiveFlag(hold, "force_popover")!!
        assertThat(fields(resolved).flags).containsExactly("force_popover")
    }

    @Test
    fun exclusiveFlagLeavesOtherFlagsAlone() {
        val small = fields("a").withFlag("small", true)!!
        val out = fields(small).withExclusiveFlag(hold, "force_repeat")!!
        assertThat(fields(out).flags).containsExactly("small", "force_repeat")

        val switched = fields(out).withExclusiveFlag(hold, "force_popover")!!
        assertThat(fields(switched).flags).containsExactly("small", "force_popover")
    }

    @Test
    fun exclusiveFlagIsRefusedWhereFlagsCannotBeEdited() {
        val command = fields("cursor_left_char", "cursor_left_char")
        assertThat(command.withExclusiveFlag(hold, "force_repeat")).isEqualTo("cursor_left_char")
        assertThat(fields(null).withExclusiveFlag(hold, "force_repeat")).isNull()
    }

    @Test
    fun variantsUseThePipeThatTheKeyboardParserReads() {
        val rows = VariantListEditor.parse("a|b;c")
        assertThat(rows).containsExactly(listOf("a", "b"), listOf("c")).inOrder()
        assertThat(VariantListEditor.flatten(rows)).containsExactly("a", "b", "c").inOrder()
        assertThat(VariantListEditor.format(rows)).isEqualTo("a|b;c")
    }

    @Test
    fun aVariantMayBeAMacroOrCarryFlagsBecauseCommasAreNotSeparators() {
        val raw = "x,y|:str flags='small,hidden':'z'"
        val rows = VariantListEditor.parse(raw)
        assertThat(VariantListEditor.flatten(rows)).containsExactly("x,y", ":str flags='small,hidden':'z'").inOrder()
        assertThat(VariantListEditor.format(rows)).isEqualTo(raw)
    }

    @Test
    fun variantsIgnoreBlankRowsAndItems() {
        assertThat(VariantListEditor.parse(null)).isEmpty()
        assertThat(VariantListEditor.parse(" ; |a| ;; ")).containsExactly(listOf("a"))
        assertThat(VariantListEditor.format(emptyList())).isNull()
    }

    @Test
    fun addingAVariantGoesOnTheLastRow() {
        val rows = VariantListEditor.parse("a|b;c")
        assertThat(VariantListEditor.format(VariantListEditor.add(rows, "d"))).isEqualTo("a|b;c|d")
        assertThat(VariantListEditor.format(VariantListEditor.add(emptyList(), "x"))).isEqualTo("x")
    }

    @Test
    fun aVariantCanBeAddedToAnyRowOrToANewOne() {
        val rows = VariantListEditor.parse("a|b;c")
        assertThat(VariantListEditor.format(VariantListEditor.addToRow(rows, 0, "X"))).isEqualTo("a|b|X;c")
        assertThat(VariantListEditor.format(VariantListEditor.addToRow(rows, 1, "X"))).isEqualTo("a|b;c|X")
        // The row count (or beyond) means a new row; with no rows at all the first one.
        assertThat(VariantListEditor.format(VariantListEditor.addToRow(rows, 2, "X"))).isEqualTo("a|b;c;X")
        assertThat(VariantListEditor.format(VariantListEditor.addToRow(emptyList(), 0, "X"))).isEqualTo("X")
    }

    @Test
    fun theAddedVariantIsFoundAtItsReadingPosition() {
        val rows = VariantListEditor.parse("a|b;c")
        for (target in 0..2) {
            val added = VariantListEditor.addToRow(rows, target, "X")
            val at = VariantListEditor.flatIndexOfAdded(rows, target)
            assertThat(VariantListEditor.flatten(added)[at]).isEqualTo("X")
        }
        assertThat(VariantListEditor.flatIndexOfAdded(emptyList(), 0)).isEqualTo(0)
    }

    @Test
    fun replacingAVariantKeepsItsCell() {
        val rows = VariantListEditor.parse("a|b;c")
        assertThat(VariantListEditor.format(VariantListEditor.replaceAt(rows, 0, "A"))).isEqualTo("A|b;c")
        assertThat(VariantListEditor.format(VariantListEditor.replaceAt(rows, 1, "B"))).isEqualTo("a|B;c")
        assertThat(VariantListEditor.format(VariantListEditor.replaceAt(rows, 2, "C"))).isEqualTo("a|b;C")
        assertThat(VariantListEditor.format(VariantListEditor.replaceAt(rows, 9, "Z"))).isEqualTo("a|b;c")
    }

    @Test
    fun aVariantIsEditedLikeAnyOtherKeyDefinition() {
        val rows = VariantListEditor.parse("a|b")
        val labeled = fields(VariantListEditor.flatten(rows)[1]).withLabel("B")!!
        val out = VariantListEditor.format(VariantListEditor.replaceAt(rows, 1, labeled))!!
        val items = VariantListEditor.flatten(VariantListEditor.parse(out))
        assertThat(items).hasSize(2)
        assertThat(items[0]).isEqualTo("a")
        assertThat(fields(items[1]).label).isEqualTo("B")
        assertThat(fields(items[1]).value).isEqualTo("b")
    }

    @Test
    fun removingAVariantByItsIndexDropsAnEmptiedRow() {
        val rows = VariantListEditor.parse("a|b;c")
        assertThat(VariantListEditor.format(VariantListEditor.removeAt(rows, 1))).isEqualTo("a;c")
        assertThat(VariantListEditor.format(VariantListEditor.removeAt(rows, 2))).isEqualTo("a|b")
        assertThat(VariantListEditor.format(VariantListEditor.removeAt(rows, 0))).isEqualTo("b;c")
        assertThat(VariantListEditor.format(VariantListEditor.removeAt(VariantListEditor.parse("x"), 0))).isNull()
    }

    @Test
    fun variantItemsCannotContainTheSeparators() {
        assertThat(VariantListEditor.isValidItem("a")).isTrue()
        assertThat(VariantListEditor.isValidItem("a,b")).isTrue()
        assertThat(VariantListEditor.isValidItem("")).isFalse()
        assertThat(VariantListEditor.isValidItem("a|b")).isFalse()
        assertThat(VariantListEditor.isValidItem("a;b")).isFalse()
    }
}
