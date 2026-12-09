package com.downbound.mobile

import org.junit.Assert.*
import org.junit.Test

class GoTorrentFolderExportTest {
    @Test fun namesAreStableAndUniqueByIndex() {
        assertEquals("0-movie.mp4",GoTorrentFolderExport.fileName(0,"movie.mp4"))
        assertNotEquals(GoTorrentFolderExport.fileName(0,"movie.mp4"),GoTorrentFolderExport.fileName(1,"movie.mp4"))
        assertFalse(GoTorrentFolderExport.fileName(2,"a/b\\\\c.mp4").contains('/'))
        assertFalse(GoTorrentFolderExport.fileName(2,"a/b\\\\c.mp4").contains('\\'))
        assertEquals("Torrent",GoTorrentFolderExport.component("..",80))
        assertTrue(GoTorrentFolderExport.fileName(2,"a".repeat(200)+".mp4").endsWith(".mp4"))
    }
}
