# Ponte JavaScript do player (o WebView chama esses métodos pelo nome)
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keepattributes JavascriptInterface
-keep class br.com.w2tv.app.PlayerActivity$Bridge { *; }
