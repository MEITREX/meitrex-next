package de.unistuttgart.iste.meitrex.media.upload

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class FileSignatureTest {
    private fun looks(extension: String, start: String) = looksLike(extension, start.toByteArray(Charsets.ISO_8859_1))

    @Test
    fun `known types are recognised by their first bytes`() {
        val zip = "PK\u0003\u0004..."
        val old = "\u00D0\u00CF\u0011\u00E0\u00A1\u00B1\u001A\u00E1..."
        for ((extension, start) in listOf(
            "pdf" to "%PDF-1.7", "pdf" to "\r\n%PDF-1.4", "png" to "\u0089PNG\r\n\u001A\n...", "jpg" to "\u00FF\u00D8\u00FF\u00E0", "gif" to "GIF89a",
            "zip" to zip, "docx" to zip, "pptx" to zip, "odp" to zip, "docx" to old, "doc" to old, "doc" to "{\\rtf1",
        )) assertThat(looks(extension, start)).describedAs("$extension $start").isTrue()
        for (extension in listOf("pdf", "png", "jpg", "jpeg", "gif", "zip", "docx", "pptx", "xlsx", "doc", "ppt")) {
            for (start in listOf("<!DOCTYPE html>", "MZ", "")) assertThat(looks(extension, start)).describedAs("$extension $start").isFalse()
        }
        assertThat(looks("pptx", "%PDF-1.7")).isFalse()
        assertThat(looks("kt", "fun main()")).isTrue()
    }
}
