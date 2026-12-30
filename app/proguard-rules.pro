-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# The map page calls this by name.
-keepclassmembers class * { @android.webkit.JavascriptInterface <methods>; }
