package com.downbound.mobile
import org.junit.Assert.*
import org.junit.Test
class GoMediaIntegrityTest {
 @Test fun rejectsShortOrMissingDuration(){
   assertFalse(GoMediaIntegrity.durationMatches(600000,590000))
   assertFalse(GoMediaIntegrity.durationMatches(20000,0))
   assertTrue(GoMediaIntegrity.durationMatches(600000,599900))
   assertTrue(GoMediaIntegrity.durationMatches(0,0))
 }
 @Test fun audioTimelineRejectsTruncatedTrack(){
   assertTrue(GoMediaIntegrity.audioTimelineMatches(11791,11875))
   assertFalse(GoMediaIntegrity.audioTimelineMatches(11791,23))
   assertFalse(GoMediaIntegrity.audioTimelineMatches(10000,0))
   assertTrue(GoMediaIntegrity.audioTimelineMatches(1000,900))
 }
 @Test fun duplicateNamesKeepRealExtensions(){
   assertEquals("clip.en (1).vtt",GoDownloadDestination.numberedName("clip.en.vtt",1))
   assertEquals("clip (2).mp4",GoDownloadDestination.numberedName("clip.mp4",2))
   assertEquals("clip",GoDownloadDestination.numberedName("clip",0))
 }
}
