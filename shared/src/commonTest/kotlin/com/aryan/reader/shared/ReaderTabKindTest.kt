package com.aryan.reader.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ReaderTabKindTest {
    @Test
    fun pageRendererFormatsBelongToFixedLayoutTabs() {
        listOf(FileType.PDF, FileType.CBZ, FileType.CBR, FileType.CB7, FileType.CBT, FileType.PPTX)
            .forEach { assertEquals(ReaderTabKind.FIXED_LAYOUT, it.readerTabKind(), "type=$it") }
    }

    @Test
    fun reflowFormatsBelongToTextTabs() {
        listOf(
            FileType.EPUB, FileType.TXT, FileType.MD, FileType.HTML, FileType.MOBI, FileType.FB2,
            FileType.DOCX, FileType.DOC, FileType.ODT, FileType.FODT,
        ).forEach { assertEquals(ReaderTabKind.TEXT, it.readerTabKind(), "type=$it") }
    }

    @Test
    fun unsupportedFormatsHaveNoTabKind() {
        assertNull(FileType.UNKNOWN.readerTabKind())
        assertNull(FileType.AUDIOBOOK.readerTabKind())
    }

    @Test
    fun persistedKindsRoundTripAndUnknownValuesAreRejected() {
        ReaderTabKind.entries.forEach { assertEquals(it, ReaderTabKind.fromPersisted(it.persistedValue)) }
        assertNull(ReaderTabKind.fromPersisted("audio"))
        assertNull(ReaderTabKind.fromPersisted(null))
    }

    @Test
    fun derivedReflowBooksDoNotOwnTabs() {
        assertEquals(true, "abc123_reflow".isDerivedReflowBookId())
        assertEquals(false, "abc123".isDerivedReflowBookId())
        assertEquals(false, "reflow_abc123".isDerivedReflowBookId())
    }
}
