-keepattributes *Annotation*, InnerClasses, Signature
-dontnote kotlinx.serialization.SerializationKt

-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** { kotlinx.serialization.KSerializer serializer(...); }

-keep,includedescriptorclasses class com.copyroute.app.**$$serializer { *; }
-keepclassmembers class com.copyroute.app.** { *** Companion; }
-keepclasseswithmembers class com.copyroute.app.** { kotlinx.serialization.KSerializer serializer(...); }
-keep @kotlinx.serialization.Serializable class com.copyroute.app.** { *; }

# Keep WebView JS interface methods
-keepclassmembers class * { @android.webkit.JavascriptInterface <methods>; }

# Keep Room entities & DAOs
-keep class com.copyroute.app.data.db.** { *; }

# Keep osmdroid & androidx.webkit
-keep class org.osmdroid.** { *; }
-dontwarn org.osmdroid.**
-keep class androidx.webkit.** { *; }
-dontwarn androidx.webkit.**
