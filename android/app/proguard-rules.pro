# ProGuard rules for Acervo Android
-keepattributes *Annotation*

# ONNX Runtime usa JNI e reflexão.
-keep class ai.onnxruntime.** { *; }
# Pontes JavaScript da WebView do X.
-keepclassmembers class * { @android.webkit.JavascriptInterface <methods>; }
-dontwarn org.slf4j.**
