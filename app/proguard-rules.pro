# Preserve extractor and native-runtime integration entry points.
-keep class com.yausername.** { *; }
-keep class com.downbound.mobile.AVTransferWorker { *; }
# WorkManager constructs workers by class name.
-keep class * extends androidx.work.ListenableWorker { *; }

# Native SWIG bindings use JNI names.
-keep class com.frostwire.jlibtorrent.** { *; }
