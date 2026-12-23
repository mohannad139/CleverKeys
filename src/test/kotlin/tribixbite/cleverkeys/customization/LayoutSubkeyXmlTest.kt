package tribixbite.cleverkeys.customization

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

/** Position-addressed subkey edits of layout XML text (pure DOM; see [LayoutSubkeyXml]). */
class LayoutSubkeyXmlTest {

    private val xml = """<?xml version="1.0" encoding="utf-8"?>
<keyboard name="Test" script="latin" language="fa">
  <!-- a comment survives -->
  <row>
    <key key0="q" key2="1" nw="@"/>
    <key c="w" ne="2"/>
  </row>
  <row>
    <key key0="a" key1="&amp;"/>
  </row>
</keyboard>
"""

    @Test
    fun countsKeysPerRowInOrder() {
        assertThat(LayoutSubkeyXml.keyCounts(xml)).containsExactly(2, 1).inOrder()
    }

    @Test
    fun settingASlotReplacesBothSynonyms() {
        // key0="q" has key2 (NE) as a numbered synonym: the parser rejects key2 + ne together.
        val out = LayoutSubkeyXml.setSubkey(xml, 0, 0, SwipeDirection.NE, "voice_input")
        assertThat(out).contains("ne=\"voice_input\"")
        assertThat(out).doesNotContain("key2=")
        assertThat(out).contains("nw=\"@\"") // the other slots stay
    }

    @Test
    fun removingASlotDropsBothSynonyms() {
        val out = LayoutSubkeyXml.setSubkey(xml, 1, 0, SwipeDirection.NW, null)
        assertThat(out).doesNotContain("key1=")
        assertThat(out).doesNotContain("&amp;")
    }

    @Test
    fun valuesAreEscaped() {
        val out = LayoutSubkeyXml.setSubkey(xml, 0, 1, SwipeDirection.S, "'a\"b<c'")
        assertThat(out).contains("s=\"'a&quot;b&lt;c'\"")
    }

    @Test
    fun renameAndRootAttributesAndCommentsSurvive() {
        val out = LayoutSubkeyXml.rename(LayoutSubkeyXml.setSubkey(xml, 0, 0, SwipeDirection.E, "x"), "Test (modified)")
        assertThat(out).contains("name=\"Test (modified)\"")
        assertThat(out).contains("language=\"fa\"")
        assertThat(out).contains("<!-- a comment survives -->")
        assertThat(out.trimStart()).startsWith("<?xml")
    }

    @Test
    fun noDeclarationIsAddedWhenThereWasNone() {
        val bare = "<keyboard><row><key key0=\"a\"/></row></keyboard>"
        assertThat(LayoutSubkeyXml.setSubkey(bare, 0, 0, SwipeDirection.N, "b").trimStart()).startsWith("<keyboard")
    }

    @Test
    fun aMissingKeyIsAnError() {
        assertThrows(IllegalArgumentException::class.java) {
            LayoutSubkeyXml.setSubkey(xml, 1, 5, SwipeDirection.N, "b")
        }
        assertThrows(IllegalArgumentException::class.java) {
            LayoutSubkeyXml.setSubkey(xml, 9, 0, SwipeDirection.N, "b")
        }
    }

    @Test
    fun attributeNamesFollowTheParser() {
        // KeyboardData.Key.parse: key1 nw, key2 ne, key3 sw, key4 se, key5 w, key6 e, key7 n, key8 s.
        val expected = mapOf(
            SwipeDirection.NW to "key1", SwipeDirection.NE to "key2", SwipeDirection.SW to "key3",
            SwipeDirection.SE to "key4", SwipeDirection.W to "key5", SwipeDirection.E to "key6",
            SwipeDirection.N to "key7", SwipeDirection.S to "key8",
        )
        for ((dir, attr) in expected) assertThat(LayoutSubkeyXml.numberedAttribute(dir)).isEqualTo(attr)
    }

    // --- visual layout editor operations (setMain / setKeyAttribute / keyAttributes / rowCount) ---

    @Test
    fun keyAttributesAreReportedInDocumentOrderWithTheFilesOwnNames() {
        assertThat(LayoutSubkeyXml.keyAttributes(xml, 0, 0).keys).containsExactly("key0", "key2", "nw").inOrder()
        assertThat(LayoutSubkeyXml.keyAttributes(xml, 1, 0)["key1"]).isEqualTo("&")
        assertThat(LayoutSubkeyXml.rowCount(xml)).isEqualTo(2)
    }

    @Test
    fun settingTheMainValueReplacesKey0AndKeepsTheRest() {
        val out = LayoutSubkeyXml.setMain(xml, 0, 0, "ھ")
        val attrs = LayoutSubkeyXml.keyAttributes(out, 0, 0)
        assertThat(attrs).containsEntry("c", "ھ")
        assertThat(attrs).doesNotContainKey("key0")
        assertThat(attrs).containsEntry("key2", "1")
        assertThat(out).contains("<!-- a comment survives -->")
    }

    @Test
    fun settingTheMainValueToNullRemovesIt() {
        val out = LayoutSubkeyXml.setMain(xml, 0, 1, null)
        assertThat(LayoutSubkeyXml.keyAttributes(out, 0, 1)).doesNotContainKey("c")
        assertThat(LayoutSubkeyXml.keyAttributes(out, 0, 1)).containsEntry("ne", "2")
    }

    @Test
    fun aKeyDefinitionWithQuotesSurvivesARoundTrip() {
        val value = ":str symbol='x':'y\"z'"
        val out = LayoutSubkeyXml.setMain(xml, 1, 0, value)
        assertThat(LayoutSubkeyXml.keyAttributes(out, 1, 0)["c"]).isEqualTo(value)
    }

    @Test
    fun otherAttributesCanBeSetAndRemoved() {
        val withWidth = LayoutSubkeyXml.setKeyAttribute(xml, 0, 1, "width", "4.0")
        assertThat(LayoutSubkeyXml.keyAttributes(withWidth, 0, 1)).containsEntry("width", "4.0")
        val replaced = LayoutSubkeyXml.setKeyAttribute(withWidth, 0, 1, "width", "5.0")
        assertThat(LayoutSubkeyXml.keyAttributes(replaced, 0, 1)["width"]).isEqualTo("5.0")
        val removed = LayoutSubkeyXml.setKeyAttribute(replaced, 0, 1, "width", null)
        assertThat(LayoutSubkeyXml.keyAttributes(removed, 0, 1)).doesNotContainKey("width")
    }

    @Test
    fun editingAMissingKeyThrows() {
        assertThrows(IllegalArgumentException::class.java) { LayoutSubkeyXml.setMain(xml, 9, 0, "x") }
        assertThrows(IllegalArgumentException::class.java) { LayoutSubkeyXml.keyAttributes(xml, 0, 9) }
    }

    // --- structural edits (insert / duplicate / delete / move keys and rows) ---

    private val grid = """<?xml version="1.0" encoding="utf-8"?>
<keyboard name="T">
  <row>
    <key c="a"/>
    <!-- between -->
    <key c="b" width="2"/>
    <key c="c"/>
  </row>
  <row>
    <key c="d"/>
  </row>
</keyboard>
"""

    private fun mains(x: String) = LayoutSubkeyXml.mainValues(x).map { row -> row.map { it ?: "-" } }

    @Test
    fun deletingAKeyRemovesItsWholeLineAndKeepsComments() {
        val out = LayoutSubkeyXml.deleteKey(grid, 0, 1)
        assertThat(mains(out)).containsExactly(listOf("a", "c"), listOf("d")).inOrder()
        assertThat(out).contains("    <!-- between -->\n    <key c=\"c\"/>")
        assertThat(out).doesNotContain("\n\n")
    }

    @Test
    fun insertingAKeyUsesTheNeighboursIndentation() {
        val middle = LayoutSubkeyXml.insertKey(grid, 0, 1, "X")
        assertThat(mains(middle)[0]).containsExactly("a", "X", "b", "c").inOrder()
        assertThat(middle).contains("    <key c=\"X\"/>\n    <key c=\"b\"")
        val last = LayoutSubkeyXml.insertKey(grid, 0, 3, "Z")
        assertThat(last).contains("    <key c=\"c\"/>\n    <key c=\"Z\"/>\n  </row>")
    }

    @Test
    fun duplicatingAKeyKeepsItsAttributes() {
        val out = LayoutSubkeyXml.duplicateKey(grid, 0, 1)
        assertThat(mains(out)[0]).containsExactly("a", "b", "b", "c").inOrder()
        assertThat(LayoutSubkeyXml.keyAttributes(out, 0, 2)["width"]).isEqualTo("2")
    }

    @Test
    fun movingAKeySwapsItWithItsNeighbour() {
        assertThat(mains(LayoutSubkeyXml.moveKey(grid, 0, 0, 1))[0]).containsExactly("b", "a", "c").inOrder()
        assertThat(mains(LayoutSubkeyXml.moveKey(grid, 0, 2, -1))[0]).containsExactly("a", "c", "b").inOrder()
        assertThrows(IllegalArgumentException::class.java) { LayoutSubkeyXml.moveKey(grid, 0, 0, -1) }
    }

    @Test
    fun rowAndKeyboardAttributesAreEditedInTheirOwnTagsOnly() {
        val h = LayoutSubkeyXml.setRowAttribute(grid, 1, "height", "1.5")
        assertThat(LayoutSubkeyXml.rowAttributes(h, 1)["height"]).isEqualTo("1.5")
        assertThat(LayoutSubkeyXml.rowAttributes(h, 0)).doesNotContainKey("height")
        assertThat(mains(h)).isEqualTo(mains(grid))
        assertThat(h).contains("<!-- between -->")

        // Setting it again replaces it; null removes it.
        val again = LayoutSubkeyXml.setRowAttribute(h, 1, "height", "2")
        assertThat(LayoutSubkeyXml.rowAttributes(again, 1)["height"]).isEqualTo("2")
        val removed = LayoutSubkeyXml.setRowAttribute(again, 1, "height", null)
        assertThat(LayoutSubkeyXml.rowAttributes(removed, 1)).doesNotContainKey("height")
        assertThrows(IllegalArgumentException::class.java) { LayoutSubkeyXml.setRowAttribute(grid, 9, "height", "1") }

        val kb = LayoutSubkeyXml.setKeyboardAttribute(grid, "bottom_row", "false")
        assertThat(LayoutSubkeyXml.keyboardAttributes(kb)["bottom_row"]).isEqualTo("false")
        assertThat(mains(kb)).isEqualTo(mains(grid))
        val kbRemoved = LayoutSubkeyXml.setKeyboardAttribute(kb, "bottom_row", null)
        assertThat(LayoutSubkeyXml.keyboardAttributes(kbRemoved)).doesNotContainKey("bottom_row")
    }

    @Test
    fun swappingKeysTradesTheWholeElementsEvenAcrossRows() {
        // b (width 2) goes to the second row, d comes to its place; each carries its own attributes.
        val across = LayoutSubkeyXml.swapKeys(grid, 0, 1, 1, 0)
        assertThat(mains(across)).containsExactly(listOf("a", "d", "c"), listOf("b")).inOrder()
        assertThat(LayoutSubkeyXml.keyAttributes(across, 1, 0)["width"]).isEqualTo("2")
        assertThat(across).contains("<!-- between -->")

        // Within a row, in either argument order.
        assertThat(mains(LayoutSubkeyXml.swapKeys(grid, 0, 0, 0, 2))[0]).containsExactly("c", "b", "a").inOrder()
        assertThat(mains(LayoutSubkeyXml.swapKeys(grid, 0, 2, 0, 0))[0]).containsExactly("c", "b", "a").inOrder()

        // Swapping twice puts everything back, and a key with itself is no change.
        assertThat(LayoutSubkeyXml.swapKeys(across, 0, 1, 1, 0)).isEqualTo(grid)
        assertThat(LayoutSubkeyXml.swapKeys(grid, 0, 1, 0, 1)).isEqualTo(grid)
        assertThrows(IllegalArgumentException::class.java) { LayoutSubkeyXml.swapKeys(grid, 0, 0, 5, 0) }
    }

    @Test
    fun rowsCanBeInsertedDuplicatedMovedAndDeleted() {
        val inserted = LayoutSubkeyXml.insertRow(grid, 1, "N")
        assertThat(mains(inserted)).containsExactly(listOf("a", "b", "c"), listOf("N"), listOf("d")).inOrder()
        assertThat(inserted).contains("  <row>\n    <key c=\"N\"/>\n  </row>\n  <row>")
        assertThat(mains(LayoutSubkeyXml.duplicateRow(grid, 1))).hasSize(3)
        assertThat(mains(LayoutSubkeyXml.moveRow(grid, 0, 1))[0]).containsExactly("d")
        assertThat(mains(LayoutSubkeyXml.deleteRow(grid, 0))).containsExactly(listOf("d"))
    }

    @Test
    fun editsWorkOnOneLineLayoutsAndEmptyRows() {
        val inline = "<keyboard><row><key c=\"a\"/><key c=\"b\"/></row></keyboard>"
        assertThat(mains(LayoutSubkeyXml.insertKey(inline, 0, 1, "X"))[0]).containsExactly("a", "X", "b").inOrder()
        assertThat(mains(LayoutSubkeyXml.deleteKey(inline, 0, 0))[0]).containsExactly("b")
        val empty = "<keyboard>\n  <row/>\n</keyboard>\n"
        assertThat(mains(LayoutSubkeyXml.insertKey(empty, 0, 0, "q"))[0]).containsExactly("q")
    }

    @Test
    fun structuralEditsKeepWindowsLineEndings() {
        val crlf = grid.replace("\n", "\r\n")
        for (out in listOf(
            LayoutSubkeyXml.deleteKey(crlf, 0, 1),
            LayoutSubkeyXml.insertKey(crlf, 0, 1, "X"),
            LayoutSubkeyXml.insertRow(crlf, 1, "N"),
        )) {
            assertThat(out.replace("\r\n", "")).doesNotContain("\n")
        }
    }

    @Test
    fun dragAndDropMovesAKeyOrRowToAnyPosition() {
        assertThat(mains(LayoutSubkeyXml.moveKeyTo(grid, 0, 0, 2))[0]).containsExactly("b", "c", "a").inOrder()
        assertThat(mains(LayoutSubkeyXml.moveKeyTo(grid, 0, 2, 0))[0]).containsExactly("c", "a", "b").inOrder()
        assertThat(LayoutSubkeyXml.moveKeyTo(grid, 0, 1, 1)).isEqualTo(grid)
        assertThat(LayoutSubkeyXml.moveKeyTo(grid, 0, 0, 2)).contains("<!-- between -->")
        val rows = LayoutSubkeyXml.insertRow(LayoutSubkeyXml.insertRow(grid, 2, "e"), 3, "f")
        assertThat(mains(LayoutSubkeyXml.moveRowTo(rows, 0, 3)).map { it.first() })
            .containsExactly("d", "e", "f", "a").inOrder()
        assertThat(mains(LayoutSubkeyXml.moveRowTo(rows, 3, 1)).map { it.first() })
            .containsExactly("a", "f", "d", "e").inOrder()
        assertThrows(IllegalArgumentException::class.java) { LayoutSubkeyXml.moveKeyTo(grid, 0, 0, 3) }
    }

    // --- preview XML (one row / one key on its own) ---

    @Test
    fun aRowPreviewKeepsOnlyThatRow() {
        val out = LayoutSubkeyXml.rowPreviewXml(grid, 1)
        assertThat(LayoutSubkeyXml.rowCount(out)).isEqualTo(1)
        assertThat(mains(out)).containsExactly(listOf("d"))
        assertThrows(IllegalArgumentException::class.java) { LayoutSubkeyXml.rowPreviewXml(grid, 5) }
    }

    @Test
    fun aKeyPreviewIsOneKeyAtItsRealProportions() {
        val out = LayoutSubkeyXml.keyPreviewXml(grid, 0, 1, 10f)
        assertThat(LayoutSubkeyXml.keyCounts(out)).containsExactly(1)
        val attrs = LayoutSubkeyXml.keyAttributes(out, 0, 0)
        assertThat(attrs).containsEntry("c", "b")
        assertThat(attrs).containsEntry("width", "2")
        assertThat(out).startsWith("<keyboard width=\"10.0\"><row height=\"1\">")
        assertThrows(IllegalArgumentException::class.java) { LayoutSubkeyXml.keyPreviewXml(grid, 0, 9, 10f) }
    }
}
