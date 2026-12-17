# Widgets/Accessibility werden vom System per Name gestartet – bleiben über das Manifest erhalten.
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-keepclassmembers class * { @android.webkit.JavascriptInterface <methods>; }
