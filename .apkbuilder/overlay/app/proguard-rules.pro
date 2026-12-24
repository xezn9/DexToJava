-keep class dev.xezn.liquidfiles.MainActivity

# نوصل newProcess بالاسم (reflection)
-keep class rikka.shizuku.Shizuku { *; }

# مكتبات اختيارية بـ commons-compress ما نستعملها
-dontwarn org.brotli.**
-dontwarn com.github.luben.**
-dontwarn org.objectweb.asm.**
