package com.downbound.mobile
import org.junit.Assert.*
import org.junit.Test
class GoTorrentPolicyTest {
 @Test fun quietSwarmDoesNotTriggerARebuildAndDiscoveryBacksOff(){
   assertFalse(GoTorrentPolicy.shouldRefreshDiscovery(59999,60000,0,0,false,false))
   assertTrue(GoTorrentPolicy.shouldRefreshDiscovery(60000,60000,0,0,false,false))
   assertFalse(GoTorrentPolicy.shouldRefreshDiscovery(120000,119999,1,0,false,false))
   assertTrue(GoTorrentPolicy.shouldRefreshDiscovery(259200000,480000,3,0,false,false))
   assertFalse(GoTorrentPolicy.shouldRefreshDiscovery(259200000,480000,3,1,false,false))
   assertFalse(GoTorrentPolicy.shouldRefreshDiscovery(259200000,480000,3,0,true,false))
   assertFalse(GoTorrentPolicy.shouldRefreshDiscovery(259200000,480000,3,0,false,true))
   assertEquals("No peers yet; retrying",GoTorrentPolicy.phase(false,false,0,0,259200000))
   assertEquals("Waiting for available pieces; retrying",GoTorrentPolicy.phase(false,false,0,4,259200000))
   assertFalse(GoTorrentPolicy.networkChanged(1L,1L,259200000))
   assertFalse(GoTorrentPolicy.networkChanged(1L,2L,4999))
   assertTrue(GoTorrentPolicy.networkChanged(1L,2L,5000))
 }
 @Test fun etaHandlesNoPeersAndCompletion(){
   assertNull(GoTorrentPolicy.etaSeconds(100,0,0))
   assertNull(GoTorrentPolicy.etaSeconds(100,100,10))
   assertEquals(7L,GoTorrentPolicy.etaSeconds(100,35,10))
   assertEquals("1h 1m",GoTorrentPolicy.etaLabel(3660))
 }
 @Test fun adaptsOnlyDownwardUnderPressure(){
   assertEquals(160,GoTorrentPolicy.peerBudget(1,false,false,false))
   assertEquals(100,GoTorrentPolicy.peerBudget(2,false,false,false))
   assertEquals(64,GoTorrentPolicy.peerBudget(1,true,false,false))
   assertEquals(48,GoTorrentPolicy.peerBudget(1,false,true,false))
   assertEquals(48,GoTorrentPolicy.peerBudget(1,false,false,true))
   assertEquals(60000L,GoTorrentPolicy.discoveryRetryMillis(0))
   assertEquals(480000L,GoTorrentPolicy.discoveryRetryMillis(9))
 }
 @Test fun statsHaveConsistentUnitsAndHonestTinyProgress(){
   assertEquals("1.0 KiB/s",GoTorrentStats.rate(1024))
   assertEquals("1.00 MiB/s",GoTorrentStats.rate(1048576))
   assertEquals("<0.1%",GoTorrentStats.percent(1,100000))
   assertEquals("0.5%",GoTorrentStats.percent(5,1000))
   assertEquals("1d 2h",GoTorrentPolicy.etaLabel(93600))
   val stats=GoTorrentStats("Downloading",1025,0,2,2,3,2,1,null,0,123L)
   assertEquals(stats,GoTorrentStats.decode(stats.encode()))
   val eta=GoTorrentEta()
   assertEquals(100L,eta.update(100,1000,10000,0))
   val next=eta.update(200,2500,10000,0)!!
   assertTrue(next in 51..99)
   assertNull(eta.update(0,4000,10000,0))
   assertEquals(50L,eta.update(200,5500,10000,0))
 }
 @Test fun longNamesRetainOriginalExtension(){
   val name="a".repeat(130)+".mkv"
   assertTrue(GoTorrentPolicy.safeExportName(name.take(120),name).endsWith(".mkv"))
   assertEquals("clip.mp4",GoTorrentPolicy.safeExportName("clip.mp4","clip.mp4"))
 }
}
