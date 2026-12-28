-keep class dev.xezn.liquidfiles.MainActivity

# نوصل newProcess بالاسم (reflection)
-keep class rikka.shizuku.Shizuku { *; }

# مكتبات اختيارية بـ commons-compress ما نستعملها
-dontwarn org.brotli.**
-dontwarn com.github.luben.**
-dontwarn org.objectweb.asm.**

# smali و antlr و apksig تستعمل reflection
-keep class com.android.tools.smali.** { *; }
-keep class org.antlr.** { *; }
-keep class com.android.apksig.** { *; }
-dontwarn com.android.tools.smali.**
-dontwarn org.antlr.**
-dontwarn org.stringtemplate.**
-dontwarn com.google.common.**
-dontwarn com.beust.jcommander.**
-dontwarn javax.**

-keep class jadx.** { *; }
-dontwarn jadx.**
-dontwarn org.slf4j.**
-keep class org.jf.** { *; }
-dontwarn org.jf.**

# حتى يبين بملف الكراش اسم الكلاس والدالة ورقم السطر الحقيقي
-dontobfuscate
-keepattributes SourceFile,LineNumberTable

-keep class com.github.junrar.** { *; }
-dontwarn org.slf4j.**
