package com.downbound.mobile

/** Stop processing rather than accept a partially scanned public metadata document. */
internal class AVMetadataLimit : IllegalStateException("Public metadata exceeds safe processing limits.")
