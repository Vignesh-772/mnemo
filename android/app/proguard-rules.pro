# Release builds use R8 (spec §11). Most libraries ship consumer rules; these cover
# what reaches native code or reflection and would otherwise be renamed away.

# SQLCipher: the JNI layer looks these classes and their members up by name.
-keep class net.zetetic.database.** { *; }
-keepclassmembers class net.zetetic.database.** { native <methods>; }
-dontwarn net.zetetic.database.**

# Room: generated *_Impl classes are instantiated reflectively. (Room's consumer rules cover
# most of it; kept explicit because the database is the one thing that must never break.)
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-keep @androidx.room.Entity class * { *; }

# Firebase (Crashlytics, Remote Config) and Play Services keep their own rules; keep line
# numbers so the symbolicated crash reports stay readable.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
-keepattributes *Annotation*,InnerClasses,Signature

# kotlinx.serialization: the plugin-generated serializers are found through companions.
-keepclassmembers class **$$serializer { *; }
-keepclasseswithmembers class in.vickyapp.mnemo.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Annotation that Play's review-ktx references but play-services-basement does not ship in a form R8 can see.
-dontwarn com.google.android.gms.common.annotation.NoNullnessRewrite

# Whisper (spec §12): the native side calls back into onProgress by name.
-keep interface in.vickyapp.mnemo.voice.whisper.WhisperNative$ProgressListener { *; }
-keepclassmembers class * implements in.vickyapp.mnemo.voice.whisper.WhisperNative$ProgressListener {
    void onProgress(int);
}
-keepclasseswithmembernames class in.vickyapp.mnemo.voice.whisper.WhisperNative { native <methods>; }
