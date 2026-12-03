package com.downbound.mobile

import org.junit.Assert.*
import org.junit.Test

class GoExportRecordTest {
    @Test fun roundTripAndScope() {
        val record=GoExportRecord("content://media/external/downloads/123",1234,"video/mp4")
        assertEquals(record,GoExportRecord.decode(record.encode()))
        assertTrue(GoExportRecord.isDownloadsUri("content://media/external_primary/downloads/5"))
        for(uri in listOf("content://media/external/images/media/123","content://evil/external/downloads/123",
            "content://media/external/downloads/123?delete=true","content://media/external/downloads/0","file:///tmp/x"))
            assertFalse(GoExportRecord.isDownloadsUri(uri))
        assertTrue(runCatching{GoExportRecord(record.uri,0,record.mime)}.isFailure)
    }
    @Test fun sealedJournalRoundTripsAndRejectsInvalidDigests() {
        val record=GoExportRecord("content://media/external/downloads/123",1234,"video/mp4","a".repeat(64))
        assertEquals(record,GoExportRecord.decode(record.encode()))
        assertNull(GoExportRecord.decode(record.copy(sha256=null).encode()).sha256)
        assertTrue(runCatching { record.copy(sha256="not-a-digest") }.isFailure)
    }
    @Test fun recoveryNeverDeletesPublishedOrForeignRows() {
        fun decide(owned:Boolean=true,exists:Boolean=true,pending:Boolean=false,bytes:Long=1234,mime:Boolean=true,abandoned:Boolean=false)=
            GoExportPolicy.decide(owned,exists,pending,bytes,1234,mime,abandoned)
        assertEquals(GoExportAction.RECOVER_PUBLISHED,decide())
        assertEquals(GoExportAction.CLEAR_MISSING,decide(exists=false))
        assertEquals(GoExportAction.DELETE_PENDING,decide(pending=true,bytes=3))
        assertEquals(GoExportAction.BLOCK,decide(owned=false,pending=true))
        assertEquals(GoExportAction.BLOCK,decide(bytes=1))
        assertEquals(GoExportAction.BLOCK,decide(mime=false))
        assertEquals(GoExportAction.PRESERVE_PUBLISHED,decide(abandoned=true,bytes=1))
        assertEquals(GoExportAction.BLOCK,decide(owned=false,abandoned=true))
    }
}
