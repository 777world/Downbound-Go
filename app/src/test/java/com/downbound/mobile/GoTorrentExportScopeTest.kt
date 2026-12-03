package com.downbound.mobile
import org.junit.Assert.*
import org.junit.Test

class GoTorrentExportScopeTest {
    @Test fun exactOwnerAndTorrentPathRequired() {
        val pkg="com.downbound.mobile"
        val base="Download/Downbound Go/"
        fun owns(owner:String?,path:String?)=GoTorrentExportScope.ownsRow(pkg,owner,path,base)
        assertTrue(owns(pkg,base+"Torrents/Sintel/"))
        assertTrue(owns(pkg,base+"Torrents/Sintel/sub/"))
        assertFalse(owns("other",base+"Torrents/Sintel/"))
        assertFalse(owns(null,base+"Torrents/Sintel/"))
        assertFalse(owns(pkg,base))
        assertFalse(owns(pkg,base+"Torrents/"))
        assertFalse(owns(pkg,base+"Torrents/../"))
        assertFalse(owns(pkg,base+"Torrents/Other//"))
        assertFalse(owns(pkg,base+"TorrentsFake/Sintel/"))
    }
}
