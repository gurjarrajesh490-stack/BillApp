# KhataBill Production R8 / ProGuard Security & Anti-Reverse-Engineering Rules

# Keep Firestore data models intact for automatic serialization/deserialization
-keep class com.example.model.** { *; }
-keepclassmembers class com.example.model.** { *; }

# Keep Google Play Billing & Firebase SDK reflection classes
-keep class com.android.billingclient.api.** { *; }
-keep class com.google.firebase.** { *; }
-keep class com.google.android.gms.** { *; }

# Keep ML Kit OCR classes
-keep class com.google.mlkit.** { *; }

# Preserve Kotlin metadata & annotations needed at runtime
-keepattributes RuntimeVisibleAnnotations,Signature,InnerClasses,EnclosingMethod

# Hide internal source filenames in stack traces to harden against reverse engineering
-renamesourcefileattribute SourceFile

# Strip verbose and debug logs in release builds so sensitive data never leaks to logcat
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
