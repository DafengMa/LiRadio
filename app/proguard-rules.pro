# LiRadio 使用反射访问隐藏的 android.hardware.radio API，需要保留相关类
-keep class android.hardware.radio.** { *; }
-keep class com.liradio.app.radio.** { *; }
