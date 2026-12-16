# Preserve only the single JNI bridge entry point
-keep,includedescriptorclasses class com.devrana.gpsscanner.nativebridge.NativeVault { *; }
-keep @androidx.annotation.Keep class *

# Aggressive R8 obfuscation & class repackaging
-repackageclasses 'o'
-allowaccessmodification
-overloadaggressively
-renamesourcefileattribute SourceFile
-keepattributes Signature,InnerClasses

# Strip any Android debug log calls
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int i(...);
    public static int w(...);
    public static int d(...);
    public static int e(...);
}
