# kotlinx.serialization ships its own consumer rules; keep our serializable DTOs explicitly as well.
-keep,includedescriptorclasses class app.necessityq.data.local.**$$serializer { *; }
-keepclassmembers class app.necessityq.data.local.** {
    *** Companion;
}
-keepclasseswithmembers class app.necessityq.data.local.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Readable stack traces on the phone itself: the crash and freeze reports (CrashReport, FreezeWatchdog) are copied
# from the app and sent as text, and the freeze report finds the app's own frames by their package name. Shrinking
# and optimizing still run; only renaming is off.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable
