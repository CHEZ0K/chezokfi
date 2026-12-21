#-keepattributes SourceFile,LineNumberTable
-repackageclasses
-renamesourcefileattribute SourceFile
-allowaccessmodification

-keep class com.quackify.backend.core.webview.LoginCodeRelay { *; }
-keep class com.quackify.backend.core.webview.LoginCodeRelay$Bridge { *; }
-keepclassmembers class com.quackify.backend.core.webview.LoginCodeRelay$Bridge {
    @android.webkit.JavascriptInterface <methods>;
}

-keep class com.quackify.app.uieditor.** { *; }
