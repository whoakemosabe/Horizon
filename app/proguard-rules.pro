# The source is open, so crash reports may as well be readable.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable

# The map page calls this by name.
-keepclassmembers class * { @android.webkit.JavascriptInterface <methods>; }
