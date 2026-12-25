package com.corejbh.coradian.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AttachmentTest {

    @Test
    fun `what was joined comes apart again`() {
        val document = "[계약서.pdf]\n1조\n\n---\n2조"
        val parts = Attachment.split(Attachment.join("보증금이 얼마야?", document))
        assertEquals("보증금이 얼마야?", parts.question)
        assertEquals(document, parts.document)
    }

    @Test
    fun `a message without a document is all question`() {
        assertEquals("안녕", Attachment.join("안녕", null))
        assertNull(Attachment.split("안녕").document)
        // A line the user typed is not an attachment.
        assertNull(Attachment.split("위\n\n---\n아래").document)
    }
}
