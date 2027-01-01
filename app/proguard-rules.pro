# ProGuard / R8 rules for Muse Multi (with obfuscation enabled for internal classes)
-keep public class com.museai.container.MainActivity { *; }

# Keep AndroidX WebKit multi-profile interfaces & boundary classes
-keep class androidx.webkit.** { *; }
-dontwarn androidx.webkit.**

# Keep WebView JS/ChromeClient callbacks and @JavascriptInterface bridge invoked by framework
-keepattributes JavascriptInterface,RuntimeVisibleAnnotations
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keepclassmembers class * extends android.webkit.WebChromeClient {
    public *;
}
-keepclassmembers class * extends android.webkit.WebViewClient {
    public *;
}

# 1.9.14 release-startup safety: persisted enum names are read back with
# valueOf(), JSON codecs use org.json directly, and WebView bridge /
# profile classes are reached through framework callbacks. Keep those
# entry points stable under minify + shrinkResources.
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keep class org.json.** { *; }
-dontwarn org.json.**
-keep class com.museai.container.**$* { *; }
-keepattributes Signature,InnerClasses,EnclosingMethod,Exceptions
